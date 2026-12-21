#include "android_input.h"

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <string.h>
#include <unistd.h>

static pthread_mutex_t g_queue_mutex = PTHREAD_MUTEX_INITIALIZER;
static AndroidEvent g_queue[ANDROID_EVENT_QUEUE_CAP];
static int g_head = 0;
static int g_tail = 0;
static int g_count = 0;

static int g_wake_pipe[2] = { -1, -1 };
static volatile bool g_shutting_down = false;

static void set_nonblocking(int fd) {
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags >= 0) {
        fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    }
}

static void signal_wake_pipe(void) {
    int wfd = g_wake_pipe[1];
    if (wfd >= 0) {
        uint8_t b = 1;
        ssize_t r;
        do {
            r = write(wfd, &b, 1);
        } while (r < 0 && errno == EINTR);
    }
}

int android_input_init(void) {
    pthread_mutex_lock(&g_queue_mutex);
    g_head = 0;
    g_tail = 0;
    g_count = 0;
    g_shutting_down = false;

    if (g_wake_pipe[0] >= 0) {
        close(g_wake_pipe[0]);
        g_wake_pipe[0] = -1;
    }
    if (g_wake_pipe[1] >= 0) {
        close(g_wake_pipe[1]);
        g_wake_pipe[1] = -1;
    }

    if (pipe(g_wake_pipe) == 0) {
        set_nonblocking(g_wake_pipe[0]);
        set_nonblocking(g_wake_pipe[1]);
    } else {
        g_wake_pipe[0] = -1;
        g_wake_pipe[1] = -1;
    }
    int rfd = g_wake_pipe[0];
    pthread_mutex_unlock(&g_queue_mutex);
    return rfd;
}

int android_input_get_read_fd(void) {
    pthread_mutex_lock(&g_queue_mutex);
    int rfd = g_wake_pipe[0];
    pthread_mutex_unlock(&g_queue_mutex);
    return rfd;
}

void android_input_shutdown(void) {
    pthread_mutex_lock(&g_queue_mutex);
    g_shutting_down = true;
    pthread_mutex_unlock(&g_queue_mutex);
    signal_wake_pipe();
}

static bool push_event_locked(const AndroidEvent *ev) {
    if (g_count >= ANDROID_EVENT_QUEUE_CAP) {
        /* Drop oldest event to stay responsive rather than stalling UI thread. */
        g_head = (g_head + 1) % ANDROID_EVENT_QUEUE_CAP;
        g_count--;
    }
    g_queue[g_tail] = *ev;
    g_tail = (g_tail + 1) % ANDROID_EVENT_QUEUE_CAP;
    g_count++;
    return true;
}

bool android_input_push_keys(const uint8_t *bytes, size_t len, uint8_t shift_mask) {
    if (!bytes || len == 0) return false;
    size_t offset = 0;
    pthread_mutex_lock(&g_queue_mutex);
    while (offset < len) {
        size_t chunk = len - offset;
        if (chunk > ANDROID_MAX_SEQ_LEN) chunk = ANDROID_MAX_SEQ_LEN;
        AndroidEvent ev;
        memset(&ev, 0, sizeof(ev));
        ev.type = AEV_KEY_SEQUENCE;
        ev.shift_mask = shift_mask;
        ev.seq_len = (uint8_t)chunk;
        memcpy(ev.seq, bytes + offset, chunk);
        push_event_locked(&ev);
        offset += chunk;
    }
    pthread_mutex_unlock(&g_queue_mutex);
    signal_wake_pipe();
    return true;
}

bool android_input_push_resize(int term_idx, int cols, int rows) {
    AndroidEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = AEV_RESIZE_TERM;
    ev.term_idx = term_idx;
    ev.arg1 = cols;
    ev.arg2 = rows;

    pthread_mutex_lock(&g_queue_mutex);
    /* Coalesce pending resize events for the same terminal. */
    for (int i = 0; i < g_count; i++) {
        int idx = (g_head + i) % ANDROID_EVENT_QUEUE_CAP;
        if (g_queue[idx].type == AEV_RESIZE_TERM && g_queue[idx].term_idx == term_idx) {
            g_queue[idx].arg1 = cols;
            g_queue[idx].arg2 = rows;
            pthread_mutex_unlock(&g_queue_mutex);
            signal_wake_pipe();
            return true;
        }
    }
    push_event_locked(&ev);
    pthread_mutex_unlock(&g_queue_mutex);
    signal_wake_pipe();
    return true;
}

bool android_input_push_visibility(int term_idx, bool visible) {
    AndroidEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = AEV_SET_TERM_VISIBLE;
    ev.term_idx = term_idx;
    ev.arg1 = visible ? 1 : 0;

    pthread_mutex_lock(&g_queue_mutex);
    push_event_locked(&ev);
    pthread_mutex_unlock(&g_queue_mutex);
    signal_wake_pipe();
    return true;
}

bool android_input_push_bigmap(bool enabled) {
    AndroidEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = AEV_SET_BIGMAP;
    ev.arg1 = enabled ? 1 : 0;

    pthread_mutex_lock(&g_queue_mutex);
    push_event_locked(&ev);
    pthread_mutex_unlock(&g_queue_mutex);
    signal_wake_pipe();
    return true;
}

bool android_input_push_quit(void) {
    AndroidEvent ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = AEV_QUIT;

    pthread_mutex_lock(&g_queue_mutex);
    push_event_locked(&ev);
    pthread_mutex_unlock(&g_queue_mutex);
    signal_wake_pipe();
    return true;
}

void android_input_drain_pipe(void) {
    int rfd = g_wake_pipe[0];
    if (rfd < 0) return;
    uint8_t buf[64];
    while (read(rfd, buf, sizeof(buf)) > 0) {
        /* drain */
    }
}

bool android_input_pop(AndroidEvent *out_event, bool wait) {
    if (!out_event) return false;

    for (;;) {
        pthread_mutex_lock(&g_queue_mutex);
        if (g_count > 0) {
            *out_event = g_queue[g_head];
            g_head = (g_head + 1) % ANDROID_EVENT_QUEUE_CAP;
            g_count--;
            if (g_count == 0) {
                android_input_drain_pipe();
            }
            pthread_mutex_unlock(&g_queue_mutex);
            return true;
        }
        bool done = g_shutting_down;
        int rfd = g_wake_pipe[0];
        pthread_mutex_unlock(&g_queue_mutex);

        if (!wait || done) {
            android_input_drain_pipe();
            return false;
        }

        if (rfd >= 0) {
            struct pollfd pfd;
            pfd.fd = rfd;
            pfd.events = POLLIN;
            pfd.revents = 0;
            poll(&pfd, 1, 50);
            android_input_drain_pipe();
        } else {
            usleep(10000);
        }
    }
}
