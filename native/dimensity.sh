#!/bin/sh
# Build the engine for the Dimensity 9500 and put it where Gradle takes it from. It is npu/chat.cpp of
# https://github.com/charlesnchr/mediatek-npu-engine. NDK is the root of an Android NDK, and it needs uv, which fetches MediaTek's SDK for its
# headers. Nothing of the SDK gets into the program: in the app it loads the library that is on the phone, and that has another name.
set -eu
here=$(cd "$(dirname "$0")" && pwd); [ -f "$here/env.local.sh" ] && . "$here/env.local.sh"; to=$here/../app/src/arm64/jniLibs/arm64-v8a; src=${DIMENSITY_DIR:-$here/../build/mediatek-npu-engine}
if [ ! -d "$src/.git" ]; then
  git init -q "$src"; git -C "$src" fetch -q --depth 1 https://github.com/charlesnchr/mediatek-npu-engine.git 91b11e384f5463701e5325bdf744586084b634f2; git -C "$src" checkout -q FETCH_HEAD
fi
bin=${NDK:?Set NDK to the root of an Android NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin; mkdir -p "$to"
cd "$src"; uv sync -q --locked; sdk=$(echo .venv/lib/python3*/site-packages/ai_edge_litert_sdk_mediatek/data/v9_0_3/usdk)
"$bin/aarch64-linux-android30-clang++" -std=c++20 -O2 -march=armv8.2-a+fp16+fp16fml+dotprod -static-libstdc++ -I"$sdk/include" npu/chat.cpp "$sdk/lib64/libneuronusdk_adapter.so" -landroid -s -o "$to/libengine.so"
uvx -q patchelf --replace-needed libneuronusdk_adapter.so.9 libneuronusdk_adapter.9.mtk.so "$to/libengine.so"
ls -la "$to/libengine.so"; "$bin/llvm-readelf" -d "$to/libengine.so" | grep NEEDED
