#ifdef _WIN32
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <winsock2.h>
#include <windows.h>
#include <direct.h>
#include <process.h>
#endif

#include <jni.h>
#include <signal.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifdef _WIN32
#define LOG_TAG "TomeNET-Desktop"
#define LOGI(...) do { fprintf(stderr, "[I/" LOG_TAG "] " __VA_ARGS__); fprintf(stderr, "\n"); fflush(stderr); } while (0)
#define LOGW(...) do { fprintf(stderr, "[W/" LOG_TAG "] " __VA_ARGS__); fprintf(stderr, "\n"); fflush(stderr); } while (0)
#define LOGE(...) do { fprintf(stderr, "[E/" LOG_TAG "] " __VA_ARGS__); fprintf(stderr, "\n"); fflush(stderr); } while (0)
#else
#include <android/log.h>
#include <pthread.h>
#include <unistd.h>
#define LOG_TAG "TomeNET-Native"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#endif

#include "angband.h"
#include "host_input.h"

#ifdef _WIN32
static CRITICAL_SECTION g_snapshot_cs;
static INIT_ONCE g_snapshot_cs_once = INIT_ONCE_STATIC_INIT;
static BOOL CALLBACK init_snapshot_cs_cb(PINIT_ONCE once, PVOID param, PVOID *ctx) {
    (void)once; (void)param; (void)ctx;
    InitializeCriticalSection(&g_snapshot_cs);
    return TRUE;
}
static inline void snapshot_lock(void) {
    InitOnceExecuteOnce(&g_snapshot_cs_once, init_snapshot_cs_cb, NULL, NULL);
    EnterCriticalSection(&g_snapshot_cs);
}
static inline void snapshot_unlock(void) {
    LeaveCriticalSection(&g_snapshot_cs);
}
#else
static pthread_mutex_t g_snapshot_mutex = PTHREAD_MUTEX_INITIALIZER;
static inline void snapshot_lock(void) { pthread_mutex_lock(&g_snapshot_mutex); }
static inline void snapshot_unlock(void) { pthread_mutex_unlock(&g_snapshot_mutex); }
#endif

/* Upstream entry point renamed via CMake -Dmain=tomenet_client_main on client.c */
extern int tomenet_client_main(int argc, char **argv);

/* Upstream x11_socket watched by SocketReadable() in common/net-unix.c */
extern int x11_socket;

/* Upstream globals required when compiling with -DUSE_X11 and USE_GRAPHICS */
long x11_win_term_main = 0;
bool disable_tileset_caching = FALSE;
bool disable_tile_cache = FALSE;

#define HOST_PALETTE_MAX 64
#define HOST_MIN_SUB_COLS 10
#define HOST_MAX_SUB_COLS 200
#define HOST_MIN_SUB_ROWS 4
#define HOST_MAX_SUB_ROWS 120

typedef struct HostTermData {
    term t;
    int idx;
    bool initialized;

    /* Engine-thread-owned back buffer */
    int cols;
    int rows;
    uint32_t *back_chars;
    uint8_t *back_attrs;
    int back_cx;
    int back_cy;
    bool back_cv;
    char font_name[64];

    /* Published snapshot buffer protected by g_snapshot_mutex */
    int pub_cols;
    int pub_rows;
    uint32_t *pub_chars;
    uint8_t *pub_attrs;
    int pub_cx;
    int pub_cy;
    bool pub_cv;
    bool pub_visible;
    char pub_title[64];
    uint64_t generation;
} HostTermData;

static HostTermData g_terms[ANGBAND_TERM_MAX];

static uint32_t g_fg_palette[HOST_PALETTE_MAX];
static uint32_t g_bg_palette[HOST_PALETTE_MAX];
static uint32_t g_pub_fg_palette[HOST_PALETTE_MAX];
static uint32_t g_pub_bg_palette[HOST_PALETTE_MAX];
static uint32_t g_palette_gen = 1;

/* JNI / Worker thread state */
static JavaVM *g_jvm = NULL;
static jclass g_bridge_class = NULL;
static jmethodID g_mid_on_dirty = NULL;
static jmethodID g_mid_on_exit = NULL;
static jmethodID g_mid_on_beep = NULL;
static jmethodID g_mid_clip_copy = NULL;
static jmethodID g_mid_clip_paste = NULL;

#ifdef _WIN32
static DWORD g_worker_tid = 0;
static volatile LONG g_dirty_notified = 0;
#else
static pthread_t g_worker_thread;
static volatile bool g_dirty_notified = false;
#endif
static volatile bool g_worker_running = false;
static volatile bool g_worker_started = false;

typedef struct {
    char files_dir[1024];
    char cache_dir[1024];
    int argc;
    char **argv;
} WorkerArgs;

/* Forward declarations */
static errr host_term_init_one(int term_idx);
static void host_resize_window(int term_idx, int cols, int rows);
static void host_publish_term(HostTermData *td);
static void host_publish_palette(void);
static void host_notify_dirty(void);

/* --------------------------------------------------------------------------
 * JNI helpers
 * -------------------------------------------------------------------------- */

