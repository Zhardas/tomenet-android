#ifndef TOMENET_WIN32_COMPAT_DIRENT_H
#define TOMENET_WIN32_COMPAT_DIRENT_H

#include <stddef.h>

#define DT_UNKNOWN 0
#define DT_DIR     4
#define DT_REG     8

struct dirent {
    unsigned char d_type;
    char d_name[260];
};

typedef struct tomenet_win32_dir DIR;

#ifdef __cplusplus
extern "C" {
#endif
DIR *opendir(const char *path);
struct dirent *readdir(DIR *dir);
int closedir(DIR *dir);
void rewinddir(DIR *dir);
#ifdef __cplusplus
}
#endif

#endif /* TOMENET_WIN32_COMPAT_DIRENT_H */
