param(
    [string]$VkglRoot = (Join-Path $PSScriptRoot '..\..\VKGL'),
    [Parameter(Mandatory = $true)][string]$NdkRoot
)
$ErrorActionPreference = 'Stop'
$VkglRoot = (Resolve-Path -LiteralPath $VkglRoot).Path
$projectRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$readelf = Join-Path $NdkRoot 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
$exports = (Join-Path $PSScriptRoot 'vkgl-exports.map').Replace('\', '/')
Push-Location $VkglRoot
try {
    # ndk-build does not track changes to command-line linker flags.
    foreach ($name in @('libVKGL32.so', 'libVKGL32_EGL.so')) {
        $linked = Join-Path $VkglRoot "obj\pojav\local\arm64-v8a\$name"
        if (Test-Path -LiteralPath $linked) { Remove-Item -LiteralPath $linked }
    }
    # Isolate this build from VKGL's normal shared-STL outputs. Hidden archive
    # symbols prevent the embedded C++ runtime from interposing on other DSOs.
    & (Join-Path $NdkRoot 'ndk-build.cmd') NDK_PROJECT_PATH=. APP_BUILD_SCRIPT=./Android.mk `
        NDK_APPLICATION_MK=./Application.mk APP_STL=c++_static "APP_LDFLAGS=-Wl,--exclude-libs,ALL -Wl,--version-script=$exports" `
        NDK_OUT=./obj/pojav NDK_LIBS_OUT=./libs/pojav -j8
    if ($LASTEXITCODE -ne 0) { throw 'VKGL build failed' }
    foreach ($name in @('libVKGL32.so', 'libVKGL32_EGL.so')) {
        $source = Join-Path $VkglRoot "libs\pojav\arm64-v8a\$name"
        $dynamic = & $readelf -d $source
        if ($LASTEXITCODE -ne 0 -or ($dynamic -match 'NEEDED.*libc\+\+_shared')) {
            throw "Cannot bundle $name with a shared C++ dependency"
        }
        $symbols = & $readelf --dyn-syms --wide $source
        if ($LASTEXITCODE -ne 0 -or ($symbols -match '__ndk1')) {
            throw "Cannot bundle $name with exposed C++ runtime symbols"
        }
        Copy-Item -LiteralPath $source -Destination (Join-Path $projectRoot "app\src\main\jniLibs\arm64-v8a\$name")
    }
} finally {
    Pop-Location
}
