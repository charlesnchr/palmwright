#!/bin/sh
# Fetch what the build needs and git does not hold: opencode's source, Bun for Android, proot from Termux and Qwen4's word list.
# Everything is pinned and checked. It needs git, curl, unzip, dpkg-deb, python3 and Bun 1.4.4.   tools/setup.sh
set -eu
cd "$(dirname "$0")/.."; mkdir -p build/bun build/termux build/test ref
OPENCODE=e78283a2217c8c7501c5b45a4687ab1781f8e8c2 BUN=1.4.4 MODEL=https://huggingface.co/Qwen/Qwen4-35B-A3B/resolve/main
get() { # URL FILE SHA256
  [ -f "$2" ] && echo "$3  $2" | sha256sum -c --quiet 2>/dev/null && return
  curl -fL --retry 3 -sS -o "$2.part" "$1"; echo "$3  $2.part" | sha256sum -c --quiet; mv "$2.part" "$2"; echo "fetched $2"
}
[ "$(bun --version)" = $BUN ] || echo "Bun is $(bun --version) here. opencode expects $BUN."

if [ ! -d ref/opencode/.git ]; then
  git init -q ref/opencode; git -C ref/opencode remote add origin https://github.com/anomalyco/opencode.git
  git -C ref/opencode fetch -q --depth 1 origin $OPENCODE; git -C ref/opencode checkout -q FETCH_HEAD
fi
[ -d ref/opencode/node_modules ] || (cd ref/opencode && bun install --frozen-lockfile)
ln -sfn ../ref/opencode/packages/cli/node_modules server/node_modules

while read -r name sum; do
  get "https://github.com/oven-sh/bun/releases/download/bun-v$BUN/$name.zip" "build/bun/$name.zip" "$sum"
  [ -x "build/bun/$name/bun" ] || unzip -qo "build/bun/$name.zip" -d build/bun
done <<X
bun-linux-aarch64-android d72e42c60e895ccbc16144bb1e0e0ad7ee384841c35b5501a7ec28b4d6d759c9
bun-linux-x64-android-baseline a7ee2956033938c14a7fc10ce7cc0c755acd688340c2a218adc75ff6ca767ded
X

# Termux deletes old versions. If one is gone, take the new one's name and sum from its package list and try the app.
while read -r cpu path sum; do
  deb=build/termux/$(basename "$path" | cut -d_ -f1).$cpu.deb
  get "https://packages.termux.dev/apt/termux-main/$path" "$deb" "$sum"; mkdir -p "build/termux/$cpu"; dpkg-deb -x "$deb" "build/termux/$cpu"
done <<X
aarch64 pool/main/p/proot/proot_5.1.107.106_aarch64.deb 0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa
aarch64 pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb 9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d
aarch64 pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb 0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6
x86_64 pool/main/p/proot/proot_5.1.107.106_x86_64.deb e7d830fac451b3af5de9b86fb1aa593d6b63cd3c31794b794342f80347e60dfc
x86_64 pool/main/libt/libtalloc/libtalloc_2.6.0_x86_64.deb 55769ac31bb6ff4ac4ef3df9e12d4d78a48ac788047d3b45581bdcf577c93fff
x86_64 pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_x86_64.deb ffa9e4c87467b158b148d0ff92dda796aa038276c2075af3269cdcdb06f25797
X

[ -f build/words.bin ] || { curl -fL --retry 3 -sS -o build/tiktoken.model "$MODEL/tiktoken.model"; python3 server/words.py build/tiktoken.model build/words.bin; }
echo "Ready. Next: linux/build.sh, server/build.ts, native/build.sh, see README.md"
