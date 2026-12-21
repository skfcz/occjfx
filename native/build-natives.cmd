@echo off
rem Windows: builds occjfx.dll and stages it with the OCCT DLLs it needs in native\dist\windows-x86_64,
rem the content of the classifier jar occt-java:natives-windows-x86_64.
rem
rem Run from an "x64 Native Tools Command Prompt for VS" (cl, ninja, cmake on PATH), with
rem   VCPKG_ROOT      vcpkg checkout
rem   OCCT_BUILD_DIR  OCCT build/install tree containing OpenCASCADEConfig.cmake (preset windows-occbuild)
rem Usage: build-natives.cmd [windows-occbuild | windows-vcpkg-occt]
rem The generated sources in native\generated come from ../generate.sh (no need to run it on Windows).
setlocal
cd /d "%~dp0"
set PRESET=%1
if "%PRESET%"=="" set PRESET=windows-occbuild
if "%VCPKG_ROOT%"=="" set VCPKG_ROOT=%~dp0..\..\vcpkg
cmake --preset %PRESET% || exit /b 1
cmake --build --preset %PRESET% || exit /b 1
cmake --build --preset %PRESET% --target occjfx_natives || exit /b 1
echo Natives staged in %~dp0dist\windows-x86_64. Package with: mvn -pl occt-java package
