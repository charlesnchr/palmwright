# What others made

Palmwright's own code is under the MIT licence in `LICENSE`. An APK also contains the following. proot and the programs of the Linux system run as programs of their own.

| Part | Licence | Source |
| --- | --- | --- |
| opencode 2.6.7 | MIT | https://github.com/anomalyco/opencode at e78283a, without its native add-ons, see server/build.ts |
| Bun 1.4.4 | MIT, and LGPL-2 for JavaScriptCore inside it | https://github.com/oven-sh/bun, unchanged Android builds |
| proot 5.1.107.106 | GPL-2.0-or-later | https://github.com/termux/proot, Termux's build. native/build.sh only changes where it looks for its libraries |
| libtalloc 2.6.0 | LGPL-3.0-or-later | https://talloc.samba.org, Termux's build, patched in the same way |
| libandroid-shmem 0.7 | BSD-3-Clause | https://github.com/termux/libandroid-shmem, Termux's build |
| Termux terminal-view and terminal-emulator 0.118.3 | Apache-2.0 | https://github.com/termux/termux-app |
| MediaTek NPU Engine at 91b11e3 | MIT | https://github.com/charlesnchr/mediatek-npu-engine, npu/chat.cpp, see native/dimensity.sh |
| llama.cpp at 9835ebd | MIT | https://github.com/ggml-org/llama.cpp with native/llama-v73.patch, and what its folder vendor/ holds |
| KleidiAI 1.32.0 | Apache-2.0 AND BSD-3-Clause | https://github.com/ARM-software/kleidiai, inside the CPU part of llama.cpp |
| Qwen3.5's chat format | Apache-2.0 | https://huggingface.co/Qwen/Qwen3.5-4B, with one condition taken out, see server/qwen3.5.jinja |
| Qwen4's word list | Apache-2.0 | https://huggingface.co/Qwen/Qwen4-35B-A3B, tiktoken.model in another form, see server/words.py |
| Jetpack Compose, AndroidX, Kotlin, OkHttp | Apache-2.0 | https://developer.android.com, https://kotlinlang.org, https://github.com/square/okhttp |
| commonmark-java | BSD-2-Clause | https://github.com/commonmark/commonmark-java |
| RaTeX 0.1.16, made after KaTeX | MIT | https://github.com/erweixin/RaTeX, unchanged, draws the formulas |
| KaTeX's fonts | OFL-1.1 | https://github.com/KaTeX/katex-fonts, unchanged, licences/katex-fonts.txt |
| DM Sans, JetBrains Mono | OFL-1.1 | licences/dm-sans.txt, licences/jetbrains-mono.txt |
| Lucide icons | ISC | licences/lucide.txt |

