#ifndef TOMENET_WIN32_FORCE_INCLUDE_H
#define TOMENET_WIN32_FORCE_INCLUDE_H

#ifndef _CRT_SECURE_NO_WARNINGS
#define _CRT_SECURE_NO_WARNINGS 1
#endif
#ifndef _CRT_NONSTDC_NO_DEPRECATE
#define _CRT_NONSTDC_NO_DEPRECATE 1
#endif
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN 1
#endif
#ifndef NOMINMAX
#define NOMINMAX 1
#endif
#ifndef _WINSOCK_DEPRECATED_NO_WARNINGS
#define _WINSOCK_DEPRECATED_NO_WARNINGS 1
#endif

/* Include stdio.h, io.h, stdlib.h, and process.h BEFORE redirecting CRT calls so prototypes compile cleanly */
#include <stdio.h>
#include <io.h>
#include <stdlib.h>
#include <process.h>

#ifdef __cplusplus
extern "C" {
#endif
void tomenet_host_exit(int status);
int tomenet_host_system(const char *command);
FILE *tomenet_host_fopen(const char *path, const char *mode);
char *tomenet_host_fgets(char *buf, int n, FILE *stream);
int tomenet_host_rename(const char *oldpath, const char *newpath);
#ifdef __cplusplus
}
#endif

#define exit(status) tomenet_host_exit(status)
#define system(cmd) tomenet_host_system(cmd)
#define fopen(path, mode) tomenet_host_fopen((path), (mode))
#define fgets(buf, n, stream) tomenet_host_fgets((buf), (n), (stream))
#define rename(oldp, newp) tomenet_host_rename((oldp), (newp))

#endif /* TOMENET_WIN32_FORCE_INCLUDE_H */
