/*
 * Windows implementation of host_input.h using CRITICAL_SECTION + a
 * loopback TCP socketpair so x11_socket wakes Winsock2 select() immediately.
 */
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef _WINSOCK_DEPRECATED_NO_WARNINGS
#define _WINSOCK_DEPRECATED_NO_WARNINGS
#endif

#include "host_input.h"

#include <winsock2.h>
#include <windows.h>
#include <string.h>

static CRITICAL_SECTION g_queue_cs;
static INIT_ONCE g_queue_cs_once = INIT_ONCE_STATIC_INIT;

static HostEvent g_queue[HOST_EVENT_QUEUE_CAP];
static int g_head = 0;
static int g_tail = 0;
static int g_count = 0;

static SOCKET g_wake_read = INVALID_SOCKET;
static SOCKET g_wake_write = INVALID_SOCKET;
static volatile bool g_shutting_down = false;

static BOOL CALLBACK init_queue_cs_cb(PINIT_ONCE once, PVOID param, PVOID *ctx) {
    (void)once; (void)param; (void)ctx;
    InitializeCriticalSection(&g_queue_cs);
    return TRUE;
}

static inline void queue_lock(void) {
    InitOnceExecuteOnce(&g_queue_cs_once, init_queue_cs_cb, NULL, NULL);
    EnterCriticalSection(&g_queue_cs);
}

static inline void queue_unlock(void) {
    LeaveCriticalSection(&g_queue_cs);
}

static void set_nonblocking_sock(SOCKET s) {
    u_long nb = 1;
    ioctlsocket(s, FIONBIO, &nb);
    int nodelay = 1;
    setsockopt(s, IPPROTO_TCP, TCP_NODELAY, (const char *)&nodelay, sizeof(nodelay));
}

