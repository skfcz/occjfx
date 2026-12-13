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
if(CMAKE_CXX_COMPILER_ID MATCHES "GNU|Clang")
  # generated code: unused parameters are common, deprecation warnings come from OCCT itself
  target_compile_options(occjfx PRIVATE -Wall -Wno-unused-parameter -Wno-deprecated-declarations)
endif()

# The binding is a real C API: compile a C program against it.
enable_testing()
add_executable(occjfx_c_test tests/c_test.c)
target_link_libraries(occjfx_c_test PRIVATE occjfx)
set_target_properties(occjfx_c_test PROPERTIES BUILD_RPATH "$<TARGET_FILE_DIR:occjfx>;${OpenCASCADE_LIBRARY_DIR}")
add_test(NAME occjfx_c_test COMMAND occjfx_c_test)

include(GNUInstallDirs)
install(TARGETS occjfx EXPORT occjfxTargets LIBRARY DESTINATION ${CMAKE_INSTALL_LIBDIR})
install(FILES ${OCCJFX_GENERATED_HEADERS} src/occjfx_viewer.h src/occjfx_geom.h "${OCCJFX_GENERATED_DIR}/occjfx.h"
  DESTINATION include/occjfx)
