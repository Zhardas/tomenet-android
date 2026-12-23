#ifndef TOMENET_HOST_INPUT_H
#define TOMENET_HOST_INPUT_H

#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>

#define HOST_EVENT_QUEUE_CAP 512
#define HOST_MAX_SEQ_LEN 64

typedef enum {
    HEV_NONE = 0,
    HEV_KEY_SEQUENCE,
    HEV_RESIZE_TERM,
    HEV_SET_TERM_VISIBLE,
    HEV_SET_BIGMAP,
    HEV_QUIT
} HostEventType;

typedef struct {
    HostEventType type;
    int term_idx;
    int arg1;       /* cols, visible, or bigmap flag */
    int arg2;       /* rows */
    uint8_t shift_mask; /* bit 0=Shift, bit 1=Ctrl, bit 2=Alt */
    uint8_t seq_len;
    uint8_t seq[HOST_MAX_SEQ_LEN];
} HostEvent;

/* Initializes ring buffer and non-blocking wakeup pipe. Returns read fd or -1. */
int host_input_init(void);
int host_input_get_read_fd(void);
void host_input_shutdown(void);

/* Push events from UI/JNI threads (thread-safe). */
bool host_input_push_keys(const uint8_t *bytes, size_t len, uint8_t shift_mask);
bool host_input_push_resize(int term_idx, int cols, int rows);
bool host_input_push_visibility(int term_idx, bool visible);
bool host_input_push_bigmap(bool enabled);
bool host_input_push_quit(void);

/* Pop next pending event on the TomeNET engine thread.
 * If wait is true and queue is empty, blocks on the wakeup pipe (up to 50ms slices)
 * until an event arrives or shutdown is triggered. */
bool host_input_pop(HostEvent *out_event, bool wait);

/* Drains any wakeup bytes from the pipe read end. */
void host_input_drain_pipe(void);

#endif /* TOMENET_HOST_INPUT_H */