static bool create_loopback_socketpair(SOCKET *out_read, SOCKET *out_write) {
    *out_read = INVALID_SOCKET;
    *out_write = INVALID_SOCKET;

    WSADATA wsa;
    WSAStartup(MAKEWORD(2, 2), &wsa);

    SOCKET listener = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (listener == INVALID_SOCKET) return false;

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    addr.sin_port = 0;

    if (bind(listener, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR ||
        listen(listener, 1) == SOCKET_ERROR) {
        closesocket(listener);
        return false;
    }

    int addrlen = sizeof(addr);
    if (getsockname(listener, (struct sockaddr *)&addr, &addrlen) == SOCKET_ERROR) {
        closesocket(listener);
        return false;
    }

    SOCKET client = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (client == INVALID_SOCKET) {
        closesocket(listener);
        return false;
    }

    if (connect(client, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR) {
        closesocket(client);
        closesocket(listener);
        return false;
    }

    SOCKET server = accept(listener, NULL, NULL);
    closesocket(listener);
    if (server == INVALID_SOCKET) {
        closesocket(client);
        return false;
    }

    set_nonblocking_sock(server);
    set_nonblocking_sock(client);
    *out_read = server;
    *out_write = client;
    return true;
}

static void signal_wake_socket(void) {
    SOCKET ws = g_wake_write;
    if (ws != INVALID_SOCKET) {
        char b = 1;
        send(ws, &b, 1, 0);
    }
}

int host_input_init(void) {
    queue_lock();
    g_head = 0;
    g_tail = 0;
    g_count = 0;
    g_shutting_down = false;

    if (g_wake_read != INVALID_SOCKET) {
        closesocket(g_wake_read);
        g_wake_read = INVALID_SOCKET;
    }
    if (g_wake_write != INVALID_SOCKET) {
        closesocket(g_wake_write);
        g_wake_write = INVALID_SOCKET;
    }

    create_loopback_socketpair(&g_wake_read, &g_wake_write);
    int rfd = (g_wake_read != INVALID_SOCKET) ? (int)g_wake_read : -1;
    queue_unlock();
    return rfd;
}

int host_input_get_read_fd(void) {
    queue_lock();
    int rfd = (g_wake_read != INVALID_SOCKET) ? (int)g_wake_read : -1;
    queue_unlock();
    return rfd;
}

void host_input_shutdown(void) {
    queue_lock();
    g_shutting_down = true;
    queue_unlock();
    signal_wake_socket();
}

static bool push_event_locked(const HostEvent *ev) {
    if (g_count >= HOST_EVENT_QUEUE_CAP) {
        g_head = (g_head + 1) % HOST_EVENT_QUEUE_CAP;
        g_count--;
    }
    g_queue[g_tail] = *ev;
    g_tail = (g_tail + 1) % HOST_EVENT_QUEUE_CAP;
    g_count++;
    return true;
}

bool host_input_push_keys(const uint8_t *bytes, size_t len, uint8_t shift_mask) {
    if (!bytes || len == 0) return false;
    size_t offset = 0;
    queue_lock();
    while (offset < len) {
        size_t chunk = len - offset;
        if (chunk > HOST_MAX_SEQ_LEN) chunk = HOST_MAX_SEQ_LEN;
        HostEvent ev;
        memset(&ev, 0, sizeof(ev));
        ev.type = HEV_KEY_SEQUENCE;
        ev.shift_mask = shift_mask;
        ev.seq_len = (uint8_t)chunk;
        memcpy(ev.seq, bytes + offset, chunk);
        push_event_locked(&ev);
        offset += chunk;
    }
    queue_unlock();
    signal_wake_socket();
    return true;
}

bool host_input_push_resize(int term_idx, int cols, int rows) {
    HostEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = HEV_RESIZE_TERM;
    ev.term_idx = term_idx;
    ev.arg1 = cols;
    ev.arg2 = rows;

    queue_lock();
    for (int i = 0; i < g_count; i++) {
        int idx = (g_head + i) % HOST_EVENT_QUEUE_CAP;
        if (g_queue[idx].type == HEV_RESIZE_TERM && g_queue[idx].term_idx == term_idx) {
            g_queue[idx].arg1 = cols;
            g_queue[idx].arg2 = rows;
            queue_unlock();
            signal_wake_socket();
            return true;
        }
    }
    push_event_locked(&ev);
    queue_unlock();
    signal_wake_socket();
    return true;
}

bool host_input_push_visibility(int term_idx, bool visible) {
    HostEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = HEV_SET_TERM_VISIBLE;
    ev.term_idx = term_idx;
    ev.arg1 = visible ? 1 : 0;

    queue_lock();
    push_event_locked(&ev);
    queue_unlock();
    signal_wake_socket();
    return true;
}

bool host_input_push_bigmap(bool enabled) {
    HostEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = HEV_SET_BIGMAP;
    ev.arg1 = enabled ? 1 : 0;

    queue_lock();
    push_event_locked(&ev);
    queue_unlock();
    signal_wake_socket();
    return true;
}

bool host_input_push_quit(void) {
    HostEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = HEV_QUIT;

    queue_lock();
    push_event_locked(&ev);
    queue_unlock();
    signal_wake_socket();
    return true;
}

void host_input_drain_pipe(void) {
    SOCKET rs = g_wake_read;
    if (rs == INVALID_SOCKET) return;
    char buf[64];
    while (recv(rs, buf, sizeof(buf), 0) > 0) {
        /* drain */
    }
}

bool host_input_pop(HostEvent *out_event, bool wait) {
    if (!out_event) return false;

    for (;;) {
        queue_lock();
        if (g_count > 0) {
            *out_event = g_queue[g_head];
            g_head = (g_head + 1) % HOST_EVENT_QUEUE_CAP;
            g_count--;
            if (g_count == 0) {
                host_input_drain_pipe();
            }
            queue_unlock();
            return true;
        }
        bool done = g_shutting_down;
        SOCKET rs = g_wake_read;
        queue_unlock();

        if (!wait || done) {
            host_input_drain_pipe();
            return false;
        }

        if (rs != INVALID_SOCKET) {
            fd_set readfds;
            struct timeval tv;
            FD_ZERO(&readfds);
            FD_SET(rs, &readfds);
            tv.tv_sec = 0;
            tv.tv_usec = 50000; /* 50ms slice */
            select(0, &readfds, NULL, NULL, &tv);
            host_input_drain_pipe();
        } else {
            Sleep(10);
        }
    }
}
