# Stages the occjfx library and every non-system shared library it needs into one directory,
# the content of a Maven "natives-<platform>" classifier jar (see occt-java/pom.xml).
#
# Run by the CMake target "occjfx_natives" (cmake --build --preset <preset> --target occjfx_natives):
#
#   OCCJFX_LIBRARY      the built occjfx library (liboccjfx.so / occjfx.dll)
#   OCCJFX_DEST         output directory, e.g. native/dist/linux-x86_64 (emptied first)
#   OCCJFX_PLATFORM     platform id, e.g. linux-x86_64, windows-x86_64
#   OCCJFX_SEARCH_DIRS  "|" separated directories to resolve dependencies in (OCCT, vcpkg)
#   OCCJFX_LICENSES     "|" separated license files copied to OCCJFX_DEST/licenses
#   OCCJFX_BUNDLE_MSVC_RUNTIME  ON: also bundle msvcp140/vcruntime140 (the JDK already has them)
#
# Result:
#   <dest>/<libraries>             the binding and its dependencies (Linux: RUNPATH set to $ORIGIN)
#   <dest>/occjfx-natives.txt      manifest: "sha256 size file" per library, in load order
#   <dest>/licenses/...            license texts of the bundled libraries
#
# System libraries (libc, libstdc++, libGL, libX11, Windows system DLLs) are not bundled.
cmake_minimum_required(VERSION 3.25)

# Child mode: set the RUNPATH of one ELF file. Run as a separate process because file(RPATH_SET)
# fails, without a way to catch it, on files that have no RUNPATH entry at all.
if(DEFINED OCCJFX_SET_RPATH)
  file(RPATH_SET FILE "${OCCJFX_SET_RPATH}" NEW_RPATH "\$ORIGIN")
  return()
endif()

foreach(var OCCJFX_LIBRARY OCCJFX_DEST OCCJFX_PLATFORM)
  if(NOT DEFINED ${var} OR "${${var}}" STREQUAL "")
    message(FATAL_ERROR "StageNatives.cmake: ${var} is not set")
  endif()
endforeach()
string(REPLACE "|" ";" search_dirs "${OCCJFX_SEARCH_DIRS}")
string(REPLACE "|" ";" licenses "${OCCJFX_LICENSES}")

if(CMAKE_HOST_WIN32)
  set(CMAKE_GET_RUNTIME_DEPENDENCIES_PLATFORM "windows+pe")
  if(NOT CMAKE_GET_RUNTIME_DEPENDENCIES_TOOL)
    message(FATAL_ERROR "StageNatives.cmake: CMAKE_GET_RUNTIME_DEPENDENCIES_TOOL/_COMMAND (dumpbin or objdump) not set")
  endif()
else()
  set(CMAKE_GET_RUNTIME_DEPENDENCIES_PLATFORM "linux+elf")
endif()

# not bundled: resolved from the system / the JDK
set(pre_exclude
  "^api-ms-" "^ext-ms-"                                     # Windows API sets
  "^ld-linux" "^libc\\.so" "^libm\\.so" "^libdl\\.so" "^libpthread\\.so" "^librt\\.so"
  "^libstdc\\+\\+\\.so" "^libgcc_s\\.so"
  "^libGL" "^libOpenGL" "^libEGL" "^libX" "^libxcb" "^libdrm")
if(NOT OCCJFX_BUNDLE_MSVC_RUNTIME)
  list(APPEND pre_exclude "^msvcp[0-9]+" "^vcruntime[0-9]+" "^concrt[0-9]+")
endif()
set(post_exclude
  "^/lib/" "^/lib64/" "^/usr/" "^/opt/rh/"                  # Linux system locations
  "[/\\\\][Ww][Ii][Nn][Dd][Oo][Ww][Ss][/\\\\]")             # C:\Windows\System32 etc.

file(GET_RUNTIME_DEPENDENCIES
  LIBRARIES "${OCCJFX_LIBRARY}"
  DIRECTORIES ${search_dirs}
  PRE_EXCLUDE_REGEXES ${pre_exclude}
  POST_EXCLUDE_REGEXES ${post_exclude}
  RESOLVED_DEPENDENCIES_VAR deps
  UNRESOLVED_DEPENDENCIES_VAR unresolved
  CONFLICTING_DEPENDENCIES_PREFIX conflicts)
