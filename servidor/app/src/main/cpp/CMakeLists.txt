# El motor: llama.cpp sin su servidor, sin descargas y sin red, y un JNI pequeño encima.
# El código de llama.cpp no se copia al repositorio: se lee de LLAMA_DIR y tiene que ser este commit.
cmake_minimum_required(VERSION 3.22)
project(arka_servidor C CXX)

set(LLAMA_COMMIT_ESPERADO e922afc6eaafefa3aafe1ef5a806643171b46841)
if(NOT LLAMA_DIR)
    message(FATAL_ERROR "Falta LLAMA_DIR: la carpeta de llama.cpp en el commit ${LLAMA_COMMIT_ESPERADO}")
endif()
execute_process(COMMAND git -C ${LLAMA_DIR} rev-parse HEAD OUTPUT_VARIABLE COMMIT OUTPUT_STRIP_TRAILING_WHITESPACE)
execute_process(COMMAND git -C ${LLAMA_DIR} status --porcelain --untracked-files=no OUTPUT_VARIABLE CAMBIOS)
if(NOT COMMIT STREQUAL LLAMA_COMMIT_ESPERADO OR CAMBIOS)
    message(FATAL_ERROR "llama.cpp no es el que se probó: ${COMMIT} ${CAMBIOS}")
endif()

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
foreach(NO LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_TOOLS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_SERVER LLAMA_BUILD_APP
        LLAMA_OPENSSL LLAMA_SUBPROCESS GGML_OPENMP GGML_CPU_KLEIDIAI GGML_NATIVE GGML_CCACHE LLAMA_ALL_WARNINGS GGML_ALL_WARNINGS)
    set(${NO} OFF CACHE BOOL "" FORCE)
endforeach()
# Cada variante de la CPU es una biblioteca: se carga la mejor que entienda el teléfono.
foreach(SI BUILD_SHARED_LIBS GGML_BACKEND_DL GGML_CPU_ALL_VARIANTS)
    set(${SI} ON CACHE BOOL "" FORCE)
endforeach()
add_compile_options(-ffunction-sections -fdata-sections)
if(ANDROID)
    add_link_options(-Wl,-z,max-page-size=16384 -Wl,--gc-sections)
endif()
add_subdirectory(${LLAMA_DIR} llama EXCLUDE_FROM_ALL)

# De `common`, solo la plantilla de chat, las herramientas y el muestreo. Nada que abra una conexión.
set(C ${LLAMA_DIR}/common)
include(${C}/parsers/sources.cmake)
set(LLAMA_BUILD_NUMBER 0)
set(LLAMA_BUILD_COMMIT ${LLAMA_COMMIT_ESPERADO})
configure_file(${C}/build-info.cpp.in ${CMAKE_CURRENT_BINARY_DIR}/build-info.cpp)
add_library(charla STATIC ${LLAMA_CHAT_PARSERS_SOURCES} ${CMAKE_CURRENT_BINARY_DIR}/build-info.cpp
    ${C}/chat-auto-parser-generator.cpp ${C}/chat-auto-parser-helpers.cpp ${C}/chat-diff-analyzer.cpp ${C}/chat-peg-parser.cpp
    ${C}/chat.cpp ${C}/common.cpp ${C}/fit.cpp ${C}/json-schema-to-grammar.cpp ${C}/json-schema.cpp ${C}/json.cpp ${C}/llguidance.cpp
    ${C}/log.cpp ${C}/peg-parser.cpp ${C}/reasoning-budget.cpp ${C}/sampling.cpp ${C}/trie.cpp ${C}/unicode.cpp
    ${C}/jinja/lexer.cpp ${C}/jinja/parser.cpp ${C}/jinja/runtime.cpp ${C}/jinja/value.cpp ${C}/jinja/string.cpp ${C}/jinja/caps.cpp)
set_target_properties(charla PROPERTIES POSITION_INDEPENDENT_CODE ON CXX_VISIBILITY_PRESET hidden)
target_include_directories(charla PUBLIC ${C} ${LLAMA_DIR}/vendor)
target_link_libraries(charla PUBLIC llama ggml)

# El RPC de ggml sin su transporte: reparto.cpp lo incluye y pone uno que no abre conexiones.
set(RPC ${LLAMA_DIR}/ggml/src/ggml-rpc)
add_library(reparto STATIC reparto.cpp ${RPC}/log.cpp)
set_target_properties(reparto PROPERTIES POSITION_INDEPENDENT_CODE ON CXX_VISIBILITY_PRESET hidden)
target_include_directories(reparto PRIVATE ${RPC} ${LLAMA_DIR}/ggml/src)
target_compile_options(reparto PRIVATE -Wno-return-type)   # tras un GGML_ABORT que ahora lanza
target_link_libraries(reparto PUBLIC ggml)

add_library(arka_motor SHARED motor.cpp)
set_target_properties(arka_motor PROPERTIES CXX_VISIBILITY_PRESET hidden)
target_compile_options(arka_motor PRIVATE -Wall -Wextra)
target_link_libraries(arka_motor PRIVATE charla reparto)
if(ANDROID)
    target_link_options(arka_motor PRIVATE -Wl,--exclude-libs,ALL -Wl,--no-undefined)
else()
    find_package(JNI REQUIRED)
    target_include_directories(arka_motor PRIVATE ${JNI_INCLUDE_DIRS})
endif()