static JNIEnv *get_jni_env(bool *out_attached) {
    *out_attached = false;
    if (!g_jvm) return NULL;
    JNIEnv *env = NULL;
    jint res = (*g_jvm)->GetEnv(g_jvm, (void **)&env, JNI_VERSION_1_6);
    if (res == JNI_EDETACHED) {
#ifdef _WIN32
        if ((*g_jvm)->AttachCurrentThread(g_jvm, (void **)&env, NULL) == JNI_OK) {
#else
        if ((*g_jvm)->AttachCurrentThread(g_jvm, &env, NULL) == JNI_OK) {
#endif
            *out_attached = true;
            return env;
        }
        return NULL;
    }
    return (res == JNI_OK) ? env : NULL;
}

bool host_is_worker_thread(void) {
#ifdef _WIN32
    return g_worker_running && (GetCurrentThreadId() == g_worker_tid);
#else
    return g_worker_running && pthread_equal(pthread_self(), g_worker_thread);
#endif
}

static void host_notify_dirty(void) {
    if (!g_bridge_class || !g_mid_on_dirty) return;
    /* Coalesce repeated dirty notifications until Kotlin polls */
#ifdef _WIN32
    bool should_notify = (InterlockedCompareExchange(&g_dirty_notified, 1, 0) == 0);
#else
    bool should_notify = __sync_bool_compare_and_swap(&g_dirty_notified, false, true);
#endif
    if (should_notify) {
        bool attached = false;
        JNIEnv *env = get_jni_env(&attached);
        if (env) {
            (*env)->CallStaticVoidMethod(env, g_bridge_class, g_mid_on_dirty);
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
            if (attached) (*g_jvm)->DetachCurrentThread(g_jvm);
        }
    }
}

void host_notify_exit(int status) {
    g_worker_running = false;
    if (!g_bridge_class || !g_mid_on_exit) return;
    bool attached = false;
    JNIEnv *env = get_jni_env(&attached);
    if (env) {
        (*env)->CallStaticVoidMethod(env, g_bridge_class, g_mid_on_exit, (jint)status);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        if (attached) (*g_jvm)->DetachCurrentThread(g_jvm);
    }
}

static void host_notify_beep(void) {
    if (!g_bridge_class || !g_mid_on_beep) return;
    bool attached = false;
    JNIEnv *env = get_jni_env(&attached);
    if (env) {
        (*env)->CallStaticVoidMethod(env, g_bridge_class, g_mid_on_beep);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        if (attached) (*g_jvm)->DetachCurrentThread(g_jvm);
    }
}

bool host_clipboard_copy(const char *text) {
    if (!g_bridge_class || !g_mid_clip_copy || !text) return false;
    bool attached = false;
    JNIEnv *env = get_jni_env(&attached);
    if (!env) return false;
    jstring jtext = (*env)->NewStringUTF(env, text);
    (*env)->CallStaticVoidMethod(env, g_bridge_class, g_mid_clip_copy, jtext);
    (*env)->DeleteLocalRef(env, jtext);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        if (attached) (*g_jvm)->DetachCurrentThread(g_jvm);
        return false;
    }
    if (attached) (*g_jvm)->DetachCurrentThread(g_jvm);
    return true;
}

bool host_clipboard_paste_to_file(const char *path) {
    if (!g_bridge_class || !g_mid_clip_paste || !path) return false;
    bool attached = false;
    JNIEnv *env = get_jni_env(&attached);
    if (!env) return false;
    jstring jstr = (jstring)(*env)->CallStaticObjectMethod(env, g_bridge_class, g_mid_clip_paste);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        if (attached) (*g_jvm)->DetachCurrentThread(g_jvm);
        return false;
    }
    bool ok = false;
    if (jstr) {
        const char *utf = (*env)->GetStringUTFChars(env, jstr, NULL);
        if (utf) {
            FILE *fp = fopen(path, "w");
            if (fp) {
                fputs(utf, fp);
                fclose(fp);
                ok = true;
            }
            (*env)->ReleaseStringUTFChars(env, jstr, utf);
        }
        (*env)->DeleteLocalRef(env, jstr);
    }
    if (attached) (*g_jvm)->DetachCurrentThread(g_jvm);
    return ok;
}

/* --------------------------------------------------------------------------
 * Palette helpers
 * -------------------------------------------------------------------------- */

static void host_init_palette_from_colormap(void) {
    memset(g_fg_palette, 0, sizeof(g_fg_palette));
    memset(g_bg_palette, 0, sizeof(g_bg_palette));

    uint32_t base_bg = 0xFF000000u | (client_color_map[0] & 0x00FFFFFFu);
    for (int i = 0; i < HOST_PALETTE_MAX; i++) {
        g_fg_palette[i] = 0xFFFFFFFFu;
        g_bg_palette[i] = base_bg;
    }

    for (int i = 0; i < CLIENT_PALETTE_SIZE && i < HOST_PALETTE_MAX; i++) {
        g_fg_palette[i] = 0xFF000000u | (client_color_map[i] & 0x00FFFFFFu);
        g_bg_palette[i] = base_bg;
    }

#ifdef EXTENDED_BG_COLOURS
    for (int i = 0; i < TERMX_AMT && (CLIENT_PALETTE_SIZE + i) < HOST_PALETTE_MAX; i++) {
        g_fg_palette[CLIENT_PALETTE_SIZE + i] = 0xFF000000u | (client_ext_color_map[i][0] & 0x00FFFFFFu);
        g_bg_palette[CLIENT_PALETTE_SIZE + i] = 0xFF000000u | (client_ext_color_map[i][1] & 0x00FFFFFFu);
    }
#endif

    host_publish_palette();
}

static void host_publish_palette(void) {
    snapshot_lock();
    memcpy(g_pub_fg_palette, g_fg_palette, sizeof(g_pub_fg_palette));
    memcpy(g_pub_bg_palette, g_bg_palette, sizeof(g_pub_bg_palette));
    g_palette_gen++;
    snapshot_unlock();
    host_notify_dirty();
}

/* --------------------------------------------------------------------------
 * Buffer & Snapshot helpers
 * -------------------------------------------------------------------------- */

