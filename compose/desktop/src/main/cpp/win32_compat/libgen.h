#ifndef TOMENET_WIN32_COMPAT_LIBGEN_H
#define TOMENET_WIN32_COMPAT_LIBGEN_H

#ifdef __cplusplus
extern "C" {
#endif
char *dirname(char *path);
char *basename(char *path);
#ifdef __cplusplus
}
#endif

#endif /* TOMENET_WIN32_COMPAT_LIBGEN_H */
