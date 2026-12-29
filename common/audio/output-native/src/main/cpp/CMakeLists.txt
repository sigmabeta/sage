cmake_minimum_required(VERSION 3.22.1)

project(sage_audio_output LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Oboe comes from Maven as a prefab package (the module's `implementation(libs.oboe)`).
find_package(oboe REQUIRED CONFIG)

add_library(sage_audio_output SHARED
    audio_engine.cpp
    jni_bridge.cpp
)

target_compile_options(sage_audio_output PRIVATE -Wall -Wextra -Werror)

target_link_libraries(sage_audio_output oboe::oboe aaudio log)