static void host_term_alloc_back(HostTermData *td, int cols, int rows) {
    size_t cells = (size_t)cols * (size_t)rows;
    uint32_t *new_chars = (uint32_t *)malloc(cells * sizeof(uint32_t));
    uint8_t *new_attrs = (uint8_t *)malloc(cells * sizeof(uint8_t));
    if (!new_chars || !new_attrs) {
        free(new_chars);
        free(new_attrs);
        return;
    }

    for (size_t i = 0; i < cells; i++) {
        new_chars[i] = ' ';
        new_attrs[i] = 0;
    }

    if (td->back_chars && td->back_attrs && td->cols > 0 && td->rows > 0) {
        int copy_c = cols < td->cols ? cols : td->cols;
        int copy_r = rows < td->rows ? rows : td->rows;
        for (int y = 0; y < copy_r; y++) {
            memcpy(new_chars + (size_t)y * cols, td->back_chars + (size_t)y * td->cols, (size_t)copy_c * sizeof(uint32_t));
            memcpy(new_attrs + (size_t)y * cols, td->back_attrs + (size_t)y * td->cols, (size_t)copy_c * sizeof(uint8_t));
        }
    }

    free(td->back_chars);
    free(td->back_attrs);
    td->back_chars = new_chars;
    td->back_attrs = new_attrs;
    td->cols = cols;
    td->rows = rows;
}

static void host_publish_term(HostTermData *td) {
    if (!td || !td->back_chars || !td->back_attrs || td->cols <= 0 || td->rows <= 0) return;

    size_t cells = (size_t)td->cols * (size_t)td->rows;
    snapshot_lock();
    if (td->pub_cols != td->cols || td->pub_rows != td->rows || !td->pub_chars || !td->pub_attrs) {
        free(td->pub_chars);
        free(td->pub_attrs);
        td->pub_chars = (uint32_t *)malloc(cells * sizeof(uint32_t));
        td->pub_attrs = (uint8_t *)malloc(cells * sizeof(uint8_t));
        td->pub_cols = td->cols;
        td->pub_rows = td->rows;
    }
    if (td->pub_chars && td->pub_attrs) {
        memcpy(td->pub_chars, td->back_chars, cells * sizeof(uint32_t));
        memcpy(td->pub_attrs, td->back_attrs, cells * sizeof(uint8_t));
    }
    td->pub_cx = td->back_cx;
    td->pub_cy = td->back_cy;
    td->pub_cv = td->back_cv;
    td->pub_visible = td->initialized && (ang_term[td->idx] != NULL);
    strncpy(td->pub_title, ang_term_name[td->idx], sizeof(td->pub_title) - 1);
    td->pub_title[sizeof(td->pub_title) - 1] = '\0';
    td->generation++;
    snapshot_unlock();

    host_notify_dirty();
}

/* --------------------------------------------------------------------------
 * Event Processing (drains Android UI queue on the TomeNET engine thread)
 * -------------------------------------------------------------------------- */

static errr host_check_events(bool wait) {
    HostEvent ev;
    bool handled = false;

    while (host_input_pop(&ev, wait && !handled)) {
        handled = true;
        wait = false; /* Process any remaining queued events without blocking */

        switch (ev.type) {
            case HEV_KEY_SEQUENCE: {
#ifdef ENABLE_SHIFT_SPECIALKEYS
                if (ev.shift_mask & 0x01) inkey_shift_special |= 0x1;
                if (ev.shift_mask & 0x02) inkey_shift_special |= 0x2;
                if (ev.shift_mask & 0x04) inkey_shift_special |= 0x4;
#endif
                for (uint8_t i = 0; i < ev.seq_len; i++) {
                    Term_keypress((int)ev.seq[i]);
                }
                break;
            }
            case HEV_RESIZE_TERM: {
                if (ev.term_idx >= 0 && ev.term_idx < ANGBAND_TERM_MAX && term_get_visibility(ev.term_idx)) {
                    host_resize_window(ev.term_idx, ev.arg1, ev.arg2);
                }
                break;
            }
            case HEV_SET_TERM_VISIBLE: {
                if (ev.term_idx >= 1 && ev.term_idx < ANGBAND_TERM_MAX) {
                    bool want = (ev.arg1 != 0);
                    bool cur = term_get_visibility(ev.term_idx);
                    if (want != cur) {
                        term_toggle_visibility(ev.term_idx);
                        if (in_game) {
                            window_stuff();
                        }
                    }
                }
                break;
            }
            case HEV_SET_BIGMAP: {
                bool want_big = (ev.arg1 != 0);
                int target_rows = want_big ? (MAX_SCREEN_HGT + SCREEN_PAD_Y) : (SCREEN_HGT + SCREEN_PAD_Y);
                host_resize_window(0, DEFAULT_TERM_WID, target_rows);
                break;
            }
            case HEV_QUIT: {
                quit_no_prompt = TRUE;
                quit(NULL);
                break;
            }
            default:
                break;
        }
    }

    return handled ? 0 : 1;
}

/* --------------------------------------------------------------------------
 * z-term Hooks
 * -------------------------------------------------------------------------- */

static void Term_nuke_host(term *t) {
    HostTermData *td = (HostTermData *)(t->data);
    if (!td) return;

    term_prefs[td->idx].columns = td->cols;
    term_prefs[td->idx].lines = td->rows;

    free(td->back_chars);
    free(td->back_attrs);
    td->back_chars = NULL;
    td->back_attrs = NULL;
    td->initialized = false;

    snapshot_lock();
    td->pub_visible = false;
    td->generation++;
    snapshot_unlock();

    t->data = NULL;
    host_notify_dirty();
}

