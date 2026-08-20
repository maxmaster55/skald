cmake_minimum_required(VERSION 3.21)
project(skald_llama LANGUAGES C CXX)

if(NOT DEFINED LLAMA_SRC)
    message(FATAL_ERROR "LLAMA_SRC must point at the llama.cpp source tree")
endif()

# Options must be set before llama.cpp is pulled in, as its root CMakeLists
# reads them to decide which backends and targets to build.
set(GGML_VULKAN ON CACHE BOOL "" FORCE)

# OpenCL, for the GPUs Vulkan cannot reach.
#
# ggml's Vulkan backend hard-requires Vulkan 1.2 and cannot be safely coerced
# past it — a Mali-G76 on a 1.1 driver registers and then crashes inside ggml's
# own allocation path, which nothing above it can guard. OpenCL has no such
# version cliff: the Qualcomm paths are opt-in and the generic one needs only
# cl_khr_fp16 and cl_khr_subgroups, which Mali has. Both backends are compiled
# in and whichever registers at runtime is used.
set(GGML_OPENCL ON CACHE BOOL "" FORCE)
# Adreno kernels default ON and are Qualcomm-specific; this device is Mali, and
# the generic path is the portable one.
set(GGML_OPENCL_USE_ADRENO_KERNELS OFF CACHE BOOL "" FORCE)
# Target OpenCL 2.0. The vendor driver on this class of device exports 2.x only;
# building against 3.0 pulls in clCreateBufferWithProperties, which it does not
# export, and the link fails. The 3.0-only path is a Qualcomm large-buffer
# extension that is dead on Mali regardless.
set(GGML_OPENCL_TARGET_VERSION 200 CACHE STRING "" FORCE)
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

# The NDK ships no OpenCL headers or stub, so both are vendored: Khronos headers
# and the device's own libOpenCL.so to link against. At runtime Android resolves
# the real vendor driver from /vendor/lib64.
set(OpenCL_INCLUDE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../third_party/opencl"
    CACHE PATH "" FORCE)
set(OpenCL_LIBRARY
    "${CMAKE_CURRENT_SOURCE_DIR}/../../third_party/opencl/lib/${ANDROID_ABI}/libOpenCL.so"
    CACHE FILEPATH "" FORCE)

add_subdirectory(${LLAMA_SRC} llama)

add_library(skald_llama SHARED llama_jni.cpp)

target_include_directories(skald_llama PRIVATE
    ${LLAMA_SRC}/include
    ${LLAMA_SRC}/ggml/include)

target_link_libraries(skald_llama PRIVATE llama android log)