//
// Modifiled by Vera-Firefly on 02.08.2024.
//
#include <jni.h>
#include <assert.h>
#include <dlfcn.h>
#include <limits.h>

#include <string.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/types.h>
#include <unistd.h>

#include <EGL/egl.h>
#include <GL/osmesa.h>
#include "ctxbridges/egl_loader.h"
#include "ctxbridges/osmesa_loader.h"

#ifdef GLES_TEST
#include <GLES2/gl2.h>
#endif

#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/rect.h>
#include <string.h>
#include <environ/environ.h>
#include <android/dlext.h>
#include "utils.h"
#include "ctxbridges/gl_bridge.h"
#include "ctxbridges/bridge_tbl.h"
#include "ctxbridges/virgl_bridge.h"
#include "driver_helper/nsbypass.h"

#include "ctxbridges/renderer_config.h"

#define GLFW_CLIENT_API 0x22001
/* Consider GLFW_NO_API as Vulkan API */
#define GLFW_NO_API 0
#define GLFW_OPENGL_API 0x30001
// region OSMESA internals

// This means that the function is an external API and that it will be used
#define EXTERNAL_API __attribute__((used))
// This means that you are forced to have this function/variable for ABI compatibility
#define ABI_COMPAT __attribute__((unused))

static atomic_uint currentFps = 0;

static void recordFrame() {
    unsigned int previous = atomic_load_explicit(&currentFps, memory_order_relaxed);

    while (!atomic_compare_exchange_weak_explicit(
        &currentFps,
        &previous,
        previous >= INT_MAX ? 0 : previous + 1,
        memory_order_relaxed,
        memory_order_relaxed
    )) {}
}

void* loadTurnipVulkan();

extern void updateMonitorSize(int width, int height);

