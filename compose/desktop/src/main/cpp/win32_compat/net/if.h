#ifndef TOMENET_WIN32_COMPAT_NET_IF_H
#define TOMENET_WIN32_COMPAT_NET_IF_H

#include <winsock2.h>

#ifndef IFNAMSIZ
#define IFNAMSIZ 16
#endif

struct ifreq {
    char ifr_name[IFNAMSIZ];
    union {
        struct sockaddr ifru_hwaddr;
        struct sockaddr ifru_addr;
    } ifr_ifru;
};

#endif /* TOMENET_WIN32_COMPAT_NET_IF_H */
