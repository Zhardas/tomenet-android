#ifndef TOMENET_WIN32_COMPAT_SYS_FILE_H
#define TOMENET_WIN32_COMPAT_SYS_FILE_H

#include <fcntl.h>

#ifndef LOCK_SH
#define LOCK_SH 1
#endif
#ifndef LOCK_EX
#define LOCK_EX 2
#endif
#ifndef LOCK_NB
#define LOCK_NB 4
#endif
#ifndef LOCK_UN
#define LOCK_UN 8
#endif

static inline int flock(int fd, int operation) {
    (void)fd;
    (void)operation;
    return 0;
}

#endif /* TOMENET_WIN32_COMPAT_SYS_FILE_H */
