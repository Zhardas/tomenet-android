#ifndef TOMENET_WIN32_COMPAT_GLOB_H
#define TOMENET_WIN32_COMPAT_GLOB_H

#include <stddef.h>

#define GLOB_ERR      (1 << 0)
#define GLOB_MARK     (1 << 1)
#define GLOB_NOSORT   (1 << 2)
#define GLOB_NOCHECK  (1 << 4)
#define GLOB_APPEND   (1 << 5)
#define GLOB_NOMATCH  3

typedef struct {
    size_t gl_pathc;
    char **gl_pathv;
    size_t gl_offs;
} glob_t;

#ifdef __cplusplus
extern "C" {
#endif
int glob(const char *pattern, int flags, int (*errfunc)(const char *, int), glob_t *pglob);
void globfree(glob_t *pglob);
#ifdef __cplusplus
}
#endif

#endif /* TOMENET_WIN32_COMPAT_GLOB_H */
