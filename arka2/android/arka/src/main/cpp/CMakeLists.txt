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

# Whisper para el panel del asistente, que no puede esperar a JavaScript. Es el whisper.cpp que ya trae whisper.rn (la misma
# versión que oye en el chat); aquí solo cambia el puente. Dos bibliotecas: para cualquier ARM de 64 bits y para los que
# tienen dotprod y fp16, mucho más rápidos. `Whisper.kt` elige.
set(WHISPER_RN ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../node_modules/whisper.rn/cpp CACHE PATH "")
function(biblioteca_whisper nombre arq)
    set(W ${WHISPER_RN})
    add_library(${nombre} SHARED arka_whisper.cpp ${W}/whisper.cpp
        ${W}/ggml.c ${W}/ggml.cpp ${W}/ggml-alloc.c ${W}/ggml-backend.cpp ${W}/ggml-backend-meta.cpp ${W}/ggml-backend-reg.cpp
        ${W}/ggml-backend-dl.cpp ${W}/ggml-opt.cpp ${W}/ggml-threading.cpp ${W}/ggml-quants.c ${W}/gguf.cpp
        ${W}/ggml-cpu/ggml-cpu.c ${W}/ggml-cpu/ggml-cpu.cpp ${W}/ggml-cpu/quants.c ${W}/ggml-cpu/traits.cpp ${W}/ggml-cpu/repack.cpp
        ${W}/ggml-cpu/unary-ops.cpp ${W}/ggml-cpu/binary-ops.cpp ${W}/ggml-cpu/vec.cpp ${W}/ggml-cpu/ops.cpp
        ${W}/ggml-cpu/amx/amx.cpp ${W}/ggml-cpu/amx/mmq.cpp ${W}/ggml-cpu/arch/${arq}/quants.c ${W}/ggml-cpu/arch/${arq}/repack.cpp)
    target_include_directories(${nombre} PRIVATE ${W} ${W}/ggml-cpu)
    target_compile_features(${nombre} PRIVATE cxx_std_17)
    target_compile_definitions(${nombre} PRIVATE _GNU_SOURCE NDEBUG WSP_GGML_USE_CPU WSP_GGML_USE_CPU_REPACK)
    target_compile_options(${nombre} PRIVATE -O3 -pthread ${ARGN})
    if(ANDROID)
        target_link_libraries(${nombre} PRIVATE log android)
        target_link_options(${nombre} PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384)
    else()
        target_include_directories(${nombre} PRIVATE ${JNI_INCLUDE_DIRS})
    endif()
endfunction()
if(ANDROID)
    biblioteca_whisper(arka_whisper arm -march=armv8-a)
    biblioteca_whisper(arka_whisper_dot arm -march=armv8.2-a+fp16+dotprod)
else()
    biblioteca_whisper(arka_whisper x86 -march=native)
endif()