static errr Term_xtra_host(int n, int v) {
    HostTermData *td = (HostTermData *)(Term ? Term->data : NULL);

    switch (n) {
        case TERM_XTRA_EVENT:
            return host_check_events(v != 0);

        case TERM_XTRA_BORED:
            return host_check_events(false);

        case TERM_XTRA_FLUSH:
            while (host_check_events(false) == 0) {
                /* drain */
            }
            return 0;

        case TERM_XTRA_CLEAR:
            if (td && td->back_chars && td->back_attrs) {
                size_t cells = (size_t)td->cols * (size_t)td->rows;
                for (size_t i = 0; i < cells; i++) {
                    td->back_chars[i] = ' ';
                    td->back_attrs[i] = 0;
                }
            }
            return 0;

        case TERM_XTRA_FRESH:
            if (td && Term && Term->scr) {
                td->back_cv = (!Term->scr->cu && Term->scr->cv) ? true : false;
                td->back_cx = Term->scr->cx;
                td->back_cy = Term->scr->cy;
                host_publish_term(td);
            }
            return 0;

        case TERM_XTRA_NOISE:
            host_notify_beep();
            return 0;

        case TERM_XTRA_DELAY:
            if (v > 0) {
#ifdef _WIN32
                Sleep((DWORD)v);
#else
                usleep((useconds_t)(v * 1000));
#endif
            }
            return 0;

        case TERM_XTRA_LEVEL:
        case TERM_XTRA_SHAPE:
        case TERM_XTRA_FROSH:
        case TERM_XTRA_REACT:
        case TERM_XTRA_ALIVE:
            return 0;

        default:
            return 1;
    }
}

static errr Term_wipe_host(int x, int y, int n) {
    HostTermData *td = (HostTermData *)(Term ? Term->data : NULL);
    if (!td || !td->back_chars || !td->back_attrs) return 0;
    if (y < 0 || y >= td->rows || n <= 0) return 0;

    int x0 = x < 0 ? 0 : x;
    int x1 = x + n;
    if (x1 > td->cols) x1 = td->cols;
    size_t row_off = (size_t)y * (size_t)td->cols;
    for (int col = x0; col < x1; col++) {
        td->back_chars[row_off + col] = ' ';
        td->back_attrs[row_off + col] = 0;
    }
    return 0;
}

static errr Term_curs_host(int x, int y) {
    HostTermData *td = (HostTermData *)(Term ? Term->data : NULL);
    if (!td) return 0;
    td->back_cx = x;
    td->back_cy = y;
    td->back_cv = true;
    return 0;
}

static errr Term_text_host(int x, int y, int n, byte a, cptr s) {
    HostTermData *td = (HostTermData *)(Term ? Term->data : NULL);
    if (!td || !td->back_chars || !td->back_attrs || !s) return 0;
    if (y < 0 || y >= td->rows || n <= 0) return 0;

    if (Term && td->idx == 0 &&
        x >= SCREEN_PAD_LEFT && x < SCREEN_PAD_LEFT + screen_wid &&
        y >= SCREEN_PAD_TOP && y < SCREEN_PAD_TOP + screen_hgt) {
        flick_global_x = x;
        flick_global_y = y;
    } else {
        flick_global_x = 0;
    }

    byte resolved = term2attr(a);
#ifndef EXTENDED_COLOURS_PALANIM
 #ifndef EXTENDED_BG_COLOURS
    resolved &= 0x0F;
 #else
    resolved &= 0x1F;
 #endif
#else
 #ifndef EXTENDED_BG_COLOURS
    resolved &= 0x1F;
 #else
    resolved &= 0x3F;
 #endif
#endif

    size_t row_off = (size_t)y * (size_t)td->cols;
    for (int i = 0; i < n; i++) {
        int col = x + i;
        if (col < 0) continue;
        if (col >= td->cols) break;
        unsigned char ch = (unsigned char)s[i];
        td->back_chars[row_off + col] = (uint32_t)ch;
        td->back_attrs[row_off + col] = resolved;
    }
    return 0;
}

/* --------------------------------------------------------------------------
 * Terminal Initialization & Resizing
 * -------------------------------------------------------------------------- */

static errr host_term_init_one(int term_idx) {
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX) return 1;
    if (ang_term[term_idx]) return 0;

    HostTermData *td = &g_terms[term_idx];
    td->idx = term_idx;

    int cols = term_prefs[term_idx].columns;
    int rows = term_prefs[term_idx].lines;
    if (term_idx == 0) {
        cols = DEFAULT_TERM_WID;
        if (rows != DEFAULT_TERM_HGT && rows != (MAX_SCREEN_HGT + SCREEN_PAD_Y)) {
            rows = DEFAULT_TERM_HGT;
        }
    } else {
        if (cols < HOST_MIN_SUB_COLS) cols = DEFAULT_TERM_WID;
        if (cols > HOST_MAX_SUB_COLS) cols = HOST_MAX_SUB_COLS;
        if (rows < HOST_MIN_SUB_ROWS) rows = DEFAULT_TERM_HGT;
        if (rows > HOST_MAX_SUB_ROWS) rows = HOST_MAX_SUB_ROWS;
    }

    if (strlen(term_prefs[term_idx].font) > 0) {
        strncpy(td->font_name, term_prefs[term_idx].font, sizeof(td->font_name) - 1);
        td->font_name[sizeof(td->font_name) - 1] = '\0';
    } else {
        strcpy(td->font_name, "9x15");
    }

    host_term_alloc_back(td, cols, rows);
    int key_buf = (term_idx == 0) ? 1024 : 16;

    term *t = &td->t;
    term_init(t, cols, rows, key_buf);
    t->idx = term_idx;
    t->soft_cursor = TRUE;
    t->attr_blank = TERM_WHITE;
    t->char_blank = ' ';
    t->xtra_hook = Term_xtra_host;
    t->curs_hook = Term_curs_host;
    t->wipe_hook = Term_wipe_host;
    t->text_hook = Term_text_host;
    t->nuke_hook = Term_nuke_host;
    t->data = td;

    td->initialized = true;
    ang_term[term_idx] = t;
    Term_activate(t);
    host_publish_term(td);
    return 0;
}

