#ifndef PGW_SOFTPIPE_EGL_BRIDGE_H
#define PGW_SOFTPIPE_EGL_BRIDGE_H
#include <stdbool.h>
#include "common.h"
bool softpipe_egl_init(void);
basic_render_window_t *softpipe_egl_create(basic_render_window_t *share);
void softpipe_egl_current(basic_render_window_t *bundle);
basic_render_window_t *softpipe_egl_get_current(void);
void softpipe_egl_swap(void);
void softpipe_egl_setup(void);
void softpipe_egl_interval(int interval);
void softpipe_egl_terminate(void);
#endif
