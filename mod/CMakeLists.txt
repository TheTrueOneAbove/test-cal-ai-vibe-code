cmake_minimum_required(VERSION 3.22)
project(dihclient_mod LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(DIH_VERSION "dev" CACHE STRING "Version string compiled into the mod")

add_library(dihclient SHARED
    src/dih_mod.cpp
    src/asset_override.cpp
    src/got_hook.cpp)
target_compile_definitions(dihclient PRIVATE DIH_VERSION="${DIH_VERSION}")
target_compile_options(dihclient PRIVATE -Wall -Wextra -fvisibility=hidden -fno-exceptions)

if(ANDROID)
    find_library(LOG_LIB log)
    target_link_libraries(dihclient PRIVATE ${LOG_LIB} dl)
    # static libc++ so the mod has no dependency on a particular libc++_shared.so
    target_link_options(dihclient PRIVATE -static-libstdc++ -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384 -s)
else()
    # host build for the end-to-end test (fake game + fake libandroid)
    find_package(JNI QUIET)
    if(JNI_FOUND)
        target_include_directories(dihclient PRIVATE ${JNI_INCLUDE_DIRS})
    else()
        target_include_directories(dihclient PRIVATE ${CMAKE_CURRENT_LIST_DIR}/test/include)
    endif()
    target_compile_definitions(dihclient PRIVATE DIH_ANDROID_LIB="libfakeandroid.so")
    target_link_libraries(dihclient PRIVATE dl)
endif()
