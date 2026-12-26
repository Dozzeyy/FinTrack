# FinTrack - on-device AI assistant native layer
# SPDX-License-Identifier: GPL-3.0-or-later

cmake_minimum_required(VERSION 3.22.1)
project(fintrack_llm LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(ANDROID AND (ANDROID_ABI STREQUAL "armeabi-v7a" OR ANDROID_ABI STREQUAL "x86"))
    add_library(fintrack_abi_stub SHARED abi_stub.c)
    return()
endif()

set(FINTRACK_LLAMA_DIR "${CMAKE_CURRENT_LIST_DIR}/llama.cpp" CACHE PATH "llama.cpp source tree")

if(NOT EXISTS "${FINTRACK_LLAMA_DIR}/include/llama.h")
    message(FATAL_ERROR
        "llama.cpp sources not found at ${FINTRACK_LLAMA_DIR}.\n"
        "Run:  git submodule update --init --recursive\n"
        "  or: ./scripts/fetch-llama.sh")
endif()

set(BUILD_SHARED_LIBS      ON  CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON     ON  CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER     OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP        OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL          OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE            OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE         OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI      OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP_FETCH      OFF CACHE BOOL "" FORCE)

if(ANDROID)
    set(GGML_BACKEND_DL        ON CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS  ON CACHE BOOL "" FORCE)
endif()

set(GGML_OPENMP OFF CACHE BOOL "" FORCE)

set(LLAMA_BUILD_COMMIT "aa16847d7" CACHE STRING "" FORCE)
set(LLAMA_BUILD_NUMBER 13085       CACHE STRING "" FORCE)
set(GIT_EXE OFF CACHE FILEPATH "" FORCE)

add_compile_options(
    "-ffile-prefix-map=${CMAKE_SOURCE_DIR}=."
    "-ffile-prefix-map=${CMAKE_BINARY_DIR}=build")
add_link_options("-Wl,--build-id=none")

add_subdirectory(${FINTRACK_LLAMA_DIR} build-llama)

add_library(fintrack_llm SHARED fintrack_llm.cpp)

target_include_directories(fintrack_llm PRIVATE
    ${FINTRACK_LLAMA_DIR}/include
    ${FINTRACK_LLAMA_DIR}/common
    ${FINTRACK_LLAMA_DIR}/ggml/include)

target_link_libraries(fintrack_llm PRIVATE llama llama-common ggml)

if(ANDROID)
    target_link_libraries(fintrack_llm PRIVATE android log)
    target_link_options(fintrack_llm PRIVATE "-Wl,-z,max-page-size=16384")
else()
    find_package(JNI REQUIRED)
    target_include_directories(fintrack_llm PRIVATE ${JNI_INCLUDE_DIRS})
endif()
