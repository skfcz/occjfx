# occjfx native layer: the generated C binding of OpenCascade plus the offscreen viewer.
#
#   cmake --preset occbuild      # prebuilt OCCT from $OCCT_BUILD_DIR, dependencies from vcpkg
#   cmake --build --preset occbuild
#
# The generated sources (native/generated) are produced by ../generate.sh.
cmake_minimum_required(VERSION 3.25)
project(occjfx_native VERSION 0.1.0 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(OCCJFX_GENERATED_DIR "${CMAKE_CURRENT_SOURCE_DIR}/generated" CACHE PATH "Directory of the generated C binding")
if(NOT EXISTS "${OCCJFX_GENERATED_DIR}/occjfx_sources.cmake")
  message(FATAL_ERROR "Generated binding not found in ${OCCJFX_GENERATED_DIR}: run ../generate.sh first")
endif()
include("${OCCJFX_GENERATED_DIR}/occjfx_sources.cmake")

# OpenCascade: either from vcpkg (feature "occt") or a prebuilt tree given by OpenCASCADE_DIR
find_package(OpenCASCADE CONFIG REQUIRED)
message(STATUS "OpenCASCADE ${OpenCASCADE_VERSION}: ${OpenCASCADE_INCLUDE_DIR}")
set(OCCJFX_OCCT_LIBS
  ${OpenCASCADE_FoundationClasses_LIBRARIES}
  ${OpenCASCADE_ModelingData_LIBRARIES}
  ${OpenCASCADE_ModelingAlgorithms_LIBRARIES}
  ${OpenCASCADE_Visualization_LIBRARIES}
  ${OpenCASCADE_DataExchange_LIBRARIES})
find_package(OpenGL REQUIRED)

add_library(occjfx SHARED
  ${OCCJFX_GENERATED_SOURCES}
  ${OCCJFX_GENERATED_HEADERS}
  src/occjfx_viewer.cpp
  src/occjfx_viewer.h
  src/occjfx_geom.cpp
  src/occjfx_geom.h
  src/occjfx_analysis.cpp
  src/occjfx_analysis.h
  src/occjfx_attributed.cpp
  src/occjfx_attributed.hxx)
target_include_directories(occjfx PUBLIC
  "$<BUILD_INTERFACE:${OCCJFX_GENERATED_DIR}>"
  "$<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/src>"
  "$<INSTALL_INTERFACE:include/occjfx>")
target_include_directories(occjfx PRIVATE ${OpenCASCADE_INCLUDE_DIR})
target_compile_definitions(occjfx PRIVATE OCCJFX_BUILDING)
target_link_libraries(occjfx PRIVATE ${OCCJFX_OCCT_LIBS} OpenGL::GL)
set_target_properties(occjfx PROPERTIES
  CXX_VISIBILITY_PRESET hidden
  VISIBILITY_INLINES_HIDDEN ON
  BUILD_RPATH "${OpenCASCADE_LIBRARY_DIR}"
  INSTALL_RPATH "$ORIGIN;${OpenCASCADE_LIBRARY_DIR}")
if(MSVC)
  # large generated translation units, UTF-8 doc comments
  target_compile_options(occjfx PRIVATE /bigobj /utf-8 /wd4996)
elseif(CMAKE_CXX_COMPILER_ID MATCHES "GNU|Clang")
  # generated code: unused parameters are common, deprecation warnings come from OCCT itself
  target_compile_options(occjfx PRIVATE -Wall -Wno-unused-parameter -Wno-deprecated-declarations)
endif()

# The binding is a real C API: compile a C program against it.
enable_testing()
add_executable(occjfx_c_test tests/c_test.c)
target_link_libraries(occjfx_c_test PRIVATE occjfx)
set_target_properties(occjfx_c_test PROPERTIES BUILD_RPATH "$<TARGET_FILE_DIR:occjfx>;${OpenCASCADE_LIBRARY_DIR}")
add_test(NAME occjfx_c_test COMMAND occjfx_c_test)
if(WIN32)
  # no RPATH on Windows: the test finds the OCCT DLLs through PATH
  set_tests_properties(occjfx_c_test PROPERTIES ENVIRONMENT_MODIFICATION
    "PATH=path_list_prepend:${OpenCASCADE_BINARY_DIR};PATH=path_list_prepend:${VCPKG_INSTALLED_DIR}/${VCPKG_TARGET_TRIPLET}/bin")
endif()

# ---------------------------------------------------------------------------------------------
# Natives for the Maven classifier jars (occt-java, classifier natives-<platform>):
#   cmake --build --preset <preset> --target occjfx_natives
# copies occjfx and every non-system library it needs to OCCJFX_NATIVES_DIR, see
# cmake/StageNatives.cmake. Maven packages each native/dist/<platform> it finds.
if(WIN32)
  set(_occjfx_os windows)
elseif(APPLE)
  set(_occjfx_os osx)
else()
  set(_occjfx_os linux)
endif()
string(TOLOWER "${CMAKE_SYSTEM_PROCESSOR}" _occjfx_arch)
if(_occjfx_arch MATCHES "^(x86_64|amd64|x64)$")
  set(_occjfx_arch x86_64)
elseif(_occjfx_arch MATCHES "^(aarch64|arm64)$")
  set(_occjfx_arch aarch64)
endif()
set(OCCJFX_PLATFORM "${_occjfx_os}-${_occjfx_arch}" CACHE STRING
  "Platform id of the natives (must match NativeLoader.platform() in occt-java)")
set(OCCJFX_NATIVES_DIR "${CMAKE_CURRENT_SOURCE_DIR}/dist/${OCCJFX_PLATFORM}" CACHE PATH
  "Output directory of the target occjfx_natives")
set(OCCJFX_OCCT_LICENSE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../OCCT" CACHE PATH
  "Directory with the OCCT license files (LICENSE_LGPL_21.txt, OCCT_LGPL_EXCEPTION.txt)")
set(OCCJFX_LICENSE_PORTS "freetype;zlib;bzip2;libpng;brotli" CACHE STRING
  "vcpkg ports whose copyright file is bundled if installed (libraries linked into OCCT)")
option(OCCJFX_BUNDLE_MSVC_RUNTIME "Bundle msvcp140/vcruntime140 (the JDK ships them already)" OFF)

set(_occjfx_search_dirs "${OpenCASCADE_LIBRARY_DIR}" "${OpenCASCADE_BINARY_DIR}")
set(_occjfx_vcpkg_dirs "")
if(VCPKG_INSTALLED_DIR AND VCPKG_TARGET_TRIPLET)
  list(APPEND _occjfx_vcpkg_dirs "${VCPKG_INSTALLED_DIR}/${VCPKG_TARGET_TRIPLET}")
endif()
if(OpenCASCADE_DIR AND EXISTS "${OpenCASCADE_DIR}/vcpkg_installed/${VCPKG_TARGET_TRIPLET}")
  list(APPEND _occjfx_vcpkg_dirs "${OpenCASCADE_DIR}/vcpkg_installed/${VCPKG_TARGET_TRIPLET}") # prebuilt OCCT tree
endif()
set(_occjfx_licenses
  "${OCCJFX_OCCT_LICENSE_DIR}/LICENSE_LGPL_21.txt"
  "${OCCJFX_OCCT_LICENSE_DIR}/OCCT_LGPL_EXCEPTION.txt")
foreach(_dir IN LISTS _occjfx_vcpkg_dirs)
  list(APPEND _occjfx_search_dirs "${_dir}/bin" "${_dir}/lib")
  foreach(_port IN LISTS OCCJFX_LICENSE_PORTS)
    if(EXISTS "${_dir}/share/${_port}/copyright" AND NOT _port IN_LIST _occjfx_license_ports_found)
      list(APPEND _occjfx_licenses "${_dir}/share/${_port}/copyright")
      list(APPEND _occjfx_license_ports_found "${_port}")
    endif()
  endforeach()
endforeach()
list(FILTER _occjfx_search_dirs EXCLUDE REGEX "^$")
string(JOIN "|" _occjfx_search_arg ${_occjfx_search_dirs})
string(JOIN "|" _occjfx_license_arg ${_occjfx_licenses})

set(_occjfx_tool_args "")
if(WIN32)
  if(MSVC)
    get_filename_component(_occjfx_cl_dir "${CMAKE_CXX_COMPILER}" DIRECTORY)
    find_program(OCCJFX_DUMPBIN dumpbin HINTS "${_occjfx_cl_dir}" REQUIRED)
    set(_occjfx_tool_args -DCMAKE_GET_RUNTIME_DEPENDENCIES_TOOL=dumpbin
      "-DCMAKE_GET_RUNTIME_DEPENDENCIES_COMMAND=${OCCJFX_DUMPBIN}")
  else()
    set(_occjfx_tool_args -DCMAKE_GET_RUNTIME_DEPENDENCIES_TOOL=objdump
      "-DCMAKE_GET_RUNTIME_DEPENDENCIES_COMMAND=${CMAKE_OBJDUMP}")
  endif()
endif()

add_custom_target(occjfx_natives
  COMMAND "${CMAKE_COMMAND}"
    "-DOCCJFX_LIBRARY=$<TARGET_FILE:occjfx>"
    "-DOCCJFX_DEST=${OCCJFX_NATIVES_DIR}"
    "-DOCCJFX_PLATFORM=${OCCJFX_PLATFORM}"
    "-DOCCJFX_SEARCH_DIRS=${_occjfx_search_arg}"
    "-DOCCJFX_LICENSES=${_occjfx_license_arg}"
    "-DOCCJFX_BUNDLE_MSVC_RUNTIME=${OCCJFX_BUNDLE_MSVC_RUNTIME}"
    ${_occjfx_tool_args}
    -P "${CMAKE_CURRENT_SOURCE_DIR}/cmake/StageNatives.cmake"
  DEPENDS occjfx
  COMMENT "Staging occjfx natives for ${OCCJFX_PLATFORM}"
  VERBATIM)

include(GNUInstallDirs)
install(TARGETS occjfx EXPORT occjfxTargets
  LIBRARY DESTINATION ${CMAKE_INSTALL_LIBDIR}
  RUNTIME DESTINATION ${CMAKE_INSTALL_BINDIR}
  ARCHIVE DESTINATION ${CMAKE_INSTALL_LIBDIR})
install(FILES ${OCCJFX_GENERATED_HEADERS} src/occjfx_viewer.h src/occjfx_geom.h src/occjfx_analysis.h "${OCCJFX_GENERATED_DIR}/occjfx.h"
  DESTINATION include/occjfx)
