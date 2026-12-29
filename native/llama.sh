#!/bin/sh
# Build llama.cpp's server twice and put it where Gradle takes it from: once as one program with the part for the Hexagon NPU of some
# Snapdragons, and once for the CPU of any phone, with a part for every generation of Arm's processors, of which it takes the best when it
# starts. It needs Docker, and fetches llama.cpp and patches it. LLAMA_DIR names a copy that is patched already.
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
 some="-DLLAMA_BUILD_UI=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DGGML_OPENCL=OFF -DLLAMA_OPENSSL=OFF"
 [ -f build-app/CMakeCache.txt ] || cmake --preset arm64-android-snapdragon-release -B build-app $some -DBUILD_SHARED_LIBS=OFF
 [ -f build-cpu/CMakeCache.txt ] || cmake -G Ninja -B build-cpu -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31 -DCMAKE_BUILD_TYPE=Release $some \
   -DBUILD_SHARED_LIBS=ON -DGGML_BACKEND_DL=ON -DGGML_CPU_ALL_VARIANTS=ON -DGGML_CPU_KLEIDIAI=ON -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF
 nice cmake --build build-app -j 8 --target llama-server htp-v73
 nice cmake --build build-cpu -j 8 --target llama-server $(for a in 8.0_1 8.2_1 8.2_2 8.6_1 9.0_1 9.2_1 9.2_2; do echo ggml-cpu-android_armv$a; done)
 strip=$(find / -name llvm-strip -path "*linux-x86_64*" 2>/dev/null | head -1); "$strip" -o build-app/server.stripped build-app/bin/llama-server
 rm -rf build-cpu/app; mkdir build-cpu/app; for f in build-cpu/bin/*; do "$strip" -o "build-cpu/app/${f##*/}" "$f"; done'
cp "$src/build-app/server.stripped" "$to/libsnapdragon.so"
cp "$src/build-app/ggml/src/ggml-hexagon/libggml-htp-v73.so" "$to/"
# An APK only takes names that end in .so.
cp "$src"/build-cpu/app/lib*.so "$to/"; cp "$src/build-cpu/app/llama-server" "$to/libllama-run.so"
ls -la "$to"; readelf -d "$to/libsnapdragon.so" | grep NEEDED
