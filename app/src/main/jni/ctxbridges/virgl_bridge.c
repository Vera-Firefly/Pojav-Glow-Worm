#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <android/native_window.h>
#include <dlfcn.h>
#include <errno.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "environ/environ.h"
#include "virgl_bridge.h"

#define CLIENT_EGL_FUNCTIONS(X) \
    X(GetPlatformDisplay) X(Initialize) X(BindAPI) X(ChooseConfig) \
    X(CreateContext) X(CreatePbufferSurface) X(MakeCurrent) X(GetCurrentContext) \
    X(DestroySurface) X(DestroyContext) X(Terminate) X(ReleaseThread) X(GetError)
#define DECLARE(name) static __typeof__(&egl##name) client##name;
CLIENT_EGL_FUNCTIONS(DECLARE)
#undef DECLARE

static void *server_library, *client_library;
static int (*server_start)(ANativeWindow *, const char *);
static int (*server_present)(uint32_t);
static int (*server_interval)(int);
static void (*server_stop)(void);
static GLuint (*osmesa_frontbuffer)(void);
static unsigned (*egl_frontbuffer)(EGLDisplay, EGLSurface);
static void (*client_finish)(void);
static EGLDisplay display = EGL_NO_DISPLAY;
static EGLConfig config;
static bool initialized, use_osmesa;
static pthread_mutex_t contexts_mutex = PTHREAD_MUTEX_INITIALIZER;

struct client_context {
    void *context, *buffer;
    EGLSurface surface;
    int width, height;
    struct client_context *next;
};
static struct client_context *contexts;

