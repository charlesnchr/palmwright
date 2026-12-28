#!/bin/sh
# Build the engine for tablets and phones with a Snapdragon and put it where Gradle takes it from: llama.cpp's server as one
# program, and the part of it that runs on the Hexagon NPU. It needs Docker, and fetches llama.cpp and patches it. LLAMA_DIR names a copy
# that is patched already.
set -eu
here=$(cd "$(dirname "$0")" && pwd); [ -f "$here/env.local.sh" ] && . "$here/env.local.sh"; src=${LLAMA_DIR:-$here/../build/llama.cpp}; to=$here/../app/src/arm64/jniLibs/arm64-v8a
img=ghcr.io/snapdragon-toolchain/arm64-android:v0.8@sha256:e39e5e9c0957550a92c0de756b7556d81196c7c7f7328ed80de252bfb4878adf
if [ ! -d "$src/.git" ]; then
  git init -q "$src"; git -C "$src" fetch -q --depth 1 https://github.com/ggml-org/llama.cpp.git 9835ebd03ce75497e8c6ab04397d1ef4a5c47ebe
  git -C "$src" checkout -q FETCH_HEAD; git -C "$src" apply "$here/llama-v73.patch"
  cp "$src/docs/backend/snapdragon/CMakeUserPresets.json" "$src/"
fi
src=$(cd "$src" && pwd); mkdir -p "$to"; exec 9>"$src/../build.lock"; flock 9 # One build at a time.
docker run --rm -u "$(id -u):$(id -g)" -v "$src":/workspace -w /workspace --platform linux/amd64 $img bash -c '
 [ -f build-app/CMakeCache.txt ] || cmake --preset arm64-android-snapdragon-release -B build-app -DLLAMA_BUILD_UI=OFF -DGGML_OPENCL=OFF -DBUILD_SHARED_LIBS=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF
 nice cmake --build build-app -j 8 --target llama-server htp-v73
 strip=$(find / -name llvm-strip -path "*linux-x86_64*" 2>/dev/null | head -1); "$strip" -o build-app/server.stripped build-app/bin/llama-server'
cp "$src/build-app/server.stripped" "$to/libsnapdragon.so"
cp "$src/build-app/ggml/src/ggml-hexagon/libggml-htp-v73.so" "$to/"
ls -la "$to/libsnapdragon.so" "$to/libggml-htp-v73.so"; readelf -d "$to/libsnapdragon.so" | grep NEEDED
