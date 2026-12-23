#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef _CRT_SECURE_NO_WARNINGS
#define _CRT_SECURE_NO_WARNINGS
#endif
#include <winsock2.h>
#include <windows.h>
#include <direct.h>
#include <errno.h>
#include <io.h>
#include <process.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "dirent.h"
#include "glob.h"
#include "ifaddrs.h"
#include "libgen.h"
#include "pwd.h"
#include "sys/ioctl.h"
#include "sys/time.h"

/* Declared in main_jni.c */
extern bool host_is_worker_thread(void);
extern void host_notify_exit(int status);
extern bool host_clipboard_copy(const char *text);
extern bool host_clipboard_paste_to_file(const char *path);

/* Note: c-util.c:147 provides Sleep()-based usleep(long) when WIN32 is defined via winsock2.h */

unsigned int sleep(unsigned int sec) {
    Sleep(sec * 1000u);
    return 0;
}

int setenv(const char *name, const char *value, int overwrite) {
    if (!name || !value) return -1;
    if (!overwrite && getenv(name) != NULL) return 0;
    return _putenv_s(name, value) == 0 ? 0 : -1;
}

int tomenet_mkdir_posix(const char *path, int mode) {
    (void)mode;
    return _mkdir(path);
}

int ftruncate(int fd, long length) {
    return _chsize(fd, length);
}

int fsync(int fd) {
    return _commit(fd);
}

int getifaddrs(struct ifaddrs **ifap) {
    if (ifap) *ifap = NULL;
    return 0;
}

void freeifaddrs(struct ifaddrs *ifa) {
    (void)ifa;
}

int ioctl(int fd, unsigned long request, ...) {
    (void)fd;
    (void)request;
    return -1;
}

static int glob_str_cmp(const void *a, const void *b) {
    return strcmp(*(const char *const *)a, *(const char *const *)b);
}

int glob(const char *pattern, int flags, int (*errfunc)(const char *, int), glob_t *pglob) {
    (void)errfunc;
    if (!pattern || !pglob) return GLOB_NOMATCH;
    pglob->gl_pathc = 0;
    pglob->gl_pathv = NULL;
    pglob->gl_offs = 0;

    WIN32_FIND_DATAA fd;
    HANDLE h = FindFirstFileA(pattern, &fd);
    if (h == INVALID_HANDLE_VALUE) {
        return GLOB_NOMATCH;
    }

    char dir_prefix[MAX_PATH] = "";
    const char *last_sep = NULL;
    for (const char *p = pattern; *p; p++) {
        if (*p == '/' || *p == '\\') last_sep = p;
    }
    if (last_sep) {
        size_t dlen = (size_t)(last_sep - pattern + 1);
        if (dlen < sizeof(dir_prefix)) {
            memcpy(dir_prefix, pattern, dlen);
            dir_prefix[dlen] = '\0';
        }
    }

    size_t cap = 16;
    char **list = (char **)calloc(cap + 1, sizeof(char *));
    size_t count = 0;

    do {
        if (strcmp(fd.cFileName, ".") == 0 || strcmp(fd.cFileName, "..") == 0) continue;
        if (count >= cap) {
            cap *= 2;
            char **next = (char **)realloc(list, (cap + 1) * sizeof(char *));
            if (!next) break;
            list = next;
        }
        size_t full_len = strlen(dir_prefix) + strlen(fd.cFileName) + 1;
        char *entry = (char *)malloc(full_len);
        if (!entry) break;
        snprintf(entry, full_len, "%s%s", dir_prefix, fd.cFileName);
        list[count++] = entry;
    } while (FindNextFileA(h, &fd));

    FindClose(h);
    if (count == 0) {
        free(list);
        return GLOB_NOMATCH;
    }
    list[count] = NULL;
    if (!(flags & GLOB_NOSORT) && count > 1) {
        qsort(list, count, sizeof(char *), glob_str_cmp);
    }
    pglob->gl_pathc = count;
    pglob->gl_pathv = list;
    return 0;
}

void globfree(glob_t *pglob) {
    if (!pglob || !pglob->gl_pathv) return;
    for (size_t i = 0; i < pglob->gl_pathc; i++) {
        free(pglob->gl_pathv[i]);
    }
    free(pglob->gl_pathv);
    pglob->gl_pathv = NULL;
    pglob->gl_pathc = 0;
}

