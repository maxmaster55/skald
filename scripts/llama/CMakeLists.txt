cmake_minimum_required(VERSION 3.21)
project(skald_llama LANGUAGES C CXX)

if(NOT DEFINED LLAMA_SRC)
    message(FATAL_ERROR "LLAMA_SRC must point at the llama.cpp source tree")
endif()

# Options must be set before llama.cpp is pulled in, as its root CMakeLists
# reads them to decide which backends and targets to build.
set(GGML_VULKAN ON CACHE BOOL "" FORCE)

# No OpenCL backend: it needs a device vendor libOpenCL.so to link against,
# which cannot be shipped or built from source. GPU offload is Vulkan; anything
# Vulkan cannot reach runs on the CPU backend.
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)

set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
# Kirin 990 (Cortex-A76/A55): armv8.2-a with dotprod + fp16. Without this,
# ggml-cpu compiles for the armv8-a baseline and Q4_K matmuls run 2-4x slower.
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

add_subdirectory(${LLAMA_SRC} llama)

add_library(skald_llama SHARED llama_jni.cpp)

target_include_directories(skald_llama PRIVATE
    ${LLAMA_SRC}/include
    ${LLAMA_SRC}/ggml/include)

target_link_libraries(skald_llama PRIVATE llama android log)