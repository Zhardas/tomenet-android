/*
 * Winsock2 implementation of TomeNET's net-unix.h socklib contract for Windows Desktop,
 * including x11_socket wakeup support inside SocketReadable().
 */
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef _WINSOCK_DEPRECATED_NO_WARNINGS
#define _WINSOCK_DEPRECATED_NO_WARNINGS
#endif
#ifndef _CRT_SECURE_NO_WARNINGS
#define _CRT_SECURE_NO_WARNINGS
#endif

#include <winsock2.h>
#include <ws2tcpip.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define _SOCKLIB_LIBSOURCE
#include "net-unix.h"

int sl_errno = 0;
int sl_timeout_s = 10;
int sl_timeout_us = 0;
int sl_default_retries = 5;
int sl_broadcast_enabled = 0;
int x11_socket = -1;
struct sockaddr_in sl_dgram_lastaddr;

static void ensure_wsa(void) {
    static int inited = 0;
    if (!inited) {
        WSADATA wsa;
        if (WSAStartup(MAKEWORD(2, 2), &wsa) == 0) {
            inited = 1;
        }
    }
}

static int wsa_to_errno(int wsa) {
    switch (wsa) {
        case WSAEWOULDBLOCK: return EWOULDBLOCK;
        case WSAEINTR: return EINTR;
        case WSAECONNREFUSED: return ECONNREFUSED;
        case WSAECONNRESET: return ECONNRESET;
        case WSAETIMEDOUT: return ETIMEDOUT;
        case WSAEINPROGRESS: return EINPROGRESS;
        default: return wsa ? wsa : EIO;
    }
}

void SetTimeout(int s, int us) {
    sl_timeout_s = s;
    sl_timeout_us = us;
}