EXTERNAL_API void pojavTerminate() {
    switch (pojav_environ->config_renderer) {
        case RENDERER_OSMESA_GALLIUM_VIRGL: virglOsmTerminate(); break;
        case RENDERER_MESA_GALLIUM_VIRGL: virglEglTerminate(); break;
        case RENDERER_MESA_GALLIUM_SOFTPIPE: softpipe_egl_terminate(); break;
        case RENDERER_VKGL: vkgl_terminate(); break;
        case RENDERER_OSMESA_GALLIUM: osm_terminate(); break;
        case RENDERER_GL4ES:
        case RENDERER_MESA_GALLIUM_FREEDRENO:
        case RENDERER_MESA_GALLIUM_ZINK: gl_terminate(); break;
    }
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_firefly_utils_JREUtils_initRendererTag(JNIEnv *env, jclass clazz, jstring tag) {
    const char *RTag = (*env)->GetStringUTFChars(env, tag, 0);
    pojav_environ->rendererTag = strdup(RTag);
    printf("Renderer Tag: %s\n", RTag);
    (*env)->ReleaseStringUTFChars(env, tag, RTag);
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_firefly_utils_JREUtils_setupBridgeWindow(JNIEnv* env, ABI_COMPAT jclass clazz, jobject surface) {
    pojav_environ->pojavWindow = ANativeWindow_fromSurface(env, surface);

    if (br_setup_window) br_setup_window();

}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_firefly_utils_JREUtils_releaseBridgeWindow(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass clazz) {
    if (pojav_environ->config_renderer == RENDERER_VKGL) {
        vkgl_release_window();
        if (pojav_environ->pojavWindow) ANativeWindow_release(pojav_environ->pojavWindow);
        pojav_environ->pojavWindow = NULL;
        return;
    }
    ANativeWindow_release(pojav_environ->pojavWindow);
}

EXTERNAL_API void* pojavGetCurrentContext() {
    switch (pojav_environ->config_renderer) {
        case RENDERER_OSMESA_GALLIUM_VIRGL: return virglOsmGetCurrentContext();
        case RENDERER_MESA_GALLIUM_VIRGL: return virglEglGetCurrentContext();
        default: return br_get_current ? br_get_current() : NULL;
    }
}

static void set_vulkan_ptr(void* ptr) {
    char envval[64];
    sprintf(envval, "%"PRIxPTR, (uintptr_t)ptr);
    setenv("VULKAN_PTR", envval, 1);
}

void load_vulkan() {
    const char* zinkPreferSystemDriver = getenv("POJAV_ZINK_PREFER_SYSTEM_DRIVER");
    int deviceApiLevel = android_get_device_api_level();
    if (zinkPreferSystemDriver == NULL && deviceApiLevel >= 28) {
#ifdef ADRENO_POSSIBLE
        void* result = loadTurnipVulkan();
        if (result != NULL)
        {
            printf("AdrenoSupp: Loaded Turnip, loader address: %p\n", result);
            set_vulkan_ptr(result);
            return;
        }
#endif
    }

    printf("OSMDroid: Loading Vulkan regularly...\n");
    void* vulkanPtr = dlopen("libvulkan.so", RTLD_LAZY | RTLD_LOCAL);
    printf("OSMDroid: Loaded Vulkan, ptr=%p\n", vulkanPtr);
    set_vulkan_ptr(vulkanPtr);
}

int pojavInitOpenGL() {
    const char *forceVsync = getenv("FORCE_VSYNC");
    pojav_environ->force_vsync = forceVsync && !strcmp(forceVsync, "true");
    const char *renderer = getenv("POJAV_RENDERER");
    if (!renderer) renderer = pojav_environ->rendererTag;
    if (!renderer) return -1;

    if (!strcmp(renderer, "osmesa_gallium_virgl")) {
        pojav_environ->config_renderer = RENDERER_OSMESA_GALLIUM_VIRGL;
        return virglOsmInit() ? 0 : -1;
    }
    if (!strcmp(renderer, "mesa_gallium_virgl")) {
        pojav_environ->config_renderer = RENDERER_MESA_GALLIUM_VIRGL;
        return virglEglInit() ? 0 : -1;
    }
    if (!strcmp(renderer, "mesa_gallium_softpipe")) {
        pojav_environ->config_renderer = RENDERER_MESA_GALLIUM_SOFTPIPE;
        set_softpipe_egl_bridge_tbl();
    } else if (!strcmp(renderer, "vkgl")) {
        pojav_environ->config_renderer = RENDERER_VKGL;
        set_vkgl_bridge_tbl();
    } else if (!strcmp(renderer, "mesa_gallium_zink")) {
        pojav_environ->config_renderer = RENDERER_MESA_GALLIUM_ZINK;
        load_vulkan();
        set_gl_bridge_tbl();
    } else if (!strcmp(renderer, "mesa_gallium_freedreno")) {
        pojav_environ->config_renderer = RENDERER_MESA_GALLIUM_FREEDRENO;
        set_gl_bridge_tbl();
    } else if (!strncmp(renderer, "osmesa_gallium_", 15)) {
        pojav_environ->config_renderer = RENDERER_OSMESA_GALLIUM;
        if (!strcmp(renderer, "osmesa_gallium_zink")) load_vulkan();
        set_osm_bridge_tbl();
    } else if (!strncmp(renderer, "opengles", 8)) {
        pojav_environ->config_renderer = RENDERER_GL4ES;
        set_gl_bridge_tbl();
    } else {
        fprintf(stderr, "Unknown renderer: %s\n", renderer);
        return -1;
    }
    printf("Renderer: %s, id=%d\n", renderer, pojav_environ->config_renderer);
    if (!br_init()) return -1;
    br_setup_window();
    return 0;
}

EXTERNAL_API int pojavInit() {
    if (pojav_environ->rendererTag && !strcmp(pojav_environ->rendererTag, "vkgl") &&
        !pojav_environ->pojavWindow) {
        printf("VKGL: a native window is required\n");
        return 0;
    }
    /* SDL3 bridge mode: the game JVM never loads the GLFW stub, so there is no
     * runtime VM env to attach and no GLFW class to notify about monitor size */
    if (!pojav_environ->sdlBridgeActive) {
        pojav_environ->glfwThreadVmEnv = get_attached_env(pojav_environ->runtimeJavaVMPtr);
        if(pojav_environ->glfwThreadVmEnv == NULL) {
            printf("Failed to attach Java-side JNIEnv to GLFW thread\n");
            return 0;
        }
    }
    ANativeWindow_acquire(pojav_environ->pojavWindow);
    pojav_environ->savedWidth = ANativeWindow_getWidth(pojav_environ->pojavWindow);
    pojav_environ->savedHeight = ANativeWindow_getHeight(pojav_environ->pojavWindow);
    ANativeWindow_setBuffersGeometry(pojav_environ->pojavWindow,pojav_environ->savedWidth,pojav_environ->savedHeight,AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM);
    if (!pojav_environ->sdlBridgeActive)
        updateMonitorSize(pojav_environ->savedWidth, pojav_environ->savedHeight);
    if (pojavInitOpenGL() < 0) return 0;
    return 1;
}

EXTERNAL_API void pojavSetWindowHint(int hint, int value) {
    if (hint != GLFW_CLIENT_API) return;
    switch (value) {
        case GLFW_NO_API:
            pojav_environ->config_renderer = RENDERER_VULKAN;
            /* Nothing to do: initialization is handled in Java-side */
            // pojavInitVulkan();
            break;
        case GLFW_OPENGL_API:
            /* Nothing to do: initialization is called in pojavCreateContext */
            // pojavInitOpenGL();
            break;
        default:
            printf("GLFW: Unimplemented API 0x%x\n", value);
            abort();
    }
}

EXTERNAL_API void pojavSwapBuffers() {
    recordFrame();
    switch (pojav_environ->config_renderer) {
        case RENDERER_OSMESA_GALLIUM_VIRGL: virglOsmSwapBuffers(); break;
        case RENDERER_MESA_GALLIUM_VIRGL: virglEglSwapBuffers(); break;
        default: if (br_swap_buffers) br_swap_buffers(); break;
    }
}

EXTERNAL_API void pojavMakeCurrent(void* window) {
    switch (pojav_environ->config_renderer) {
        case RENDERER_OSMESA_GALLIUM_VIRGL: virglOsmMakeCurrent(window); break;
        case RENDERER_MESA_GALLIUM_VIRGL: virglEglMakeCurrent(window); break;
        default: if (br_make_current) br_make_current(window); break;
    }
}

EXTERNAL_API void* pojavCreateContext(void* share) {
    switch (pojav_environ->config_renderer) {
        case RENDERER_VULKAN: return pojav_environ->pojavWindow;
        case RENDERER_OSMESA_GALLIUM_VIRGL: return virglOsmCreateContext(share);
        case RENDERER_MESA_GALLIUM_VIRGL: return virglEglCreateContext(share);
        default: return br_init_context ? br_init_context(share) : NULL;
    }
}

void* maybe_load_vulkan() {
    // We use the env var because
    // 1. it's easier to do that
    // 2. it won't break if something will try to load vulkan and osmesa simultaneously
    if (getenv("VULKAN_PTR") == NULL) load_vulkan();
    return (void*) strtoul(getenv("VULKAN_PTR"), NULL, 0x10);
}

EXTERNAL_API JNIEXPORT jlong JNICALL
Java_org_lwjgl_vulkan_VK_getVulkanDriverHandle(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass thiz) {
    printf("EGLBridge: LWJGL-side Vulkan loader requested the Vulkan handle\n");
    return (jlong) maybe_load_vulkan();
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_vulkan_VK_updateFps(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass thiz) {
    recordFrame();
}

EXTERNAL_API JNIEXPORT jint JNICALL
Java_org_lwjgl_glfw_CallbackBridge_initFps(JNIEnv *env, jclass clazz) {
    return (jint) atomic_exchange_explicit(&currentFps, 0, memory_order_relaxed);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_GL_nativeRegalMakeCurrent(JNIEnv *env, jclass clazz) {}

EXTERNAL_API JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_GL_getGraphicsBufferAddr(JNIEnv *env, jobject thiz) { return 0; }

EXTERNAL_API JNIEXPORT jintArray JNICALL
Java_org_lwjgl_opengl_GL_getNativeWidthHeight(JNIEnv *env, jobject thiz) { return NULL; }

EXTERNAL_API void pojavSwapInterval(int interval) {
    switch (pojav_environ->config_renderer) {
        case RENDERER_OSMESA_GALLIUM_VIRGL: virglOsmSwapInterval(interval); break;
        case RENDERER_MESA_GALLIUM_VIRGL: virglEglSwapInterval(interval); break;
        default: if (br_swap_interval) br_swap_interval(interval); break;
    }
}
