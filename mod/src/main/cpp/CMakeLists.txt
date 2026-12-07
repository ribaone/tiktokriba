cmake_minimum_required(VERSION 3.28)
project(riba LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 17)
# The libcxx prefab is the small one: no exceptions, no RTTI. Everything
# linked into libriba.so is built the same way.
string(APPEND CMAKE_CXX_FLAGS " -fno-exceptions -fno-rtti")

set(THIRD_PARTY ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party)

find_package(cxx REQUIRED CONFIG)     # org.lsposed.libcxx: static libc++ with std modules
find_package(dobby REQUIRED CONFIG)   # inline hooks, static

# LSPlant (ART method hooking), as a static library inside libriba.so.
set(LSPLANT_STANDALONE ON CACHE BOOL "" FORCE)
set(LSPLANT_BUILD_SHARED OFF CACHE BOOL "" FORCE)
add_subdirectory(${THIRD_PARTY}/lsplant/lsplant/src/main/jni lsplant EXCLUDE_FROM_ALL)

# xDL (finds libart.so's internal symbols, including .gnu_debugdata), static as well.
set(XDL_DIR ${THIRD_PARTY}/xdl/xdl/src/main/cpp)
add_library(riba_xdl STATIC
        ${XDL_DIR}/xdl.c
        ${XDL_DIR}/xdl_iterate.c
        ${XDL_DIR}/xdl_linker.c
        ${XDL_DIR}/xdl_lzma.c
        ${XDL_DIR}/xdl_util.c)
target_include_directories(riba_xdl PUBLIC ${XDL_DIR}/include)
target_compile_options(riba_xdl PRIVATE -w)

add_library(riba SHARED riba_native.cpp dobby_code_patch.cpp)
set_target_properties(riba PROPERTIES CXX_SCAN_FOR_MODULES ON)
target_link_libraries(riba PRIVATE lsplant_static dobby::dobby riba_xdl cxx::cxx log)
target_compile_options(riba PRIVATE -Wall -Wextra -fvisibility=hidden)
# Only JNI_OnLoad is exported; nothing from the static archives leaks out and
# collides with the same libraries TikTok may load itself.
target_link_options(riba PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
# Route the Dobby 1.2 archive's patch calls through the page-aware implementation.
target_link_options(riba PRIVATE -Wl,--wrap=CodePatch)
