#!/bin/sh
# Compile the native parts and put them, with proot and the server, where Gradle takes them from. NDK is the root of an Android NDK.
set -eu
here=$(cd "$(dirname "$0")" && pwd); [ -f "$here/env.local.sh" ] && . "$here/env.local.sh"; build=$here/../build; mkdir -p "$here/../app/src/main/assets"; bin=${NDK:?Set NDK to the root of an Android NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin
for a in arm64:aarch64:arm64-v8a x64:x86_64:x86_64; do
  IFS=: read -r name cpu abi <<X
$a
X
  to=$here/../app/src/$name/jniLibs/$abi; mkdir -p "$to"
  "$bin/$cpu-linux-android30-clang" -O2 -Wall -fPIE -pie -o "$to/libenter.so" "$here/enter.c"
  from=$build/termux/$cpu/data/data/com.termux/files/usr
  # An APK only takes names that end in .so, and the libraries must be found beside the program.
  for f in bin/proot:libproot.so lib/libtalloc.so.2.6.0:libtalloc_2.so lib/libandroid-shmem.so:libandroid-shmem.so libexec/proot/loader:libloader.so; do
    LC_ALL=C sed -e 's/libtalloc\.so\.2/libtalloc_2.so/g' -e 's#/data/data/com.termux/files/usr/lib\x00#$ORIGIN\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00#g' "$from/${f%%:*}" > "$to/${f##*:}"
  done
  [ -f "$build/server/$name/opencode" ] && cp "$build/server/$name/opencode" "$to/libopencode.so"
  mkdir -p "$here/../app/src/$name/assets"; cp "$build/linux/$name.tgz" "$here/../app/src/$name/assets/linux.tgz"
  ls -la "$to"
done
cp "$build/words.bin" "$here/../models/qwen4.txt" "$here/../server/qwen3.5.jinja" "$here/../server/plugins/pocket.ts" "$here/../app/src/main/assets/"
"$bin/llvm-readelf" -d "$here/../app/src/arm64/jniLibs/arm64-v8a/libproot.so" | grep -E 'NEEDED|RUNPATH'