static void host_resize_window(int term_idx, int cols, int rows) {
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX) return;
    if (!ang_term[term_idx]) return;

    HostTermData *td = &g_terms[term_idx];

    if (term_idx == 0) {
        bool rounding_down = validate_term_dimensions(0, &cols, &rows);
        if (rounding_down && screen_hgt == SCREEN_HGT) {
            rows = MAX_SCREEN_HGT + SCREEN_PAD_Y;
        }
    } else {
        if (cols < HOST_MIN_SUB_COLS) cols = HOST_MIN_SUB_COLS;
        if (cols > HOST_MAX_SUB_COLS) cols = HOST_MAX_SUB_COLS;
        if (rows < HOST_MIN_SUB_ROWS) rows = HOST_MIN_SUB_ROWS;
        if (rows > HOST_MAX_SUB_ROWS) rows = HOST_MAX_SUB_ROWS;
    }

    if (td->cols == cols && td->rows == rows) return;

    host_term_alloc_back(td, cols, rows);
    term_prefs[term_idx].columns = cols;
    term_prefs[term_idx].lines = rows;

    term *old_term = Term;
    Term_activate(&td->t);
    Term_resize(cols, rows);
    Term_redraw();
    Term_fresh();
    if (old_term) Term_activate(old_term);

    if (term_idx == 0) {
        int new_screen_cols = cols - SCREEN_PAD_X;
        int new_screen_rows = rows - SCREEN_PAD_Y;
        if (new_screen_rows < screen_hgt) {
            clear_from(SCREEN_HGT + SCREEN_PAD_Y - 1);
        }
        if (screen_wid != new_screen_cols || screen_hgt != new_screen_rows) {
            if (new_screen_rows <= SCREEN_HGT) new_screen_rows = SCREEN_HGT;
            else if (new_screen_rows < MAX_SCREEN_HGT) {
                new_screen_rows = (screen_hgt < new_screen_rows) ? MAX_SCREEN_HGT : SCREEN_HGT;
            } else {
                new_screen_rows = MAX_SCREEN_HGT;
            }
            screen_wid = new_screen_cols;
            screen_hgt = new_screen_rows;

            if (in_game) {
#ifndef GLOBAL_BIG_MAP
                if (Client_setup.options[CO_BIGMAP] && rows == DEFAULT_TERM_HGT) {
                    c_cfg.big_map = FALSE;
                    Client_setup.options[CO_BIGMAP] = FALSE;
                } else if (!Client_setup.options[CO_BIGMAP] && rows != DEFAULT_TERM_HGT) {
                    c_cfg.big_map = TRUE;
                    Client_setup.options[CO_BIGMAP] = TRUE;
                }
#else
                global_c_cfg_big_map = (rows != DEFAULT_TERM_HGT) ? TRUE : FALSE;
#endif
                Send_screen_dimensions();
            }
        }
        if (in_game) cmd_redraw();
    } else if (in_game && p_ptr) {
        p_ptr->window |= (PW_INVEN | PW_EQUIP | PW_PLAYER | PW_MSGNOCHAT |
                          PW_MESSAGE | PW_CHAT | PW_CLONEMAP | PW_LAGOMETER |
                          PW_PLAYERLIST | PW_PLAYER2 | PW_SUBINVEN);
        window_stuff();
    }
}

/* --------------------------------------------------------------------------
 * Required USE_X11 Visual Module Symbol Contract (replaces main-x11.c)
 * -------------------------------------------------------------------------- */

errr init_x11(void) {
    LOGI("init_x11() starting TomeNET Compose multi-window visual module");

    int wake_fd = host_input_get_read_fd();
    if (wake_fd < 0) {
        wake_fd = host_input_init();
    }
    if (wake_fd >= 0) {
        x11_socket = wake_fd;
    }

    /* ASCII v1: ensure graphics mode does not attempt X11 pixmap init */
    use_graphics = 0;
    use_graphics_new = 0;

    resize_main_window = resize_main_window_x11;
    host_init_palette_from_colormap();

    for (int i = 0; i < ANGBAND_TERM_MAX; i++) {
        if (i == 0 || term_prefs[i].visible) {
            if (host_term_init_one(i) != 0) {
                LOGE("Failed to initialize host terminal %d", i);
                if (i == 0) return 1;
            }
        } else {
            snapshot_lock();
            g_terms[i].idx = i;
            g_terms[i].pub_visible = false;
            strncpy(g_terms[i].pub_title, ang_term_name[i], sizeof(g_terms[i].pub_title) - 1);
            g_terms[i].generation++;
            snapshot_unlock();
        }
    }

    Term_activate(&g_terms[0].t);
    Term_clear();
    Term_fresh();
    return 0;
}

void resize_main_window_x11(int cols, int rows) {
    host_resize_window(0, cols, rows);
}

void all_term_data_to_term_prefs(void) {
    for (int i = 0; i < ANGBAND_TERM_MAX; i++) {
        if (!term_get_visibility(i)) continue;
        term_prefs[i].columns = g_terms[i].cols;
        term_prefs[i].lines = g_terms[i].rows;
        term_prefs[i].visible = true;
    }
}

void enable_readability_blue_x11(void) {
    client_color_map[6] = 0x0033ff;
#ifdef EXTENDED_COLOURS_PALANIM
    client_color_map[BASE_PALETTE_SIZE + 6] = 0x0033ff;
#endif
    g_fg_palette[6] = 0xFF0033FFu;
#ifdef EXTENDED_COLOURS_PALANIM
    g_fg_palette[BASE_PALETTE_SIZE + 6] = 0xFF0033FFu;
#endif
    host_publish_palette();
}

