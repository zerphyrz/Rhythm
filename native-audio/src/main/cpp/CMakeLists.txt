cmake_minimum_required(VERSION 3.22.1)
project(rhythm_native_audio LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Required for 16 KB memory page alignment on Android 15+ devices.
add_link_options("-Wl,-z,max-page-size=16384")

# Reproducible builds: the NDK toolchain appends -Wl,--build-id=sha1; its hash
# includes absolute build paths from the unstripped debug info. The packaged
# library is stripped anyway, so disable the note. This is appended after the
# NDK's flag, and lld uses the last --build-id value.
add_link_options("-Wl,--build-id=none")

add_library(
    rhythm_native_audio
    SHARED
    dsd_decimator.cpp
    sinc_resampler.cpp
    aaudio_direct_probe.cpp
    usb_audio_output.cpp
    native_audio_jni.cpp
)

target_include_directories(
    rhythm_native_audio
    PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
)

target_compile_options(
    rhythm_native_audio
    PRIVATE
    $<$<CONFIG:Debug>:-O2>
    -Wall
    -Wextra
    -Wpedantic
)

target_link_libraries(
    rhythm_native_audio
    PRIVATE
    aaudio
    android
    log
)

# Tempo / pitch engine. Kept in its own library so it carries no audio-device dependencies.
add_library(
    zeromix_tempo
    SHARED
    tempo_pitch_engine.cpp
    tempo_pitch_jni.cpp
)

target_include_directories(zeromix_tempo PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
target_include_directories(zeromix_tempo SYSTEM PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/third_party")

# Always optimised: an -O0 build cannot keep up with real time on slower phones.
target_compile_options(zeromix_tempo PRIVATE -O3 -fno-math-errno -Wall -Wextra)
