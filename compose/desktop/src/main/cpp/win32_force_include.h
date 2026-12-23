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

/* Include stdlib.h and process.h BEFORE redirecting exit()/system() so CRT prototypes compile cleanly */
#include <stdlib.h>
#include <process.h>

#ifdef __cplusplus
extern "C" {
#endif
void tomenet_host_exit(int status);
int tomenet_host_system(const char *command);
#ifdef __cplusplus
}
#endif

#define exit(status) tomenet_host_exit(status)
#define system(cmd) tomenet_host_system(cmd)

#endif /* TOMENET_WIN32_FORCE_INCLUDE_H */
