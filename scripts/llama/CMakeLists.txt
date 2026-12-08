cmake_minimum_required(VERSION 3.21)
project(skald_llama LANGUAGES C CXX)

# Everything comes from git submodules (git submodule update --init), so a
# fresh clone builds with only the NDK: no host Vulkan SDK, no prebuilt .so.
set(SKALD_ROOT "${CMAKE_CURRENT_LIST_DIR}/../..")
set(LLAMA_SRC "${SKALD_ROOT}/third_party/llama.cpp" CACHE PATH "llama.cpp source tree")
if(NOT EXISTS "${LLAMA_SRC}/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp not found at ${LLAMA_SRC}: run git submodule update --init")
endif()

# The NDK ships the C Vulkan header and libvulkan.so but not vulkan.hpp, the
# SPIR-V headers' CMake config, or (outside shader-tools) glslc. The headers
# come from submodules pinned to VK_HEADER_VERSION 275, the NDK 27 sysroot's.
set(Vulkan_INCLUDE_DIR "${SKALD_ROOT}/third_party/Vulkan-Headers/include" CACHE PATH "" FORCE)
set(SPIRV-Headers_DIR "${CMAKE_CURRENT_LIST_DIR}/cmake" CACHE PATH "" FORCE)
if(NOT Vulkan_GLSLC_EXECUTABLE)
    file(GLOB _glslc "${ANDROID_NDK}/shader-tools/*/glslc")
    list(GET _glslc 0 _glslc)
    set(Vulkan_GLSLC_EXECUTABLE "${_glslc}" CACHE FILEPATH "" FORCE)
endif()

# vulkan-shaders-gen is compiled for the build machine, not the phone.
find_program(SKALD_HOST_CC NAMES gcc clang cc NO_CMAKE_FIND_ROOT_PATH)
find_program(SKALD_HOST_CXX NAMES g++ clang++ c++ NO_CMAKE_FIND_ROOT_PATH)
if(NOT SKALD_HOST_CC OR NOT SKALD_HOST_CXX)
    message(FATAL_ERROR "A host C/C++ compiler (gcc or clang) is needed to build vulkan-shaders-gen")
endif()
configure_file("${CMAKE_CURRENT_LIST_DIR}/cmake/host-toolchain.cmake.in"
    "${CMAKE_BINARY_DIR}/skald-host-toolchain.cmake" @ONLY)
set(GGML_VULKAN_SHADERS_GEN_TOOLCHAIN "${CMAKE_BINARY_DIR}/skald-host-toolchain.cmake" CACHE FILEPATH "" FORCE)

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

# ggml-vulkan find_package()s SPIRV-Headers but never links the target, so
# the include path has to be global.
include_directories(SYSTEM "${SKALD_ROOT}/third_party/SPIRV-Headers/include")
add_subdirectory(${LLAMA_SRC} llama)

add_library(skald_llama SHARED llama_jni.cpp)

target_include_directories(skald_llama PRIVATE
    ${LLAMA_SRC}/include
    ${LLAMA_SRC}/ggml/include)

target_link_libraries(skald_llama PRIVATE llama android log)