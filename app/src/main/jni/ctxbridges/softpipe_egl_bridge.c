#include <android/native_window.h>
#include <dlfcn.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "environ/environ.h"
#include "egl_loader.h"
#include "softpipe_egl_bridge.h"

struct softpipe_context {
    basic_render_window_t base;
    EGLContext context;
    EGLSurface surface;
    int width, height;
    unsigned char *pixels;
    struct softpipe_context *next;
};
static EGLDisplay display;
static EGLConfig config;
static struct softpipe_context *contexts;
static __thread struct softpipe_context *current;
static void (*read_pixels)(GLint, GLint, GLsizei, GLsizei, GLenum, GLenum, void *);
static void (*pixel_store)(GLenum, GLint);
static void (*get_integer)(GLenum, GLint *);
static void (*bind_buffer)(GLenum, GLuint);
static void (*bind_framebuffer)(GLenum, GLuint);
static void (*read_buffer)(GLenum);

bool softpipe_egl_init(void) {
    dlsym_EGL();
    EGLDisplay (*platform_display)(EGLenum, void *, const EGLAttrib *) =
        (void *)eglGetProcAddress_p("eglGetPlatformDisplay");
    if (!platform_display) return false;
    display = platform_display(EGL_PLATFORM_SURFACELESS_MESA, NULL, NULL);
    EGLint count = 0;
    const EGLint attrs[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE};
    read_pixels = (void *)eglGetProcAddress_p("glReadPixels");
    pixel_store = (void *)eglGetProcAddress_p("glPixelStorei");
    get_integer = (void *)eglGetProcAddress_p("glGetIntegerv");
    bind_buffer = (void *)eglGetProcAddress_p("glBindBuffer");
    bind_framebuffer = (void *)eglGetProcAddress_p("glBindFramebuffer");
    read_buffer = (void *)eglGetProcAddress_p("glReadBuffer");
    return display && eglInitialize_p(display, NULL, NULL) &&
        eglChooseConfig_p(display, attrs, &config, 1, &count) && count &&
        read_pixels && pixel_store && get_integer && bind_buffer && bind_framebuffer && read_buffer;
}
basic_render_window_t *softpipe_egl_create(basic_render_window_t *share) {
    struct softpipe_context *ctx = calloc(1, sizeof(*ctx));
    if (!ctx) return NULL;
    const EGLint attrs[] = {EGL_CONTEXT_MAJOR_VERSION_KHR, 2, EGL_NONE};
    if (eglBindAPI_p(EGL_OPENGL_API))
        ctx->context = eglCreateContext_p(display, config,
            share ? ((struct softpipe_context *)share)->context : EGL_NO_CONTEXT, attrs);
    if (!ctx->context) { free(ctx); return NULL; }
    ctx->next = contexts;
    contexts = ctx;
    return &ctx->base;
}
void softpipe_egl_current(basic_render_window_t *bundle) {
    if (!bundle) {
        if (eglMakeCurrent_p(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)) current = NULL;
        return;
    }
    struct softpipe_context *ctx = (void *)bundle;
    int width = pojav_environ->savedWidth, height = pojav_environ->savedHeight;
    if (width <= 0 || height <= 0 || (size_t)width > SIZE_MAX / 4 / (size_t)height) return;
    if (!eglBindAPI_p(EGL_OPENGL_API)) return;
    if (ctx->width != width || ctx->height != height) {
        unsigned char *pixels = realloc(ctx->pixels, (size_t)width * height * 4);
        if (!pixels) return;
        ctx->pixels = pixels;
        const EGLint attrs[] = {EGL_WIDTH, width, EGL_HEIGHT, height, EGL_NONE};
        EGLSurface surface = eglCreatePbufferSurface_p(display, config, attrs);
        if (!surface) return;
        if (!eglMakeCurrent_p(display, surface, surface, ctx->context)) {
            eglDestroySurface_p(display, surface);
            return;
        }
        if (ctx->surface) eglDestroySurface_p(display, ctx->surface);
        ctx->surface = surface;
        ctx->width = width;
        ctx->height = height;
    } else if (!eglMakeCurrent_p(display, ctx->surface, ctx->surface, ctx->context)) return;
    current = ctx;
    if (!pojav_environ->mainWindowBundle) {
        pojav_environ->mainWindowBundle = bundle;
        softpipe_egl_setup();
    }
}
basic_render_window_t *softpipe_egl_get_current(void) { return current ? &current->base : NULL; }
void softpipe_egl_setup(void) {
    basic_render_window_t *base = pojav_environ->mainWindowBundle;
    if (!base) return;
    ANativeWindow *window = pojav_environ->pojavWindow;
    if (window) ANativeWindow_acquire(window);
    if (base->nativeSurface) ANativeWindow_release(base->nativeSurface);
    base->nativeSurface = window;
}
void softpipe_egl_swap(void) {
    struct softpipe_context *ctx = current;
    if (!ctx || !ctx->base.nativeSurface) return;
    softpipe_egl_current(&ctx->base);
    if (ctx->width != pojav_environ->savedWidth || ctx->height != pojav_environ->savedHeight) return;
    const GLenum params[] = {0x0D05, 0x0D02, 0x0D03, 0x0D04, 0x88ED};
    GLint saved[5];
    for (int i = 0; i < 5; i++) get_integer(params[i], &saved[i]);
    GLint framebuffer, buffer_mode;
    get_integer(0x8CAA, &framebuffer);
    bind_framebuffer(0x8CA8, 0);
    get_integer(0x0C02, &buffer_mode);
    read_buffer(GL_FRONT);
    bind_buffer(0x88EB, 0);
    for (int i = 0; i < 4; i++) pixel_store(params[i], i == 0 ? 1 : 0);
    read_pixels(0, 0, ctx->width, ctx->height, GL_RGBA, GL_UNSIGNED_BYTE, ctx->pixels);
    for (int i = 0; i < 4; i++) pixel_store(params[i], saved[i]);
    bind_buffer(0x88EB, saved[4]);
    read_buffer(buffer_mode);
    bind_framebuffer(0x8CA8, framebuffer);
    ANativeWindow *window = ctx->base.nativeSurface;
    if (ANativeWindow_setBuffersGeometry(window, ctx->width, ctx->height, WINDOW_FORMAT_RGBA_8888)) return;
    ANativeWindow_Buffer buffer;
    if (ANativeWindow_lock(window, &buffer, NULL)) return;
    int width = buffer.width < ctx->width ? buffer.width : ctx->width;
    int height = buffer.height < ctx->height ? buffer.height : ctx->height;
    for (int y = 0; y < height; y++)
        memcpy((unsigned char *)buffer.bits + (size_t)y * buffer.stride * 4,
            ctx->pixels + (size_t)(ctx->height - 1 - y) * ctx->width * 4, (size_t)width * 4);
    ANativeWindow_unlockAndPost(window);
}
void softpipe_egl_interval(int interval) { (void)interval; }
void softpipe_egl_terminate(void) {
    softpipe_egl_current(NULL);
    while (contexts) {
        struct softpipe_context *ctx = contexts;
        contexts = ctx->next;
        if (ctx->base.nativeSurface) ANativeWindow_release(ctx->base.nativeSurface);
        if (ctx->surface) eglDestroySurface_p(display, ctx->surface);
        eglDestroyContext_p(display, ctx->context);
        free(ctx->pixels);
        free(ctx);
    }
    pojav_environ->mainWindowBundle = NULL;
    eglTerminate_p(display);
    eglReleaseThread_p();
}
