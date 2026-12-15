#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include "environ/environ.h"
#include "osmesa_loader.h"
#include "virgl_bridge.h"

static GLuint (*osmesa_frontbuffer)(void);
static pthread_mutex_t contexts_mutex = PTHREAD_MUTEX_INITIALIZER;
struct client_context {
    OSMesaContext context;
    void *buffer;
    int width, height;
    struct client_context *next;
};
static struct client_context *contexts;
static bool load(void) {
    dlsym_OSMesa();
    osmesa_frontbuffer = OSMesaGetProcAddress_p ?
        (void *)OSMesaGetProcAddress_p("OSMesaGetVirglFrontbuffer") : NULL;
    return OSMesaCreateContext_p && OSMesaMakeCurrent_p && OSMesaDestroyContext_p &&
           OSMesaGetCurrentContext_p && glFinish_p && osmesa_frontbuffer;
}
static bool init(void) { return true; }
static void *create(void *share) {
    struct client_context *ctx = calloc(1, sizeof(*ctx));
    if (!ctx) return NULL;
    ctx->context = OSMesaCreateContext_p(OSMESA_RGBA, share);
    if (!ctx->context) { free(ctx); return NULL; }
    pthread_mutex_lock(&contexts_mutex);
    ctx->next = contexts;
    contexts = ctx;
    pthread_mutex_unlock(&contexts_mutex);
    return ctx->context;
}
static void *current(void) { return OSMesaGetCurrentContext_p(); }
static void make_current(void *context) {
    if (!context) { OSMesaMakeCurrent_p(NULL, NULL, GL_UNSIGNED_BYTE, 0, 0); return; }
    int width = pojav_environ->savedWidth, height = pojav_environ->savedHeight;
    if (width <= 0 || height <= 0 || (size_t)width > SIZE_MAX / 4 / (size_t)height) return;
    pthread_mutex_lock(&contexts_mutex);
    struct client_context *ctx = contexts;
    while (ctx && ctx->context != context) ctx = ctx->next;
    if (ctx) {
        if (ctx->width != width || ctx->height != height) {
            void *buffer = realloc(ctx->buffer, (size_t)width * height * 4);
            if (!buffer) goto done;
            ctx->buffer = buffer;
            ctx->width = width;
            ctx->height = height;
        }
        if (!OSMesaMakeCurrent_p(ctx->context, ctx->buffer, GL_UNSIGNED_BYTE, width, height))
            fprintf(stderr, "VirGL: OSMesaMakeCurrent failed\n");
    }
 done:
    pthread_mutex_unlock(&contexts_mutex);
}
static uint32_t frontbuffer(void) {
    make_current(current());
    glFinish_p();
    return osmesa_frontbuffer();
}
static void terminate(void) {
    make_current(NULL);
    pthread_mutex_lock(&contexts_mutex);
    while (contexts) {
        struct client_context *ctx = contexts;
        contexts = ctx->next;
        OSMesaDestroyContext_p(ctx->context);
        free(ctx->buffer);
        free(ctx);
    }
    pthread_mutex_unlock(&contexts_mutex);
}
static bool initialized;
int virglOsmInit(void) {
    if (initialized) return 1;
    if (!virglServerLoad() || !load()) return 0;
    int ret = virglServerStart();
    if (ret || !init()) {
        fprintf(stderr, "VirGL: initialization failed: %d\n", ret);
        virglServerStop();
        return 0;
    }
    initialized = true;
    printf("VirGL: OSMesa 24.3.4 / virglrenderer 1.3.0 / vtest Android ABI 1 ready\n");
    return 1;
}
void *virglOsmCreateContext(void *share) { return initialized ? create(share) : NULL; }
void *virglOsmGetCurrentContext(void) { return initialized ? current() : NULL; }
void virglOsmMakeCurrent(void *context) { if (initialized) make_current(context); }
void virglOsmSwapBuffers(void) {
    if (initialized && current()) virglServerPresent(frontbuffer());
}
void virglOsmSwapInterval(int interval) { if (initialized) virglServerInterval(interval); }
void virglOsmTerminate(void) {
    if (!initialized) return;
    terminate();
    virglServerStop();
    initialized = false;
}
