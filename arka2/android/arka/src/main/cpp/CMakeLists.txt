cmake_minimum_required(VERSION 3.22)
project(arka_cohere LANGUAGES C CXX)

# Cohere Transcribe 2.0 (cohere_asr_v2) no está en el llama.cpp que trae llama.rn: este es otro, solo para la voz, con sus
# símbolos escondidos dentro de la biblioteca. Sin servidor, sin red y sin vídeo.
include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
foreach(no LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_TOOLS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_SERVER GGML_NATIVE GGML_LLAMAFILE GGML_OPENMP MTMD_VIDEO)
    set(${no} OFF CACHE BOOL "" FORCE)
endforeach()
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
add_compile_options(-ffunction-sections -fdata-sections -g0)

# Fijado por su commit entero y su suma. El mismo que Arka 1.1.2.
FetchContent_Declare(llama_cpp
    URL https://codeload.github.com/ggml-org/llama.cpp/tar.gz/e922afc6eaafefa3aafe1ef5a806643171b46841
    URL_HASH SHA256=f49fc1fd6fb450aa0e2bb1cfdf26530606913c2cd7f6228a3816d499f228ea89
)
FetchContent_MakeAvailable(llama_cpp)

add_library(arka_cohere SHARED arka_cohere.cpp)
target_compile_features(arka_cohere PRIVATE cxx_std_17)
target_link_libraries(arka_cohere PRIVATE llama mtmd)
if(ANDROID)
    target_link_options(arka_cohere PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384)
else()
    find_package(JNI REQUIRED)   # para probarlo en un ordenador
    target_include_directories(arka_cohere PRIVATE ${JNI_INCLUDE_DIRS})
endif()