int gettimeofday(struct timeval *tv, struct timezone *tz) {
    (void)tz;
    if (!tv) return -1;
    FILETIME ft;
    GetSystemTimeAsFileTime(&ft);
    ULARGE_INTEGER uli;
    uli.LowPart = ft.dwLowDateTime;
    uli.HighPart = ft.dwHighDateTime;
    /* 100ns intervals since Jan 1, 1601 -> Unix epoch Jan 1, 1970 */
    const uint64_t EPOCH_DIFF = 116444736000000000ULL;
    uint64_t usec = (uli.QuadPart - EPOCH_DIFF) / 10ULL;
    tv->tv_sec = (long)(usec / 1000000ULL);
    tv->tv_usec = (long)(usec % 1000000ULL);
    return 0;
}

/* --------------------------------------------------------------------------
 * POSIX dirent over Win32 FindFirstFileA/FindNextFileA
 * -------------------------------------------------------------------------- */

struct tomenet_win32_dir {
    HANDLE handle;
    WIN32_FIND_DATAA data;
    struct dirent entry;
    bool first;
    bool done;
    char pattern[MAX_PATH + 4];
};

DIR *opendir(const char *path) {
    if (!path || !path[0]) return NULL;
    DIR *d = (DIR *)calloc(1, sizeof(DIR));
    if (!d) return NULL;

    size_t len = strlen(path);
    if (len + 3 >= sizeof(d->pattern)) {
        free(d);
        return NULL;
    }
    strcpy(d->pattern, path);
    if (d->pattern[len - 1] != '/' && d->pattern[len - 1] != '\\') {
        strcat(d->pattern, "\\");
    }
    strcat(d->pattern, "*");

    d->handle = FindFirstFileA(d->pattern, &d->data);
    if (d->handle == INVALID_HANDLE_VALUE) {
        free(d);
        return NULL;
    }
    d->first = true;
    d->done = false;
    return d;
}

struct dirent *readdir(DIR *dir) {
    if (!dir || dir->done) return NULL;
    if (dir->first) {
        dir->first = false;
    } else {
        if (!FindNextFileA(dir->handle, &dir->data)) {
            dir->done = true;
            return NULL;
        }
    }
    strncpy(dir->entry.d_name, dir->data.cFileName, sizeof(dir->entry.d_name) - 1);
    dir->entry.d_name[sizeof(dir->entry.d_name) - 1] = '\0';
    dir->entry.d_type = (dir->data.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) ? DT_DIR : DT_REG;
    return &dir->entry;
}

void rewinddir(DIR *dir) {
    if (!dir) return;
    if (dir->handle != INVALID_HANDLE_VALUE) {
        FindClose(dir->handle);
    }
    dir->handle = FindFirstFileA(dir->pattern, &dir->data);
    dir->first = (dir->handle != INVALID_HANDLE_VALUE);
    dir->done = !dir->first;
}

int closedir(DIR *dir) {
    if (!dir) return -1;
    if (dir->handle != INVALID_HANDLE_VALUE) {
        FindClose(dir->handle);
    }
    free(dir);
    return 0;
}

/* --------------------------------------------------------------------------
 * POSIX libgen dirname()/basename()
 * -------------------------------------------------------------------------- */

static char g_dot[] = ".";
static char g_slash[] = "/";

char *dirname(char *path) {
    if (!path || !path[0]) return g_dot;
    size_t len = strlen(path);
    while (len > 1 && (path[len - 1] == '/' || path[len - 1] == '\\')) {
        path[--len] = '\0';
    }
    char *last = NULL;
    for (char *p = path; *p; p++) {
        if (*p == '/' || *p == '\\') last = p;
    }
    if (!last) return g_dot;
    if (last == path) return g_slash;
    *last = '\0';
    return path;
}

char *basename(char *path) {
    if (!path || !path[0]) return g_dot;
    size_t len = strlen(path);
    while (len > 1 && (path[len - 1] == '/' || path[len - 1] == '\\')) {
        path[--len] = '\0';
    }
    char *last = NULL;
    for (char *p = path; *p; p++) {
        if (*p == '/' || *p == '\\') last = p;
    }
    return last ? (last + 1) : path;
}

/* --------------------------------------------------------------------------
 * POSIX pwd stubs
 * -------------------------------------------------------------------------- */

static char g_pw_name[128] = "player";
static char g_pw_dir[1024] = ".";
static struct passwd g_pw = { g_pw_name, "", 1000, 1000, "TomeNET", g_pw_dir, "" };

