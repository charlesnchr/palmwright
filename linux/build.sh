#!/bin/sh
# Make the small Linux system in which the agent's commands run, for both kinds of processor.
#   linux/build.sh            writes build/linux/{arm64,x64}.tgz
set -eu
out=$(cd "$(dirname "$0")/.." && pwd)/build/linux; mkdir -p "$out"
docker run --rm -v "$out:/out" alpine:3.25 sh -euc '
packages="alpine-baselayout alpine-keys apk-tools busybox busybox-binsh musl-utils libc-utils ca-certificates-bundle bash coreutils findutils grep sed gawk diffutils patch less file tar gzip unzip xz zip git openssh-client-default curl jq ripgrep libstdc++ libgcc make nano tree python3 py3-pip nodejs npm"
repo=https://dl-cdn.alpinelinux.org/alpine/v3.25
one() { arch=$1 name=$2 scripts=$3
  mkdir -p /r/$name/etc/apk; printf "%s/main\n%s/community\n" $repo $repo > /r/$name/etc/apk/repositories
  mkdir -p /r/$name/etc/apk/keys; cp /usr/share/apk/keys/$arch/* /r/$name/etc/apk/keys/
  apk add -q --no-cache --no-progress --arch $arch --root /r/$name --initdb $scripts -X $repo/main -X $repo/community $packages; }
one x86_64 x64 "" & a=$!; one aarch64 arm64 --no-scripts & b=$!; wait $a; wait $b
# The links to busybox come from a script that cannot run for the other processor. They are the same.
cd /r/x64; find bin sbin usr/bin usr/sbin -type l | while read l; do case $(readlink $l) in *busybox|*coreutils) [ -e /r/arm64/$l ] || [ -L /r/arm64/$l ] || { mkdir -p /r/arm64/$(dirname $l); cp -P $l /r/arm64/$l; };; esac; done
for n in x64 arm64; do cd /r/$n
  rm -rf usr/share/man usr/share/doc var/cache/apk/* usr/lib/python3*/test usr/lib/python3*/idlelib usr/lib/python3*/turtledemo usr/lib/python3*/ensurepip usr/lib/node_modules/npm/man usr/lib/node_modules/npm/docs
  find usr/lib -name __pycache__ -type d -prune -exec rm -rf {} +
  printf "root:x:0:0:root:/root:/bin/bash\n" > etc/passwd; printf "root:x:0:\n" > etc/group
  printf "nameserver 1.1.1.1\nnameserver 8.8.8.8\n" > etc/resolv.conf; printf "127.0.0.1 localhost\n::1 localhost\n" > etc/hosts; echo palmwright > etc/hostname
  printf "export PS1='\''\\\\[\\\\e[38;5;75m\\\\]\\\\w\\\\[\\\\e[0m\\\\] \\\\$ '\''\nalias ls=\"ls --color=auto\" ll=\"ls -l\"\n" > root/.bashrc; echo ". ~/.bashrc" > root/.bash_profile; printf "[init]\n\tdefaultBranch = main\n[safe]\n\tdirectory = *\n[user]\n\tname = Palmwright\n\temail = palmwright@localhost\n" > root/.gitconfig
  ln -sf python3 usr/bin/python; mkdir -p root tmp proc sys dev; du -sh . ; tar -cf - . | gzip -9 > /out/$n.tgz
done; chown '"$(id -u):$(id -g)"' /out/*.tgz'
ls -la "$out"