if(unresolved)
  message(FATAL_ERROR "occjfx natives: unresolved dependencies: ${unresolved}\n"
    "searched in: ${search_dirs}")
endif()
foreach(name IN LISTS conflicts_FILENAMES)
  message(WARNING "occjfx natives: ${name} found more than once: ${conflicts_${name}}, using the first")
endforeach()

# copy: the file name of the resolved path is the name the dependents ask for (the SONAME on Linux)
file(REMOVE_RECURSE "${OCCJFX_DEST}")
file(MAKE_DIRECTORY "${OCCJFX_DEST}")
set(staged "")
foreach(lib IN LISTS deps ITEMS "${OCCJFX_LIBRARY}")
  get_filename_component(name "${lib}" NAME)
  file(REAL_PATH "${lib}" real)
  file(COPY_FILE "${real}" "${OCCJFX_DEST}/${name}")
  list(APPEND staged "${name}")
  if(NOT CMAKE_HOST_WIN32)
    # replace absolute build paths: dependencies are found next to the library
    execute_process(COMMAND "${CMAKE_COMMAND}" "-DOCCJFX_SET_RPATH=${OCCJFX_DEST}/${name}"
      -P "${CMAKE_CURRENT_LIST_FILE}" RESULT_VARIABLE rc OUTPUT_QUIET ERROR_QUIET)
  endif()
endforeach()

# load order: a library depends (transitively) on strictly fewer bundled libraries than each of
# its dependents, so sorting by that count is a valid order (Windows has no RPATH: the loader
# must load dependencies first, then the already loaded module is reused by name).
set(keyed "")
foreach(name IN LISTS staged)
  file(GET_RUNTIME_DEPENDENCIES
    LIBRARIES "${OCCJFX_DEST}/${name}"
    DIRECTORIES "${OCCJFX_DEST}"
    PRE_EXCLUDE_REGEXES ${pre_exclude}
    POST_EXCLUDE_REGEXES ${post_exclude}
    RESOLVED_DEPENDENCIES_VAR own
    UNRESOLVED_DEPENDENCIES_VAR own_unresolved)
  set(count 0)
  foreach(dep IN LISTS own)
    get_filename_component(dep_name "${dep}" NAME)
    if(dep_name IN_LIST staged)
      math(EXPR count "${count} + 1")
    endif()
  endforeach()
  string(LENGTH "${count}" len)
  math(EXPR pad "5 - ${len}")
  string(REPEAT "0" ${pad} zeros)
  list(APPEND keyed "${zeros}${count}|${name}")
endforeach()
list(SORT keyed)
if(OCCJFX_DEBUG)
  message(STATUS "load order keys: ${keyed}")
endif()

set(manifest "# occjfx native libraries for ${OCCJFX_PLATFORM}, in load order: sha256 size file\n")
set(total 0)
foreach(entry IN LISTS keyed)
  string(REGEX REPLACE "^[0-9]+\\|" "" name "${entry}")
  file(SHA256 "${OCCJFX_DEST}/${name}" hash)
  file(SIZE "${OCCJFX_DEST}/${name}" size)
  math(EXPR total "${total} + ${size}")
  string(APPEND manifest "${hash} ${size} ${name}\n")
endforeach()
file(WRITE "${OCCJFX_DEST}/occjfx-natives.txt" "${manifest}")

foreach(lic IN LISTS licenses)
  if(EXISTS "${lic}")
    # vcpkg names every license "copyright": use the port directory name instead
    get_filename_component(lic_name "${lic}" NAME)
    if(lic_name STREQUAL "copyright")
      get_filename_component(port_dir "${lic}" DIRECTORY)
      get_filename_component(lic_name "${port_dir}" NAME)
      set(lic_name "${lic_name}-copyright.txt")
    endif()
    file(MAKE_DIRECTORY "${OCCJFX_DEST}/licenses")
    file(COPY_FILE "${lic}" "${OCCJFX_DEST}/licenses/${lic_name}")
  endif()
endforeach()

list(LENGTH staged n)
math(EXPR mib "${total} / 1048576")
message(STATUS "occjfx natives (${OCCJFX_PLATFORM}): ${n} libraries, ${mib} MiB -> ${OCCJFX_DEST}")
