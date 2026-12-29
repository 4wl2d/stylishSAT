cmake_minimum_required(VERSION 3.22.1)
project(stylish_whisper LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Keep release diagnostics independent of the host account, checkout location and AGP build
# directory. Apply this before whisper.cpp so ggml's __FILE__ uses the same relative paths.
if(CMAKE_CXX_COMPILER_ID MATCHES "Clang" AND NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
    add_compile_options("-ffile-prefix-map=${CMAKE_CURRENT_BINARY_DIR}=native"
                        "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=jni")
endif()
# Official whisper.cpp b4938, a submodule at an immutable commit.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
# ggml asks Git for a commit to print. The answer depends on the clone, so the same source would give different libraries.
find_program(GIT_EXE NAMES true NO_CMAKE_FIND_ROOT_PATH)
add_subdirectory(whisper.cpp)
# Tensor kernels need optimization even in the debuggable Android app. Leave JNI
# symbols/debuggability intact and use only baseline ABI instructions, not host-native flags.
foreach(runtime_target whisper ggml ggml-base ggml-cpu)
    if(TARGET ${runtime_target})
        target_compile_options(${runtime_target} PRIVATE $<$<CONFIG:Debug>:-O3>)
    endif()
endforeach()
add_library(stylish_whisper SHARED whisper_jni.cpp)
target_link_libraries(stylish_whisper PRIVATE whisper android log)
# F-Droid builds the app on Linux and compares the result with the published APK. The machine code is the same as on
# macOS, but the build ID and the compiler names in .comment, partly from the NDK's own files, are not.
target_link_options(stylish_whisper PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--build-id=none")
add_custom_command(TARGET stylish_whisper POST_BUILD VERBATIM
    COMMAND ${CMAKE_OBJCOPY} --remove-section=.comment $<TARGET_FILE:stylish_whisper>)