void term_toggle_visibility(int term_idx) {
    if (term_idx <= 0 || term_idx >= ANGBAND_TERM_MAX) return;

    if (term_get_visibility(term_idx)) {
        term_prefs[term_idx].columns = g_terms[term_idx].cols;
        term_prefs[term_idx].lines = g_terms[term_idx].rows;
        term_prefs[term_idx].visible = false;
        term_nuke(ang_term[term_idx]);
        ang_term[term_idx] = NULL;
        return;
    }

    term *old_term = Term;
    if (host_term_init_one(term_idx) == 0) {
        term_prefs[term_idx].visible = true;
        if (old_term) Term_activate(old_term);
        else Term_activate(&g_terms[0].t);

        if (p_ptr) {
            p_ptr->window |= (PW_INVEN | PW_EQUIP | PW_PLAYER | PW_MSGNOCHAT |
                              PW_MESSAGE | PW_CHAT | PW_CLONEMAP | PW_LAGOMETER |
                              PW_PLAYERLIST | PW_PLAYER2 | PW_SUBINVEN);
        }
    } else if (old_term) {
        Term_activate(old_term);
    }
}

bool term_get_visibility(int term_idx) {
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX) return false;
    return ang_term[term_idx] != NULL;
}

void set_window_title_x11(int term_idx, cptr title) {
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX || !title) return;
    snapshot_lock();
    strncpy(g_terms[term_idx].pub_title, title, sizeof(g_terms[term_idx].pub_title) - 1);
    g_terms[term_idx].pub_title[sizeof(g_terms[term_idx].pub_title) - 1] = '\0';
    g_terms[term_idx].generation++;
    snapshot_unlock();
    host_notify_dirty();
}

void set_palette(byte c, byte r, byte g, byte b) {
    if (c == 127 || c == 128) {
        host_publish_palette();
        return;
    }

    uint32_t argb = 0xFF000000u | ((uint32_t)r << 16) | ((uint32_t)g << 8) | (uint32_t)b;
    color_table[c][1] = r;
    color_table[c][2] = g;
    color_table[c][3] = b;

#ifdef EXTENDED_BG_COLOURS
    if (c >= CLIENT_PALETTE_SIZE && c < HOST_PALETTE_MAX) {
        g_bg_palette[c] = argb;
    } else if (c < HOST_PALETTE_MAX) {
        g_fg_palette[c] = argb;
    }
#else
    if (c < HOST_PALETTE_MAX) {
        g_fg_palette[c] = argb;
    }
#endif
}

void get_palette(byte c, byte *r, byte *g, byte *b) {
    uint32_t argb = 0;
    if (c < HOST_PALETTE_MAX) {
#ifdef EXTENDED_BG_COLOURS
        argb = (c >= CLIENT_PALETTE_SIZE) ? g_bg_palette[c] : g_fg_palette[c];
#else
        argb = g_fg_palette[c];
#endif
    }
    if (r) *r = (byte)((argb >> 16) & 0xFF);
    if (g) *g = (byte)((argb >> 8) & 0xFF);
    if (b) *b = (byte)(argb & 0xFF);
}

void refresh_palette(void) {
    host_publish_palette();
}

void animate_palette(void) {
    host_publish_palette();
}

void change_font(int s) {
    (void)s;
}

const char *get_font_name(int term_idx) {
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX) return "9x15";
    if (g_terms[term_idx].font_name[0]) return g_terms[term_idx].font_name;
    if (term_prefs[term_idx].font[0]) return term_prefs[term_idx].font;
    return "9x15";
}

void set_font_name(int term_idx, char *fnt) {
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX || !fnt) return;
    strncpy(g_terms[term_idx].font_name, fnt, sizeof(g_terms[term_idx].font_name) - 1);
    g_terms[term_idx].font_name[sizeof(g_terms[term_idx].font_name) - 1] = '\0';
    strncpy(term_prefs[term_idx].font, fnt, sizeof(term_prefs[term_idx].font) - 1);
    term_prefs[term_idx].font[sizeof(term_prefs[term_idx].font) - 1] = '\0';
}

void get_term_main_font_name(char *buf) {
    if (!buf) return;
    strcpy(buf, get_font_name(0));
}

int get_misc_fonts(char *output_list, int max_misc_fonts, int max_font_name_length, int max_fonts) {
    (void)output_list;
    (void)max_misc_fonts;
    (void)max_font_name_length;
    (void)max_fonts;
    return 0;
}

bool ask_for_bigmap(void) {
    return ask_for_bigmap_generic();
}

void store_crecedentials(void) {
    write_mangrc(TRUE, TRUE, FALSE);
}

void resize_term_gfx(int term_idx) {
    (void)term_idx;
}

void tiles_rawpict_scale(void) {
}

/* --------------------------------------------------------------------------
 * Worker thread launching upstream tomenet_client_main()
 * -------------------------------------------------------------------------- */