The look follows [T3 Code](https://github.com/pingdotgg/t3code) (MIT). opencode, Bun, Qwen, MediaTek, Snapdragon and the other names belong to their owners, and none of them made or endorses this app.

## The Linux system

Alpine Linux 3.25 with 88 packages, unchanged apart from deleted manuals and test suites. Alpine keeps the source and build recipe of each at `https://gitlab.alpinelinux.org/alpine/aports`, at the commit in the last column. Whoever hands out an APK also has to offer the source of the GPL parts. `tools/sources.py` collects it, with proot and libtalloc, and every release has it as `gpl-sources.tar`.

| Package | Version | Licence | Commit |
| --- | --- | --- | --- |
| acl-libs | 2.3.2-r1 | LGPL-2.1-or-later AND GPL-2.0-or-later | 8bac74716d06 |
| ada-libs | 4.1.1-r0 | ( Apache-2.0 OR MIT ) AND CC0-1.0 | 77a44f380641 |
| alpine-baselayout | 3.8.0-r0 | GPL-2.0-only | 5b1304f9d08f |
| alpine-baselayout-data | 3.8.0-r0 | GPL-2.0-only | 5b1304f9d08f |
| alpine-keys | 2.6-r0 | MIT | b9f23becced4 |
| apk-tools | 3.0.15-r0 | GPL-2.0-only | 1ab06b81452f |
| bash | 5.3.9-r2 | GPL-3.0-or-later | 052899da729d |
| brotli-libs | 1.2.1-r0 | MIT | e3aa9d35acbc |
| busybox | 1.38.0-r13 | GPL-2.0-only | 4d62dac8d4f4 |
| busybox-binsh | 1.38.0-r13 | GPL-2.0-only | 4d62dac8d4f4 |
| c-ares | 1.34.9-r0 | MIT | 863067b6a039 |
| ca-certificates | 20261020-r0 | MPL-2.0 AND MIT | 1c5642bff0a8 |
| ca-certificates-bundle | 20261020-r0 | MPL-2.0 AND MIT | 1c5642bff0a8 |
| coreutils | 9.11-r3 | GPL-3.0-or-later | 82170bb6a1bb |
| coreutils-env | 9.11-r3 | GPL-3.0-or-later | 82170bb6a1bb |
| coreutils-fmt | 9.11-r3 | GPL-3.0-or-later | 82170bb6a1bb |
| coreutils-sha512sum | 9.11-r3 | GPL-3.0-or-later | 82170bb6a1bb |
| curl | 8.24.0-r0 | curl | 12256f18f979 |
| diffutils | 3.12-r0 | GPL-3.0-or-later | 75d3777e6a0e |
| file | 5.48-r0 | BSD-2-Clause | 34a8c4327460 |
| findutils | 4.11.0-r2 | GPL-3.0-or-later | 8e6e18f4a505 |
| gawk | 5.3.2-r2 | GPL-3.0-or-later | 730f2f5bdc97 |
| git | 2.56.1-r0 | GPL-2.0-only | f2a107417b57 |
| git-init-template | 2.56.1-r0 | GPL-2.0-only | f2a107417b57 |
| grep | 3.12-r0 | GPL-3.0-or-later | 4cbb86a7e576 |
| gzip | 1.15-r0 | GPL-3.0-or-later | 33c49c8bf542 |
| hdrhistogram-c | 0.12.1-r0 | BSD-2-Clause | c10cb478eb9b |
| icu-data-en | 78.3-r0 | ICU | 272562d96b1c |
| icu-libs | 78.3-r0 | ICU | 272562d96b1c |
| jq | 1.8.2-r0 | MIT | 62e45d02acc0 |
| less | 710-r0 | GPL-3.0-or-later OR BSD-2-Clause | d1f50baf95a5 |
| libapk | 3.0.15-r0 | GPL-2.0-only | 1ab06b81452f |
| libattr | 2.5.2-r2 | LGPL-2.1-or-later | 40760f1909b6 |
| libbz2 | 1.0.8-r6 | bzip2-1.0.6 | 33283848034c |
| libcrypto3 | 3.5.10-r0 | Apache-2.0 | 50ad5d792191 |
| libcurl | 8.24.0-r0 | curl | 12256f18f979 |
| libedit | 20260512.3.1-r0 | BSD-3-Clause | 64eafb25d375 |
| libexpat | 2.11.0-r0 | MIT | 17a850105cb6 |
| libffi | 3.8.3-r0 | MIT | d99c3fd8c7f7 |
| libgcc | 15.2.0-r9 | GPL-2.0-or-later AND LGPL-2.1-or-later | 21530a8b7b00 |
| libidn2 | 2.3.8-r0 | GPL-2.0-or-later OR LGPL-3.0-or-later | 8240e09aa2fd |
| libmagic | 5.48-r0 | BSD-2-Clause | 34a8c4327460 |
| libncursesw | 6.6_p20261114-r0 | X11 | ab3642382454 |
| libpanelw | 6.6_p20261114-r0 | X11 | ab3642382454 |
| libpsl | 0.21.5-r3 | MIT | 6bd45b53fb31 |
| libssl3 | 3.5.10-r0 | Apache-2.0 | 50ad5d792191 |
| libstdc++ | 15.2.0-r9 | GPL-2.0-or-later AND LGPL-2.1-or-later | 21530a8b7b00 |
| libunistring | 1.4.2-r0 | GPL-2.0-or-later OR LGPL-3.0-or-later | 30d9f1934038 |
| llhttp | 9.4.4-r0 | MIT | f8ea0625b480 |
| make | 4.4.1-r4 | GPL-3.0-or-later | 9368161bd37f |
| mpdecimal | 4.0.1-r0 | BSD-2-Clause | c0519b85456e |
| musl | 1.2.6-r7 | MIT | 68e3a21a1aa6 |
| musl-utils | 1.2.6-r7 | MIT AND BSD-2-Clause AND GPL-2.0-or-later | 68e3a21a1aa6 |
| nano | 9.4-r0 | GPL-3.0-or-later | 794c9966b2cf |
| ncurses-terminfo-base | 6.6_p20261114-r0 | X11 | ab3642382454 |
| nghttp2-libs | 1.71.0-r0 | MIT | f1de02360edd |
| nodejs | 26.15.1-r0 | MIT | 742eac3052e0 |
| npm | 12.2.3-r0 | Artistic-2.0 | 1f81e150c97e |
| oniguruma | 6.9.10-r0 | BSD-2-Clause | 31082e89063d |
| openssh-client-common | 10.6_p2-r0 | SSH-OpenSSH | d482fb5012fb |
| openssh-client-default | 10.6_p2-r0 | SSH-OpenSSH | d482fb5012fb |
| openssh-keygen | 10.6_p2-r0 | SSH-OpenSSH | d482fb5012fb |
| patch | 2.8.1-r0 | GPL-3.0-or-later | ae244ce2afde |
| pcre2 | 10.49-r0 | BSD-3-Clause | da48785f59e5 |
| py3-pip | 26.2.1-r1 | MIT | f9fb1b13f5dc |
| py3-pip-pyc | 26.2.1-r1 | MIT | f9fb1b13f5dc |
| pyc | 3.14.11-r0 | PSF-2.0 | 30e4c1c62605 |
| python3 | 3.14.11-r0 | PSF-2.0 | 30e4c1c62605 |
| python3-pyc | 3.14.11-r0 | PSF-2.0 | 30e4c1c62605 |
| python3-pycache-pyc0 | 3.14.11-r0 | PSF-2.0 | 30e4c1c62605 |
| readline | 8.3.3-r1 | GPL-3.0-or-later | a854c03acdac |
| ripgrep | 16.0.0-r0 | MIT OR Unlicense | 9f21758db612 |
| scanelf | 1.3.11-r0 | GPL-2.0-only | b52be3442ea6 |
| sed | 4.10-r0 | GPL-3.0-or-later | b1d5c5891f86 |
| simdjson | 5.2.0-r0 | Apache-2.0 OR MIT | b7fade88b70c |
| simdutf | 9.4.0-r0 | Apache-2.0 OR MIT | 0d437aedc7bf |
| skalibs-libs | 2.16.0.0-r0 | ISC | b37afefa12a6 |
| sqlite-libs | 3.54.1-r1 | blessing | d646efc0e3ce |
| ssl_client | 1.38.0-r13 | GPL-2.0-only | 4d62dac8d4f4 |
| tar | 1.35-r5 | GPL-3.0-or-later | a9e2a2dc46f3 |
| tree | 2.3.2-r0 | GPL-2.0-or-later | 429bf8299b27 |
| unzip | 6.0-r16 | custom | b7410ac718d5 |
| utmps-libs | 0.1.3.4-r1 | ISC | 70e2e5769c11 |
| xz | 5.8.5-r0 | GPL-2.0-or-later AND 0BSD AND Public-Domain AND LGPL-2.1-or-later | 9d880e4d52b4 |
| xz-libs | 5.8.5-r0 | GPL-2.0-or-later AND 0BSD AND Public-Domain AND LGPL-2.1-or-later | 9d880e4d52b4 |
| zip | 3.0-r13 | Info-ZIP | 14226268fa7d |
| zlib | 1.4-r0 | Zlib | b2950bb0ed4b |
| zstd-libs | 1.6.0-r1 | BSD-3-Clause OR GPL-2.0-or-later | feb6f46f38c5 |
