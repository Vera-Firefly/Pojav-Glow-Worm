# VKGL renderer

The `vkgl` renderer appears as **VKGL (experimental, ARM64)** when the APK
contains both VKGL libraries. It uses the system Vulkan driver. Mesa/Turnip
and bridge configuration preferences do not configure this renderer.

The native bridge creates a desktop OpenGL 3.2 core context with an RGBA8 window
and depth24/stencil8. Window changes are queued to the rendering thread with
retained native window references. `libglxshim.so` resolves LWJGL procedures
through VKGL's EGL shim; the SDL shim calls `vkglGetProcAddress` directly.

## Build and update

From the launcher root in PowerShell, with an Android-enabled VKGL checkout and
`ANDROID_NDK_HOME` pointing to NDK r29:

```powershell
./scripts/update-vkgl.ps1 -VkglRoot ../VKGL -NdkRoot "$env:ANDROID_NDK_HOME"
```

The script builds into VKGL's `obj/pojav` and `libs/pojav`, checks C++ runtime
isolation, then copies `libVKGL32.so` and `libVKGL32_EGL.so` into
`app/src/main/jniLibs/arm64-v8a`. It statically links the C++ runtime and hides
internal symbols to coexist with the launcher's existing native libraries.
Update both binaries together. Dependency notices are in `docs/licenses/vkgl`.

The bundled libraries are built from VKGL revision
`c8b6c56614226823117f3e9a53486f24886e2271`.

With JDK 17 and the Android SDK/NDK configured, build the ARM64 launcher:

```powershell
./gradlew.bat '-Darch=arm64' '-Pandroid.injected.build.abi=arm64-v8a' :app:assembleDebug
```

Normal launcher builds use the bundled binaries and do not need a VKGL checkout.

## Native integration

`ctxbridges/vkgl_bridge.c` implements context and window lifetime;
`ctxbridges/bridge_tbl.h` registers its callbacks. `pojav/egl_bridge.c` routes
renderer initialization, binding, swapping, window release and termination.

The native bridge reads `POJAV_VKGL_LIB` as the installed GL library path.
`POJAVEXEC_EGL` selects `libVKGL32_EGL.so` for GLX procedure lookup, and
`POJAV_RENDERER=vkgl` selects VKGL procedure resolution in the SDL shim.
The VKGL repository's `ANDROID_BRIDGE.md` documents the native loader ABI,
EGL attributes and window ownership requirements.

## Limitations

One window context is supported. Shared contexts, OpenGL ES, pbuffers and
surfaceless rendering are unsupported. Presentation uses FIFO. Texture readback,
mipmap generation and many GL operations remain incomplete.

Rendering artifacts and very low frame rates remain. Standalone uniform/scissor
and ordered-upload visual checks fail with black output; sample API completion
markers do not validate rendered pixels. GPU synchronization and GL conformance
have not been validated.

Low-frequency `[VKGL perf]`, `[VKGL frames]`, `[VKGL slow]` and `[VKGL wait]`
stderr records describe CPU activity and waits. Frontend swap counts are not GPU
frame timings.