int CreateServerSocket(int port) {
    ensure_wsa();
    SOCKET s = socket(AF_INET, SOCK_STREAM, 0);
    if (s == INVALID_SOCKET) {
        sl_errno = SL_ESOCKET;
        return -1;
    }
    int opt = 1;
    setsockopt(s, SOL_SOCKET, SO_REUSEADDR, (const char *)&opt, sizeof(opt));

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = INADDR_ANY;
    addr.sin_port = htons((u_short)port);
    if (bind(s, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR) {
        sl_errno = SL_EBIND;
        closesocket(s);
        return -1;
    }
    if (listen(s, 5) == SOCKET_ERROR) {
        sl_errno = SL_ELISTEN;
        closesocket(s);
        return -1;
    }
    return (int)s;
}

int GetPortNum(int fd) {
    struct sockaddr_in addr;
    int len = sizeof(addr);
    if (getsockname((SOCKET)fd, (struct sockaddr *)&addr, &len) == SOCKET_ERROR) {
        return -1;
    }
    return (int)ntohs(addr.sin_port);
}

char *GetSockAddr(int fd) {
    struct sockaddr_in addr;
    int len = sizeof(addr);
    if (getsockname((SOCKET)fd, (struct sockaddr *)&addr, &len) == SOCKET_ERROR) {
        return NULL;
    }
    return inet_ntoa(addr.sin_addr);
}

int GetPeerName(int fd, char *namestr, int namelen) {
    struct sockaddr_in addr;
    int len = sizeof(addr);
    if (getpeername((SOCKET)fd, (struct sockaddr *)&addr, &len) == SOCKET_ERROR) {
        return -1;
    }
    const char *ip = inet_ntoa(addr.sin_addr);
    if (!ip) return -1;
    strncpy(namestr, ip, (size_t)namelen - 1);
    namestr[namelen - 1] = '\0';
    return 0;
}

int CreateClientSocket(char *host, int port) {
    ensure_wsa();
    if (!host || !host[0]) {
        sl_errno = SL_EHOSTNAME;
        return -1;
    }

    struct sockaddr_in peer;
    memset(&peer, 0, sizeof(peer));
    peer.sin_family = AF_INET;
    peer.sin_port = htons((u_short)port);
    peer.sin_addr.s_addr = inet_addr(host);
    if (peer.sin_addr.s_addr == INADDR_NONE) {
        struct hostent *hp = gethostbyname(host);
        if (!hp) {
            sl_errno = SL_EHOSTNAME;
            return -1;
        }
        peer.sin_addr.s_addr = ((struct in_addr *)(hp->h_addr))->s_addr;
    }

    SOCKET s = socket(AF_INET, SOCK_STREAM, 0);
    if (s == INVALID_SOCKET) {
        sl_errno = SL_ESOCKET;
        return -1;
    }

    DWORD send_timeout_ms = 10000;
    setsockopt(s, SOL_SOCKET, SO_SNDTIMEO, (const char *)&send_timeout_ms, sizeof(send_timeout_ms));

    if (connect(s, (struct sockaddr *)&peer, sizeof(peer)) == SOCKET_ERROR) {
        errno = wsa_to_errno(WSAGetLastError());
        sl_errno = SL_ECONNECT;
        closesocket(s);
        return -1;
    }
    return (int)s;
}

int SocketAccept(int fd) {
    SOCKET s = accept((SOCKET)fd, NULL, NULL);
    return (s == INVALID_SOCKET) ? -1 : (int)s;
}

int SocketLinger(int fd) {
    struct linger l;
    l.l_onoff = 1;
    l.l_linger = 0;
    return setsockopt((SOCKET)fd, SOL_SOCKET, SO_LINGER, (const char *)&l, sizeof(l)) == 0 ? 0 : -1;
}

int SetSocketReceiveBufferSize(int fd, int size) {
    return setsockopt((SOCKET)fd, SOL_SOCKET, SO_RCVBUF, (const char *)&size, sizeof(size)) == 0 ? 0 : -1;
}

int SetSocketSendBufferSize(int fd, int size) {
    return setsockopt((SOCKET)fd, SOL_SOCKET, SO_SNDBUF, (const char *)&size, sizeof(size)) == 0 ? 0 : -1;
}

int SetSocketNoDelay(int fd, int flag) {
    return setsockopt((SOCKET)fd, IPPROTO_TCP, TCP_NODELAY, (const char *)&flag, sizeof(flag)) == 0 ? 0 : -1;
}

int SetSocketNonBlocking(int fd, int flag) {
    u_long mode = flag ? 1UL : 0UL;
    return ioctlsocket((SOCKET)fd, FIONBIO, &mode) == 0 ? 0 : -1;
}

int SetSocketBroadcast(int fd, int flag) {
    sl_broadcast_enabled = flag;
    return setsockopt((SOCKET)fd, SOL_SOCKET, SO_BROADCAST, (const char *)&flag, sizeof(flag)) == 0 ? 0 : -1;
}

int GetSocketError(int fd) {
    int err = 0;
    int len = sizeof(err);
    if (getsockopt((SOCKET)fd, SOL_SOCKET, SO_ERROR, (char *)&err, &len) == SOCKET_ERROR) {
        return -1;
    }
    return err;
}

int SocketReadable(int fd) {
    fd_set readfds;
    struct timeval timeout;
    timeout.tv_sec = sl_timeout_s;
    timeout.tv_usec = sl_timeout_us;

    FD_ZERO(&readfds);
    FD_SET((SOCKET)fd, &readfds);

    if (x11_socket != -1 && sl_timeout_s == 0) {
        FD_SET((SOCKET)x11_socket, &readfds);
    }

    int rc = select(0, &readfds, NULL, NULL, &timeout);
    if (rc == SOCKET_ERROR) {
        int e = wsa_to_errno(WSAGetLastError());
        errno = e;
        return (e == EINTR) ? 0 : -1;
    }
    if (FD_ISSET((SOCKET)fd, &readfds)) {
        return 1;
    }
    return 0;
}

int SocketRead(int fd, char *buf, int size) {
    DWORD rcv_ms = (DWORD)(sl_timeout_s * 1000 + sl_timeout_us / 1000);
    if (rcv_ms == 0) rcv_ms = 10000;
    setsockopt((SOCKET)fd, SOL_SOCKET, SO_RCVTIMEO, (const char *)&rcv_ms, sizeof(rcv_ms));

    int total = 0;
    while (total < size) {
        int r = recv((SOCKET)fd, buf + total, size - total, 0);
        if (r == SOCKET_ERROR) {
            int wsa = WSAGetLastError();
            errno = wsa_to_errno(wsa);
            return (total > 0) ? total : -1;
        }
        if (r == 0) {
            return total;
        }
        total += r;
    }
    return total;
}

int SocketWrite(int fd, char *buf, int size) {
    int total = 0;
    while (total < size) {
        int w = send((SOCKET)fd, buf + total, size - total, 0);
        if (w == SOCKET_ERROR) {
            errno = wsa_to_errno(WSAGetLastError());
            return (total > 0) ? total : -1;
        }
        total += w;
    }
    return total;
}

int SocketClose(int fd) {
    if (fd < 0) return 0;
    shutdown((SOCKET)fd, SD_BOTH);
    return closesocket((SOCKET)fd) == 0 ? 0 : -1;
}

void SocketCloseAll(void) {
    /* Handled per-socket via SocketClose; no-op fallback */
}

int CreateDgramSocket(int port) {
    ensure_wsa();
    SOCKET s = socket(AF_INET, SOCK_DGRAM, 0);
    if (s == INVALID_SOCKET) {
        sl_errno = SL_ESOCKET;
        return -1;
    }
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = INADDR_ANY;
    addr.sin_port = htons((u_short)port);
    if (bind(s, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR) {
        sl_errno = SL_EBIND;
        closesocket(s);
        return -1;
    }
    return (int)s;
}

int CreateDgramAddrSocket(char *dotaddr, int port) {
    ensure_wsa();
    SOCKET s = socket(AF_INET, SOCK_DGRAM, 0);
    if (s == INVALID_SOCKET) {
        sl_errno = SL_ESOCKET;
        return -1;
    }
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = inet_addr(dotaddr);
    addr.sin_port = htons((u_short)port);
    if (bind(s, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR) {
        sl_errno = SL_EBIND;
        closesocket(s);
        return -1;
    }
    return (int)s;
}

int DgramBind(int fd, char *dotaddr, int port) {
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = inet_addr(dotaddr);
    addr.sin_port = htons((u_short)port);
    if (bind((SOCKET)fd, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR) {
        sl_errno = SL_EBIND;
        return -1;
    }
    return fd;
}

int DgramConnect(int fd, char *host, int port) {
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons((u_short)port);
    addr.sin_addr.s_addr = inet_addr(host);
    if (addr.sin_addr.s_addr == INADDR_NONE) {
        struct hostent *hp = gethostbyname(host);
        if (!hp) {
            sl_errno = SL_EHOSTNAME;
            return -1;
        }
        addr.sin_addr.s_addr = ((struct in_addr *)(hp->h_addr))->s_addr;
    }
    if (connect((SOCKET)fd, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR) {
        sl_errno = SL_ECONNECT;
        return -1;
    }
    return 0;
}

int DgramSend(int fd, char *host, int port, char *sbuf, int size) {
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons((u_short)port);
    if (sl_broadcast_enabled) {
        addr.sin_addr.s_addr = INADDR_BROADCAST;
    } else {
        addr.sin_addr.s_addr = inet_addr(host);
        if (addr.sin_addr.s_addr == INADDR_NONE) {
            struct hostent *hp = gethostbyname(host);
            if (!hp) {
                sl_errno = SL_EHOSTNAME;
                return -1;
            }
            addr.sin_addr.s_addr = ((struct in_addr *)(hp->h_addr))->s_addr;
        }
    }
    int r = sendto((SOCKET)fd, sbuf, size, 0, (struct sockaddr *)&addr, sizeof(addr));
    if (r == SOCKET_ERROR) {
        errno = wsa_to_errno(WSAGetLastError());
        return -1;
    }
    return r;
}

int DgramReceiveAny(int fd, char *rbuf, int size) {
    int addrlen = sizeof(struct sockaddr_in);
    memset(&sl_dgram_lastaddr, 0, sizeof(sl_dgram_lastaddr));
    int r = recvfrom((SOCKET)fd, rbuf, size, 0, (struct sockaddr *)&sl_dgram_lastaddr, &addrlen);
    if (r == SOCKET_ERROR) {
        errno = wsa_to_errno(WSAGetLastError());
        return -1;
    }
    return r;
}

int DgramReceive(int fd, char *from, char *rbuf, int size) {
    struct sockaddr_in tmp;
    memset(&tmp, 0, sizeof(tmp));
    tmp.sin_addr.s_addr = inet_addr(from);
    if (tmp.sin_addr.s_addr == INADDR_NONE) {
        struct hostent *hp = gethostbyname(from);
        if (!hp) {
            sl_errno = SL_EHOSTNAME;
            return -1;
        }
        tmp.sin_addr.s_addr = ((struct in_addr *)(hp->h_addr))->s_addr;
    }
    int r = DgramReceiveAny(fd, rbuf, size);
    if (r == -1 || tmp.sin_addr.s_addr != sl_dgram_lastaddr.sin_addr.s_addr) {
        sl_errno = SL_EWRONGHOST;
        return -1;
    }
    return r;
}

int DgramReply(int fd, char *sbuf, int size) {
    int r = sendto((SOCKET)fd, sbuf, size, 0, (struct sockaddr *)&sl_dgram_lastaddr, sizeof(sl_dgram_lastaddr));
    if (r == SOCKET_ERROR) {
        errno = wsa_to_errno(WSAGetLastError());
        return -1;
    }
    return r;
}

int DgramRead(int fd, char *rbuf, int size) {
    int r = recv((SOCKET)fd, rbuf, size, 0);
    if (r == SOCKET_ERROR) {
        errno = wsa_to_errno(WSAGetLastError());
        return -1;
    }
    return r;
}

int DgramWrite(int fd, char *wbuf, int size) {
    int r = send((SOCKET)fd, wbuf, size, 0);
    if (r == SOCKET_ERROR) {
        errno = wsa_to_errno(WSAGetLastError());
        return -1;
    }
    return r;
}

int DgramSendRec(int fd, char *host, int port, char *sbuf, int sbuf_size, char *rbuf, int rbuf_size) {
    int retry = sl_default_retries;
    while (retry > 0) {
        if (DgramSend(fd, host, port, sbuf, sbuf_size) == -1) return -1;
        int r = DgramReceive(fd, host, rbuf, rbuf_size);
        if (r != -1) return r;
        if (errno == EINTR || sl_errno == SL_EWRONGHOST) {
            retry--;
            continue;
        }
        sl_errno = SL_ERECEIVE;
        return -1;
    }
    sl_errno = SL_ENORESP;
    return -1;
}

char *DgramLastaddr(int fd) {
    int len = sizeof(struct sockaddr_in);
    getpeername((SOCKET)fd, (struct sockaddr *)&sl_dgram_lastaddr, &len);
    return inet_ntoa(sl_dgram_lastaddr.sin_addr);
}

char *DgramLastname(int fd) {
    return DgramLastaddr(fd);
}

int DgramLastport(int fd) {
    (void)fd;
    return (int)ntohs(sl_dgram_lastaddr.sin_port);
}

void DgramClose(int fd) {
    if (fd >= 0) closesocket((SOCKET)fd);
}

void DgramCloseSoft(int fd, int frames) {
    (void)frames;
    DgramClose(fd);
}

void do_DgramCloseSoft(int fd) {
    DgramClose(fd);
}

void GetLocalHostName(char *name, unsigned size) {
    ensure_wsa();
    if (gethostname(name, (int)size) != 0) {
        strncpy(name, "localhost", size - 1);
        name[size - 1] = '\0';
    }
}