bool loadSymbolsVirGL(void) {
    const char *backend = getenv("VIRGL_CLIENT_API");
    use_osmesa = backend && !strcmp(backend, "osmesa");
    if (use_osmesa) {
        dlsym_OSMesa();
        osmesa_frontbuffer = OSMesaGetProcAddress_p ?
            (void *)OSMesaGetProcAddress_p("OSMesaGetVirglFrontbuffer") : NULL;
        client_finish = glFinish_p;
        if (!OSMesaCreateContext_p || !OSMesaMakeCurrent_p ||
            !OSMesaDestroyContext_p || !OSMesaGetCurrentContext_p || !osmesa_frontbuffer)
            return false;
    } else {
        const char *path = getenv("VIRGL_CLIENT_EGL");
        if (!path || !(client_library = dlopen(path, RTLD_NOW | RTLD_LOCAL))) {
            fprintf(stderr, "VirGL: EGL load failed: %s\n", path ? dlerror() : "path missing");
            return false;
        }
#define LOAD(name) \
        client##name = dlsym(client_library, "egl" #name); \
        if (!client##name) return false;
        CLIENT_EGL_FUNCTIONS(LOAD)
#undef LOAD
        void *(*resolve)(const char *) = dlsym(client_library, "eglGetProcAddress");
        egl_frontbuffer = dlsym(client_library, "MesaEGLGetVtestFrontbuffer");
        client_finish = resolve ? resolve("glFinish") : NULL;
        if (!egl_frontbuffer) return false;
    }
    if (!client_finish) return false;
    const char *native_dir = getenv("POJAV_NATIVEDIR");
    char *path = NULL;
    if (!native_dir || asprintf(&path, "%s/libvirgl_test_server.so", native_dir) < 0)
        return false;
    server_library = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    free(path);
    if (!server_library) {
        fprintf(stderr, "VirGL: server load failed: %s\n", dlerror());
        return false;
    }
    unsigned (*abi_version)(void) = dlsym(server_library, "vtest_android_abi_version");
    server_start = dlsym(server_library, "vtest_android_start");
    server_present = dlsym(server_library, "vtest_android_present");
    server_interval = dlsym(server_library, "vtest_android_swap_interval");
    server_stop = dlsym(server_library, "vtest_android_stop");
    if (!abi_version || abi_version() != 1 || !server_start || !server_present ||
        !server_interval || !server_stop) {
        fprintf(stderr, "VirGL: incompatible vtest Android ABI\n");
        dlclose(server_library);
        server_library = NULL;
        return false;
    }
    return true;
}

int virglInit(void) {
    if (initialized) return 1;
    const char *socket_path = getenv("VTEST_SOCKET_NAME");
    if (!server_start || !socket_path) return 0;
    int ret = server_start(pojav_environ->pojavWindow, socket_path);
    if (ret) {
        fprintf(stderr, "VirGL: vtest startup failed: %d\n", ret);
        server_stop();
        return 0;
    }
    if (!use_osmesa) {
        display = clientGetPlatformDisplay(EGL_PLATFORM_SURFACELESS_MESA, NULL, NULL);
        const EGLint attrs[] = {
            EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE
        };
        EGLint count = 0;
        if (display == EGL_NO_DISPLAY || !clientInitialize(display, NULL, NULL) ||
            !clientBindAPI(EGL_OPENGL_API) ||
            !clientChooseConfig(display, attrs, &config, 1, &count) || !count) {
            fprintf(stderr, "VirGL: EGL initialization failed: %04x\n", clientGetError());
            if (display != EGL_NO_DISPLAY) clientTerminate(display);
            display = EGL_NO_DISPLAY;
            server_stop();
            return 0;
        }
    }
    initialized = true;
    printf("VirGL: %s client / virglrenderer 1.3.0 / vtest Android ABI 1 ready\n",
           use_osmesa ? "OSMesa 24.3.4" : "Mesa 26.3.2 EGL");
    return 1;
}

void *virglCreateContext(void *share) {
    if (!initialized) return NULL;
    struct client_context *ctx = calloc(1, sizeof(*ctx));
    if (!ctx) return NULL;
    if (use_osmesa) {
        ctx->context = OSMesaCreateContext_p(OSMESA_RGBA, share);
    } else if (clientBindAPI(EGL_OPENGL_API)) {
        const EGLint attrs[] = {EGL_CONTEXT_MAJOR_VERSION_KHR, 3,
            EGL_CONTEXT_MINOR_VERSION_KHR, 2,
            EGL_CONTEXT_OPENGL_PROFILE_MASK_KHR, EGL_CONTEXT_OPENGL_COMPATIBILITY_PROFILE_BIT_KHR, EGL_NONE};
        ctx->context = clientCreateContext(display, config, share, attrs);
    }
    if (!ctx->context) {
        free(ctx);
        return NULL;
    }
    pthread_mutex_lock(&contexts_mutex);
    ctx->next = contexts;
    contexts = ctx;
    pthread_mutex_unlock(&contexts_mutex);
    return ctx->context;
}

void *virglGetCurrentContext(void) {
    if (use_osmesa) return OSMesaGetCurrentContext_p ? OSMesaGetCurrentContext_p() : NULL;
    return clientGetCurrentContext ? clientGetCurrentContext() : NULL;
}

void virglMakeCurrent(void *context) {
    if (!initialized) return;
    if (!context) {
        if (use_osmesa) OSMesaMakeCurrent_p(NULL, NULL, GL_UNSIGNED_BYTE, 0, 0);
        else clientMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        return;
    }
    int width = pojav_environ->savedWidth;
    int height = pojav_environ->savedHeight;
    if (width <= 0 || height <= 0 || (size_t)width > SIZE_MAX / 4 / (size_t)height)
        return;
    pthread_mutex_lock(&contexts_mutex);
    struct client_context *ctx = contexts;
    while (ctx && ctx->context != context) ctx = ctx->next;
    if (ctx && use_osmesa) {
        if (ctx->width != width || ctx->height != height) {
            void *buffer = realloc(ctx->buffer, (size_t)width * height * 4);
            if (!buffer) goto done;
            ctx->buffer = buffer;
            ctx->width = width;
            ctx->height = height;
        }
        if (!OSMesaMakeCurrent_p(ctx->context, ctx->buffer, GL_UNSIGNED_BYTE, width, height))
            fprintf(stderr, "VirGL: OSMesaMakeCurrent failed\n");
    } else if (ctx && clientBindAPI(EGL_OPENGL_API)) {
        if (ctx->width != width || ctx->height != height) {
            const EGLint attrs[] = {EGL_WIDTH, width, EGL_HEIGHT, height, EGL_NONE};
            EGLSurface surface = clientCreatePbufferSurface(display, config, attrs);
            if (!surface) goto done;
            if (!clientMakeCurrent(display, surface, surface, context)) {
                clientDestroySurface(display, surface);
                goto done;
            }
            if (ctx->surface) clientDestroySurface(display, ctx->surface);
            ctx->surface = surface;
            ctx->width = width;
            ctx->height = height;
        } else if (!clientMakeCurrent(display, ctx->surface, ctx->surface, context)) {
            fprintf(stderr, "VirGL: eglMakeCurrent failed: %04x\n", clientGetError());
        }
    }
 done:
    pthread_mutex_unlock(&contexts_mutex);
}

void virglSwapBuffers(void) {
    if (!initialized) return;
    void *context = virglGetCurrentContext();
    if (!context) return;
    virglMakeCurrent(context);
    client_finish();
    uint32_t handle = 0;
    if (use_osmesa) handle = osmesa_frontbuffer();
    else {
        pthread_mutex_lock(&contexts_mutex);
        struct client_context *ctx = contexts;
        while (ctx && ctx->context != context) ctx = ctx->next;
        if (ctx) handle = egl_frontbuffer(display, ctx->surface);
        pthread_mutex_unlock(&contexts_mutex);
    }
    int ret = server_present(handle);
    if (ret && ret != -EAGAIN)
        fprintf(stderr, "VirGL: present failed: %d\n", ret);
}

void virglSwapInterval(int interval) {
    if (initialized && server_interval(interval))
        fprintf(stderr, "VirGL: swap interval failed\n");
}

void virglTerminate(void) {
    if (!initialized) return;
    virglMakeCurrent(NULL);
    pthread_mutex_lock(&contexts_mutex);
    while (contexts) {
        struct client_context *ctx = contexts;
        contexts = ctx->next;
        if (use_osmesa) OSMesaDestroyContext_p(ctx->context);
        else {
            clientDestroyContext(display, ctx->context);
            if (ctx->surface) clientDestroySurface(display, ctx->surface);
        }
        free(ctx->buffer);
        free(ctx);
    }
    if (!use_osmesa) {
        clientTerminate(display);
        clientReleaseThread();
        display = EGL_NO_DISPLAY;
    }
    pthread_mutex_unlock(&contexts_mutex);
    server_stop();
    initialized = false;
}
