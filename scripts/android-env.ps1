# Film Edge Android portable toolchain environment loader.
# Usage:
#   Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass
#   . .\scripts\android-env.ps1
# Keeps JDK 17, Android SDK/NDK/CMake, and Gradle caches strictly inside
# D:\Software\Film Edge\android-toolchain (ASCII path required by Android NDK CMake).

$script:RepoRoot = Split-Path -Parent $PSScriptRoot
$script:WorkspaceRoot = Split-Path -Parent $script:RepoRoot
$script:ToolchainRoot = if ($env:FILM_EDGE_ANDROID_TOOLCHAIN) {
    $env:FILM_EDGE_ANDROID_TOOLCHAIN
} else {
    Join-Path $script:WorkspaceRoot "android-toolchain"
}

$script:JdkHome = Join-Path $script:ToolchainRoot "jdk-17"
$script:SdkRoot = Join-Path $script:ToolchainRoot "sdk"
$script:GradleHome = Join-Path $script:ToolchainRoot "gradle-home"
$script:NodeHome = Join-Path (Join-Path $script:WorkspaceRoot "Windows 工具链") "node-v22.12.0-win-x64"

$env:JAVA_HOME = $script:JdkHome
$env:ANDROID_HOME = $script:SdkRoot
$env:ANDROID_SDK_ROOT = $script:SdkRoot
$env:GRADLE_USER_HOME = $script:GradleHome

$ndkBase = Join-Path $script:SdkRoot "ndk"
if (Test-Path $ndkBase) {
    $ndkDir = Get-ChildItem -Path $ndkBase -Directory | Sort-Object Name -Descending | Select-Object -First 1
    if ($ndkDir) {
        $env:ANDROID_NDK_ROOT = $ndkDir.FullName
        $env:ANDROID_NDK_HOME = $ndkDir.FullName
    }
}

$pathEntries = @(
    (Join-Path $script:JdkHome "bin"),
    (Join-Path $script:SdkRoot "cmdline-tools\latest\bin"),
    (Join-Path $script:SdkRoot "platform-tools"),
    (Join-Path $script:SdkRoot "build-tools\35.0.0"),
    (Join-Path $script:SdkRoot "cmake\3.31.1\bin"),
    $script:NodeHome
) | Where-Object { Test-Path $_ }

if ($env:ANDROID_NDK_ROOT) {
    $glslangDir = Join-Path $env:ANDROID_NDK_ROOT "shader-tools\windows-x86_64"
    if (Test-Path $glslangDir) { $pathEntries += $glslangDir }
}

foreach ($entry in $pathEntries) {
    if ($env:PATH -notlike "*$entry*") {
        $env:PATH = "$entry;$env:PATH"
    }
}

Write-Host "[Film Edge Android Env]"
Write-Host "  TOOLCHAIN        = $script:ToolchainRoot"
Write-Host "  JAVA_HOME        = $env:JAVA_HOME"
Write-Host "  ANDROID_HOME     = $env:ANDROID_HOME"
Write-Host "  ANDROID_NDK_ROOT = $env:ANDROID_NDK_ROOT"
Write-Host "  GRADLE_USER_HOME = $env:GRADLE_USER_HOME"