#ifdef _WIN32
static unsigned __stdcall worker_thread_main(void *arg) {
    WorkerArgs *wa = (WorkerArgs *)arg;
    g_worker_tid = GetCurrentThreadId();

    WSADATA wsa_data;
    WSAStartup(MAKEWORD(2, 2), &wsa_data);

    _putenv_s("HOME", wa->files_dir);
    _putenv_s("TMPDIR", wa->cache_dir);

    char lib_path[1100];
    snprintf(lib_path, sizeof(lib_path), "%s/lib", wa->files_dir);
    _putenv_s("TOMENET_PATH", lib_path);

    if (_chdir(wa->files_dir) != 0) {
        LOGW("_chdir(%s) failed", wa->files_dir);
    }

    LOGI("Starting tomenet_client_main with HOME=%s, TOMENET_PATH=%s, argc=%d",
         wa->files_dir, lib_path, wa->argc);

    int rc = tomenet_client_main(wa->argc, wa->argv);
    LOGI("tomenet_client_main returned %d", rc);

    for (int i = 0; i < wa->argc; i++) free(wa->argv[i]);
    free(wa->argv);
    free(wa);

    host_notify_exit(rc);
    return 0;
}
#else
static void *worker_thread_main(void *arg) {
    WorkerArgs *wa = (WorkerArgs *)arg;

    signal(SIGPIPE, SIG_IGN);

    setenv("HOME", wa->files_dir, 1);
    setenv("TMPDIR", wa->cache_dir, 1);

    char lib_path[1100];
    snprintf(lib_path, sizeof(lib_path), "%s/lib", wa->files_dir);
    setenv("TOMENET_PATH", lib_path, 1);

    if (chdir(wa->files_dir) != 0) {
        LOGW("chdir(%s) failed", wa->files_dir);
    }

    LOGI("Starting tomenet_client_main with HOME=%s, TOMENET_PATH=%s, argc=%d",
         wa->files_dir, lib_path, wa->argc);

    int rc = tomenet_client_main(wa->argc, wa->argv);
    LOGI("tomenet_client_main returned %d", rc);

    for (int i = 0; i < wa->argc; i++) free(wa->argv[i]);
    free(wa->argv);
    free(wa);

    host_notify_exit(rc);
    return NULL;
}
#endif

/* --------------------------------------------------------------------------
 * JNI Exports (com.tomenet.compose.engine.TomeNetNative)
 * -------------------------------------------------------------------------- */

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    g_jvm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeInitBridge(JNIEnv *env, jclass clazz) {
    if (g_bridge_class) {
        (*env)->DeleteGlobalRef(env, g_bridge_class);
    }
    g_bridge_class = (jclass)(*env)->NewGlobalRef(env, clazz);
    g_mid_on_dirty = (*env)->GetStaticMethodID(env, g_bridge_class, "onNativeDirty", "()V");
    g_mid_on_exit = (*env)->GetStaticMethodID(env, g_bridge_class, "onNativeExit", "(I)V");
    g_mid_on_beep = (*env)->GetStaticMethodID(env, g_bridge_class, "onNativeBeep", "()V");
    g_mid_clip_copy = (*env)->GetStaticMethodID(env, g_bridge_class, "onClipboardCopy", "(Ljava/lang/String;)V");
    g_mid_clip_paste = (*env)->GetStaticMethodID(env, g_bridge_class, "onClipboardPaste", "()Ljava/lang/String;");
}

