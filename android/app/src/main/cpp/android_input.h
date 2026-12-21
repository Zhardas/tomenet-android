#ifndef TOMENET_ANDROID_INPUT_H
#define TOMENET_ANDROID_INPUT_H

#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>

#define ANDROID_EVENT_QUEUE_CAP 512
#define ANDROID_MAX_SEQ_LEN 64

typedef enum {
    AEV_NONE = 0,
    AEV_KEY_SEQUENCE,
    AEV_RESIZE_TERM,
    AEV_SET_TERM_VISIBLE,
    AEV_SET_BIGMAP,
    AEV_QUIT
} AndroidEventType;

typedef struct {
    AndroidEventType type;
    int term_idx;
    int arg1;       /* cols, visible, or bigmap flag */
    int arg2;       /* rows */
    uint8_t shift_mask; /* bit 0=Shift, bit 1=Ctrl, bit 2=Alt */
    uint8_t seq_len;
    uint8_t seq[ANDROID_MAX_SEQ_LEN];
} AndroidEvent;

/* Initializes ring buffer and non-blocking wakeup pipe. Returns read fd or -1. */
int android_input_init(void);
int android_input_get_read_fd(void);
void android_input_shutdown(void);

/* Push events from UI/JNI threads (thread-safe). */
bool android_input_push_keys(const uint8_t *bytes, size_t len, uint8_t shift_mask);
bool android_input_push_resize(int term_idx, int cols, int rows);
bool android_input_push_visibility(int term_idx, bool visible);
bool android_input_push_bigmap(bool enabled);
bool android_input_push_quit(void);

/* Pop next pending event on the TomeNET engine thread.
 * If wait is true and queue is empty, blocks on the wakeup pipe (up to 50ms slices)
 * until an event arrives or shutdown is triggered. */
bool android_input_pop(AndroidEvent *out_event, bool wait);

/* Drains any wakeup bytes from the pipe read end. */
void android_input_drain_pipe(void);

#endif /* TOMENET_ANDROID_INPUT_H */
