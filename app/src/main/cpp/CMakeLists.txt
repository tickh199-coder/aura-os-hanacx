cmake_minimum_required(VERSION 3.22.1)
project(aura_audio LANGUAGES CXX)

# C++26 (clang from NDK r27+ understands -std=c++2c; CMake 3.22 has no CXX_STANDARD 26, so set the flag directly).
set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

include(FetchContent)
FetchContent_Declare(
    oboe
    GIT_REPOSITORY https://github.com/google/oboe.git
    GIT_TAG 1.11.2
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(oboe)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(RUST_TARGET "aarch64-linux-android")
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(RUST_TARGET "armv7-linux-androideabi")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(RUST_TARGET "x86_64-linux-android")
else()
    set(RUST_TARGET "i686-linux-android")
endif()

set(RUST_LIB_PATH "${CMAKE_SOURCE_DIR}/../../../../rust/hanacx_dsp/target/${RUST_TARGET}/release/libhanacx_dsp.a")
add_library(hanacx_dsp STATIC IMPORTED)
set_target_properties(hanacx_dsp PROPERTIES IMPORTED_LOCATION "${RUST_LIB_PATH}")

add_library(aura_audio SHARED audio_engine.cpp native_decoder_jni.cpp)
target_include_directories(aura_audio PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
# NOTE: no -ffast-math. It lets the compiler delete std::isfinite()/NaN checks, which guard the DSP against bad UI values.
target_compile_options(aura_audio PRIVATE -std=c++2c -O3 -fno-math-errno -Wall -Wextra)
# third-party single-header decoders (public domain): their warnings are not ours to fix
set_source_files_properties(native_decoder_jni.cpp PROPERTIES COMPILE_OPTIONS "-Wno-unused-function;-Wno-unused-parameter;-Wno-sign-compare")
target_link_libraries(aura_audio PRIVATE oboe hanacx_dsp android log)
