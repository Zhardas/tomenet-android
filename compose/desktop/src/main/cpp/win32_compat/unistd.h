#ifndef TOMENET_WIN32_COMPAT_UNISTD_H
#define TOMENET_WIN32_COMPAT_UNISTD_H

#include <io.h>
#include <direct.h>
#include <process.h>
#include <stdlib.h>
#include <sys/stat.h>

typedef unsigned int useconds_t;
typedef int uid_t;
typedef int gid_t;
typedef int pid_t;
typedef int mode_t;
#ifndef _SSIZE_T_DEFINED
#define _SSIZE_T_DEFINED
typedef ptrdiff_t ssize_t;
#endif

#ifndef F_OK
#define F_OK 0
#endif
#ifndef R_OK
#define R_OK 4
#endif
#ifndef W_OK
#define W_OK 2
#endif
#ifndef X_OK
#define X_OK 0
#endif

#ifndef STDIN_FILENO
#define STDIN_FILENO 0
#endif
#ifndef STDOUT_FILENO
#define STDOUT_FILENO 1
#endif
#ifndef STDERR_FILENO
#define STDERR_FILENO 2
#endif

#ifndef S_ISDIR
#define S_ISDIR(m) (((m) & _S_IFMT) == _S_IFDIR)
#endif
#ifndef S_ISREG
#define S_ISREG(m) (((m) & _S_IFMT) == _S_IFREG)
#endif

#ifdef __cplusplus
extern "C" {
#endif
int usleep(long usec);
unsigned int sleep(unsigned int sec);
int setenv(const char *name, const char *value, int overwrite);
int tomenet_mkdir_posix(const char *path, int mode);
int ftruncate(int fd, long length);
int fsync(int fd);
#ifdef __cplusplus
}
#endif

#define mkdir(p, m) tomenet_mkdir_posix((p), (int)(m))
#define getuid() ((uid_t)1000)
#define geteuid() ((uid_t)1000)
#define getgid() ((gid_t)1000)
#define getegid() ((gid_t)1000)
#define setuid(u) ((void)(u), 0)
#define setgid(g) ((void)(g), 0)
#define seteuid(u) ((void)(u), 0)
#define setegid(g) ((void)(g), 0)
#define chown(p, u, g) ((void)(p), (void)(u), (void)(g), 0)
#define fchown(f, u, g) ((void)(f), (void)(u), (void)(g), 0)
#define fchmod(f, m) ((void)(f), (void)(m), 0)

#endif /* TOMENET_WIN32_COMPAT_UNISTD_H */