struct passwd *getpwuid(int uid) {
    (void)uid;
    const char *home = getenv("HOME");
    if (home && home[0]) {
        strncpy(g_pw_dir, home, sizeof(g_pw_dir) - 1);
        g_pw_dir[sizeof(g_pw_dir) - 1] = '\0';
    }
    const char *user = getenv("USERNAME");
    if (user && user[0]) {
        strncpy(g_pw_name, user, sizeof(g_pw_name) - 1);
        g_pw_name[sizeof(g_pw_name) - 1] = '\0';
    }
    return &g_pw;
}

struct passwd *getpwnam(const char *name) {
    (void)name;
    return getpwuid(1000);
}

/* --------------------------------------------------------------------------
 * Host exit() and system() interception (same contract as android_syswrap.c)
 * -------------------------------------------------------------------------- */

void tomenet_host_exit(int status) {
    if (host_is_worker_thread()) {
        fprintf(stderr, "[I/TomeNET-SysWrap] Worker thread intercepted exit(%d)\n", status);
        fflush(stderr);
        host_notify_exit(status);
        _endthreadex((unsigned)status);
    }
    exit(status);
}

static void extract_xclip_copy_payload(const char *cmd, char *out, size_t out_cap) {
    const char *start = strstr(cmd, "echo -n '");
    const char *end = strstr(cmd, "' | xclip");
    if (!start || !end || end < start + 9) {
        if (out_cap > 0) out[0] = '\0';
        return;
    }
    start += 9;
    size_t j = 0;
    for (const char *p = start; p < end && j + 1 < out_cap; ) {
        if (p + 3 < end && p[0] == '\'' && p[1] == '\\' && p[2] == '\'' && p[3] == '\'') {
            out[j++] = '\'';
            p += 4;
        } else {
            out[j++] = *p++;
        }
    }
    out[j] = '\0';
}

int tomenet_host_system(const char *command) {
    if (!command) return 0;

    if (strstr(command, "xclip -sel clip -o > __clipboard__") != NULL) {
        return host_clipboard_paste_to_file("__clipboard__") ? 0 : 1;
    }

    if (strstr(command, "| xclip -sel clip") != NULL) {
        char buf[4096];
        extract_xclip_copy_payload(command, buf, sizeof(buf));
        return host_clipboard_copy(buf) ? 0 : 1;
    }

    if (strncmp(command, "uname -a > ", 11) == 0) {
        const char *target = command + 11;
        FILE *fp = fopen(target, "w");
        if (fp) {
            fputs("Windows x86_64 TomeNET-Desktop\n", fp);
            fclose(fp);
            return 0;
        }
        return 1;
    }

    fprintf(stderr, "[W/TomeNET-SysWrap] Blocked unsupported desktop system() command: %.120s\n", command);
    fflush(stderr);
    return 127;
}

FILE *tomenet_host_fopen(const char *path, const char *mode) {
    /*
     * Upstream uses fseek(fp, negative_offset, SEEK_CUR) and ftell() in both
     * c-files.c:my_fgetc() (nested %:file.prf includes) and c-cmd.c:fgets_inverse()
     * (reverse log/file viewing). In Windows CRT text mode ("r"), fread() strips
     * '\r' from CRLF files so fseek offsets drift mid-line. Opening read streams
     * in binary mode matches POSIX fopen() semantics while tomenet_host_fgets()
     * normalizes CRLF -> LF for line-based readers.
     */
    if (mode) {
        if (strcmp(mode, "r") == 0) {
            return fopen(path, "rb");
        }
        if (strcmp(mode, "r+") == 0) {
            return fopen(path, "r+b");
        }
    }
    return fopen(path, mode);
}

char *tomenet_host_fgets(char *buf, int n, FILE *stream) {
    char *res = fgets(buf, n, stream);
    if (res) {
        size_t len = strlen(res);
        if (len >= 2 && res[len - 1] == '\n' && res[len - 2] == '\r') {
            res[len - 2] = '\n';
            res[len - 1] = '\0';
        }
    }
    return res;
}

int tomenet_host_rename(const char *oldpath, const char *newpath) {
    if (!oldpath || !newpath) {
        errno = EINVAL;
        return -1;
    }
    if (MoveFileExA(oldpath, newpath, MOVEFILE_REPLACE_EXISTING)) {
        return 0;
    }
    errno = EACCES;
    return -1;
}