JNIEXPORT jboolean JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeStartClient(
    JNIEnv *env, jclass clazz,
    jstring j_files_dir, jstring j_cache_dir, jobjectArray j_extra_args
) {
    (void)clazz;
    if (g_worker_started) {
        LOGW("nativeStartClient called more than once in same process");
        return JNI_FALSE;
    }

    const char *files_dir = (*env)->GetStringUTFChars(env, j_files_dir, NULL);
    const char *cache_dir = (*env)->GetStringUTFChars(env, j_cache_dir, NULL);
    if (!files_dir || !cache_dir) {
        if (files_dir) (*env)->ReleaseStringUTFChars(env, j_files_dir, files_dir);
        if (cache_dir) (*env)->ReleaseStringUTFChars(env, j_cache_dir, cache_dir);
        return JNI_FALSE;
    }

    WorkerArgs *wa = (WorkerArgs *)calloc(1, sizeof(WorkerArgs));
    snprintf(wa->files_dir, sizeof(wa->files_dir), "%s", files_dir);
    snprintf(wa->cache_dir, sizeof(wa->cache_dir), "%s", cache_dir);

    jsize extra_count = j_extra_args ? (*env)->GetArrayLength(env, j_extra_args) : 0;
    /* argv[0] = "<filesDir>/tomenet", plus "-a" (ASCII mode), plus user args */
    wa->argc = 2 + extra_count;
    wa->argv = (char **)calloc((size_t)(wa->argc + 1), sizeof(char *));

    char argv0_buf[1100];
    snprintf(argv0_buf, sizeof(argv0_buf), "%s/tomenet", files_dir);
    wa->argv[0] = strdup(argv0_buf);
    wa->argv[1] = strdup("-a");

    for (jsize i = 0; i < extra_count; i++) {
        jstring s = (jstring)(*env)->GetObjectArrayElement(env, j_extra_args, i);
        const char *u = s ? (*env)->GetStringUTFChars(env, s, NULL) : "";
        wa->argv[2 + i] = strdup(u ? u : "");
        if (s && u) (*env)->ReleaseStringUTFChars(env, s, u);
        if (s) (*env)->DeleteLocalRef(env, s);
    }

    (*env)->ReleaseStringUTFChars(env, j_files_dir, files_dir);
    (*env)->ReleaseStringUTFChars(env, j_cache_dir, cache_dir);

    host_input_init();
    g_worker_started = true;
    g_worker_running = true;

#ifdef _WIN32
    uintptr_t hthread = _beginthreadex(NULL, 0, worker_thread_main, wa, 0, NULL);
    if (hthread == 0) {
        LOGE("Failed to spawn TomeNET worker thread");
        g_worker_started = false;
        g_worker_running = false;
        for (int i = 0; i < wa->argc; i++) free(wa->argv[i]);
        free(wa->argv);
        free(wa);
        return JNI_FALSE;
    }
    CloseHandle((HANDLE)hthread);
#else
    if (pthread_create(&g_worker_thread, NULL, worker_thread_main, wa) != 0) {
        LOGE("Failed to spawn TomeNET worker thread");
        g_worker_started = false;
        g_worker_running = false;
        for (int i = 0; i < wa->argc; i++) free(wa->argv[i]);
        free(wa->argv);
        free(wa);
        return JNI_FALSE;
    }

    pthread_detach(g_worker_thread);
#endif
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeSendKeys(
    JNIEnv *env, jclass clazz, jbyteArray j_bytes, jint shift_mask
) {
    (void)clazz;
    if (!j_bytes) return;
    jsize len = (*env)->GetArrayLength(env, j_bytes);
    if (len <= 0) return;
    jbyte *buf = (*env)->GetByteArrayElements(env, j_bytes, NULL);
    if (buf) {
        host_input_push_keys((const uint8_t *)buf, (size_t)len, (uint8_t)(shift_mask & 0xFF));
        (*env)->ReleaseByteArrayElements(env, j_bytes, buf, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeResizeTerm(
    JNIEnv *env, jclass clazz, jint term_idx, jint cols, jint rows
) {
    (void)env;
    (void)clazz;
    host_input_push_resize(term_idx, cols, rows);
}

JNIEXPORT void JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeSetTermVisible(
    JNIEnv *env, jclass clazz, jint term_idx, jboolean visible
) {
    (void)env;
    (void)clazz;
    host_input_push_visibility(term_idx, visible == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeSetBigMap(
    JNIEnv *env, jclass clazz, jboolean enabled
) {
    (void)env;
    (void)clazz;
    host_input_push_bigmap(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeRequestQuit(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    host_input_push_quit();
    host_input_shutdown();
}

JNIEXPORT void JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeClearDirtyFlag(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
#ifdef _WIN32
    InterlockedExchange(&g_dirty_notified, 0);
#else
    __sync_lock_test_and_set(&g_dirty_notified, false);
#endif
}

/*
 * Polls terminal snapshot into caller-provided buffers.
 * metaOut length >= 12:
 *   [0] cols
 *   [1] rows
 *   [2] cursorX
 *   [3] cursorY
 *   [4] cursorVisible (0/1)
 *   [5] visible (0/1)
 *   [6] generationLow
 *   [7] generationHigh
 *   [8] paletteGen
 *   [9] inkeyMsg (0/1)
 *   [10] inGame (0/1)
 *   [11] bigMap (0/1)
 *
 * Returns:
 *   0 = unchanged since lastGen/lastPalGen
 *   1 = updated and copied into out buffers
 *  -1 = out buffers too small (metaOut[0..1] filled with needed cols/rows)
 */
JNIEXPORT jint JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativePollTermSnapshot(
    JNIEnv *env, jclass clazz,
    jint term_idx, jlong last_gen, jint last_pal_gen,
    jintArray j_meta_out, jintArray j_chars_out, jbyteArray j_attrs_out,
    jintArray j_fg_pal_out, jintArray j_bg_pal_out
) {
    (void)clazz;
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX) return 0;

    HostTermData *td = &g_terms[term_idx];
    jint meta[12];
    memset(meta, 0, sizeof(meta));

    snapshot_lock();

    bool changed = (td->generation != (uint64_t)last_gen) || (g_palette_gen != (uint32_t)last_pal_gen);
    if (!changed) {
        snapshot_unlock();
        return 0;
    }

    int cols = td->pub_cols;
    int rows = td->pub_rows;
    int cells = cols * rows;

    meta[0] = cols;
    meta[1] = rows;
    meta[2] = td->pub_cx;
    meta[3] = td->pub_cy;
    meta[4] = td->pub_cv ? 1 : 0;
    meta[5] = td->pub_visible ? 1 : 0;
    meta[6] = (jint)(td->generation & 0xFFFFFFFFu);
    meta[7] = (jint)((td->generation >> 32) & 0xFFFFFFFFu);
    meta[8] = (jint)g_palette_gen;
    meta[9] = inkey_msg ? 1 : 0;
    meta[10] = in_game ? 1 : 0;
    meta[11] = (screen_hgt > SCREEN_HGT) ? 1 : 0;

    jsize chars_cap = j_chars_out ? (*env)->GetArrayLength(env, j_chars_out) : 0;
    jsize attrs_cap = j_attrs_out ? (*env)->GetArrayLength(env, j_attrs_out) : 0;

    if (cells > 0 && (chars_cap < cells || attrs_cap < cells)) {
        snapshot_unlock();
        (*env)->SetIntArrayRegion(env, j_meta_out, 0, 12, meta);
        return -1;
    }

    (*env)->SetIntArrayRegion(env, j_meta_out, 0, 12, meta);
    if (cells > 0 && td->pub_chars && td->pub_attrs) {
        (*env)->SetIntArrayRegion(env, j_chars_out, 0, cells, (const jint *)td->pub_chars);
        (*env)->SetByteArrayRegion(env, j_attrs_out, 0, cells, (const jbyte *)td->pub_attrs);
    }
    if (j_fg_pal_out && (*env)->GetArrayLength(env, j_fg_pal_out) >= HOST_PALETTE_MAX) {
        (*env)->SetIntArrayRegion(env, j_fg_pal_out, 0, HOST_PALETTE_MAX, (const jint *)g_pub_fg_palette);
    }
    if (j_bg_pal_out && (*env)->GetArrayLength(env, j_bg_pal_out) >= HOST_PALETTE_MAX) {
        (*env)->SetIntArrayRegion(env, j_bg_pal_out, 0, HOST_PALETTE_MAX, (const jint *)g_pub_bg_palette);
    }

    snapshot_unlock();
    return 1;
}

JNIEXPORT jstring JNICALL
Java_com_tomenet_compose_engine_TomeNetNative_nativeGetTermTitle(
    JNIEnv *env, jclass clazz, jint term_idx
) {
    (void)clazz;
    if (term_idx < 0 || term_idx >= ANGBAND_TERM_MAX) {
        return (*env)->NewStringUTF(env, "");
    }
    char copy[64];
    snapshot_lock();
    strncpy(copy, g_terms[term_idx].pub_title, sizeof(copy) - 1);
    copy[sizeof(copy) - 1] = '\0';
    snapshot_unlock();
    return (*env)->NewStringUTF(env, copy);
}
