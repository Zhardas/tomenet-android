#ifndef TOMENET_WIN32_COMPAT_SYS_TIME_H
#define TOMENET_WIN32_COMPAT_SYS_TIME_H

#include <winsock2.h>
#include <time.h>

struct timezone {
    int tz_minuteswest;
    int tz_dsttime;
};

#ifdef __cplusplus
extern "C" {
#endif
int gettimeofday(struct timeval *tv, struct timezone *tz);
#ifdef __cplusplus
}
#endif

#endif /* TOMENET_WIN32_COMPAT_SYS_TIME_H */
