//
// Created by Swung
//

#include <stdlib.h>
#include <string.h>
#include <dlfcn.h>
#include <stdio.h>

extern "C" {
typedef void (*__eglMustCastToProperFunctionPointerType)(void);

typedef __eglMustCastToProperFunctionPointerType (*eglGetProcAddress_ptr_t)(const char *);
}

struct context_t {
    context_t() {
        char* eglName = getenv("POJAVEXEC_EGL");
        if (!eglName)
            eglName = getenv("LIBEGL_NAME");
        if (eglName == nullptr) {
            printf("GLXShim: context init failed: EGL lib envvar not found!\n");
            return;
        }
        dl_handle = dlopen(eglName, RTLD_LOCAL|RTLD_LAZY);
        if (!dl_handle) {
            printf("GLXShim: cannot load EGL: %s\n", dlerror());
            return;
        }
        eglGetProcAddress =
                (eglGetProcAddress_ptr_t)dlsym(dl_handle, "eglGetProcAddress");
        if (eglGetProcAddress == nullptr) {
            printf("GLXShim: context init failed: %s\n", dlerror());
        }
    }

    ~context_t() {
        if (dl_handle) dlclose(dl_handle);
    }
    void* dl_handle = nullptr;
    eglGetProcAddress_ptr_t eglGetProcAddress = nullptr;
};

extern "C" {

void *glXGetProcAddress(const char *name) {
    static context_t ctx;
    void* pfunc = ctx.eglGetProcAddress ? (void*)ctx.eglGetProcAddress(name) : nullptr;
    return pfunc;
}

void *glXGetProcAddressARB(const char *name) {
    return glXGetProcAddress(name);
}

}
