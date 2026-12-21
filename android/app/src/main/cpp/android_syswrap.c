#include <android/log.h>
#include <ifaddrs.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define LOG_TAG "TomeNET-SysWrap"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

/* Declared in main_android.c */
extern bool android_is_worker_thread(void);
extern void android_notify_exit(int status);
extern bool android_clipboard_copy(const char *text);
extern bool android_clipboard_paste_to_file(const char *path);

extern void __real_exit(int status) __attribute__((noreturn));
extern int __real_system(const char *command);

/*
 * Intercepts exit() calls made by upstream quit()/client.c so terminating the
 * TomeNET client on the worker thread unwinds ONLY the worker thread instead
 * of killing the Android UI process.
 */
void __wrap_exit(int status) {
    if (android_is_worker_thread()) {
        LOGI("Worker thread intercepted exit(%d)", status);
        android_notify_exit(status);
        pthread_exit(NULL);
    }
    __real_exit(status);
}

/*
 * Unescape single-quoted shell text produced by c-util.c:
 * echo -n '<buf_esc>' | xclip -sel clip
 */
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

/*
 * Intercepts upstream system() calls:
 * - Bridges xclip copy/paste commands directly to Android ClipboardManager.
 * - Handles uname -a > <file> cleanly without spawning a shell.
 * - Cleanly fails unsupported desktop tools (7z, wget, import, sha256sum)
 *   so TomeNET shows a friendly in-game error instead of hanging.
 */
int __wrap_system(const char *command) {
    if (!command) return 0;

    if (strstr(command, "xclip -sel clip -o > __clipboard__") != NULL) {
        return android_clipboard_paste_to_file("__clipboard__") ? 0 : 1;
    }

    if (strstr(command, "| xclip -sel clip") != NULL) {
        char buf[4096];
        extract_xclip_copy_payload(command, buf, sizeof(buf));
        return android_clipboard_copy(buf) ? 0 : 1;
    }

    if (strncmp(command, "uname -a > ", 11) == 0) {
        const char *target = command + 11;
        FILE *fp = fopen(target, "w");
        if (fp) {
            fputs("Android arm64-v8a TomeNET-Android\n", fp);
            fclose(fp);
            return 0;
        }
        return 1;
    }

    LOGW("Blocked unsupported desktop system() command: %.120s", command);
    return 127;
}

extern int __real_getifaddrs(struct ifaddrs **ifap);
extern void __real_freeifaddrs(struct ifaddrs *ifa);

/*
 * Upstream c-init.c calls getifaddrs(&ifaddr) with an uninitialized local pointer
 * and without checking the return value. On Android 11+ SELinux may block netlink
 * queries and leave *ifap untouched if not initialized to NULL here.
 */
int __wrap_getifaddrs(struct ifaddrs **ifap) {
    if (!ifap) return -1;
    *ifap = NULL;
    int rc = __real_getifaddrs(ifap);
    if (rc != 0) {
        *ifap = NULL;
    }
    return rc;
}

void __wrap_freeifaddrs(struct ifaddrs *ifa) {
    if (ifa) {
        __real_freeifaddrs(ifa);
    }
}
