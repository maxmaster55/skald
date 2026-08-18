#!/usr/bin/env bash
# Builds libskald_llama.so (llama.cpp + the JNI wrapper, Vulkan GPU backend) for
# arm64-v8a and drops it into app/src/main/jniLibs, mirroring how sherpa-onnx is
# vendored as a prebuilt artifact rather than built by AGP.
#
# Prerequisites: llama.cpp source at third_party/llama.cpp (extract the
# b10472 tarball there), the Android NDK, and a cmake >= 3.21 on the host.
#
#   git clone --depth 1 --branch b10472 \
#       https://github.com/ggml-org/llama.cpp.git third_party/llama.cpp
#
# Run from the repo root:  ./scripts/build-llama.sh

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LLAMA_SRC="${LLAMA_SRC:-$ROOT/third_party/llama.cpp}"
NDK="${ANDROID_NDK:-$HOME/Android/Sdk/ndk/27.0.12077973}"
ABI=arm64-v8a
BUILD_DIR="$ROOT/third_party/build/llama"
OUT_DIR="$ROOT/app/src/main/jniLibs/$ABI"

if [[ ! -f "$LLAMA_SRC/CMakeLists.txt" ]]; then
    echo "llama.cpp not found at $LLAMA_SRC" >&2
    echo "Extract the b10472 tarball there first." >&2
    exit 1
fi
if [[ ! -f "$NDK/build/cmake/android.toolchain.cmake" ]]; then
    echo "NDK not found at $NDK (set ANDROID_NDK)" >&2
    exit 1
fi

SYSROOT="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot"

# The NDK ships only the C Vulkan header; ggml-vulkan.cpp needs the C++
# bindings (vulkan.hpp) and SPIRV-Headers (spirv.hpp). Vendor the host's
# headers (VK_HEADER_VERSION must match the NDK's, currently 275) so the
# build is self-contained.
VULKAN_HPP="$ROOT/third_party/vulkan-hpp"
if [[ ! -f "$VULKAN_HPP/vulkan/vulkan.hpp" ]]; then
    mkdir -p "$VULKAN_HPP"
    cp -r /usr/include/vulkan "$VULKAN_HPP/vulkan"
    cp -r /usr/include/spirv "$VULKAN_HPP/spirv"
fi

cmake -S "$ROOT/scripts/llama" -B "$BUILD_DIR" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM=android-26 \
    -DCMAKE_BUILD_TYPE=Release \
    -DLLAMA_SRC="$LLAMA_SRC" \
    -DVulkan_INCLUDE_DIR="$VULKAN_HPP" \
    -DVulkan_LIBRARY="$SYSROOT/usr/lib/aarch64-linux-android/34/libvulkan.so" \
    -DSPIRV-Headers_DIR=/usr/share/cmake/SPIRV-Headers

cmake --build "$BUILD_DIR" --config Release -j"$(nproc)" --target skald_llama

mkdir -p "$OUT_DIR"
cp "$BUILD_DIR/libskald_llama.so" "$OUT_DIR/libskald_llama.so"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" "$OUT_DIR/libskald_llama.so"
echo "Built $OUT_DIR/libskald_llama.so"