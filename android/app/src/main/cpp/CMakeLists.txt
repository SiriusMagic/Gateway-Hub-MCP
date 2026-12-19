cmake_minimum_required(VERSION 3.22)
project(lucia_llama LANGUAGES C CXX)

# llama.cpp and whisper.cpp are built for 64-bit ARM only (the only ABI the APK ships).
if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
    return()
endif()

include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# mtmd (llama.cpp's audio and image encoders), library only, for Cohere Transcribe (lucia_cohere.cpp).
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)
set(MTMD_VIDEO OFF CACHE BOOL "" FORCE)
# Pinned by its full commit id (git checks it): this one has Cohere Transcribe 2.0 (cohere_asr_v2).
FetchContent_Declare(llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG e922afc6eaafefa3aafe1ef5a806643171b46841
)
FetchContent_MakeAvailable(llama_cpp)

add_library(lucia_llama SHARED lucia_llama.cpp lucia_cohere.cpp)
target_compile_features(lucia_llama PRIVATE cxx_std_17)
target_link_libraries(lucia_llama PRIVATE llama mtmd)

set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
FetchContent_Declare(whisper_cpp
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/9386f239401074690479731c1e41683fbbeac557
    URL_HASH SHA256=0cc49e22729edd3cd2e7727522b456f459e1860fe65e975b39ce1a194857f9d5
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
)
FetchContent_MakeAvailable(whisper_cpp)

add_library(lucia_whisper SHARED lucia_whisper.cpp)
target_compile_features(lucia_whisper PRIVATE cxx_std_17)
target_link_libraries(lucia_whisper PRIVATE whisper)
target_link_options(lucia_whisper PRIVATE "-Wl,--exclude-libs,ALL")
target_link_options(lucia_llama PRIVATE "-Wl,--exclude-libs,ALL")
