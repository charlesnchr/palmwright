"""Write THIRD_PARTY.md: what the app contains that others made, with licences and where the source is.   python3 tools/notices.py

The packages of the Linux system come from its own list, so run linux/build.sh first."""
import subprocess
from pathlib import Path

R = Path(__file__).resolve().parent.parent
raw = subprocess.run(["tar", "-xzOf", R / "build/linux/arm64.tgz", "./lib/apk/db/installed"], capture_output=True)
if not raw.stdout:
    raw = subprocess.run(["tar", "-xzOf", R / "build/linux/arm64.tgz", "./usr/lib/apk/db/installed"], capture_output=True, check=True)
packages = []
for block in raw.stdout.decode().split("\n\n"):
    d = {l[0]: l[2:] for l in block.splitlines() if len(l) > 2 and l[1] == ":"}
    if "P" in d:
        packages.append((d["P"], d["V"], d.get("L", "?"), d.get("c", "")[:40], d.get("o", d["P"])))

PARTS = [
    ("opencode 2.6.7", "MIT", "https://github.com/anomalyco/opencode at e78283a, without its native add-ons, see server/build.ts"),
    ("Bun 1.4.4", "MIT, and LGPL-2 for JavaScriptCore inside it", "https://github.com/oven-sh/bun, unchanged Android builds"),
    ("proot 5.1.107.106", "GPL-2.0-or-later", "https://github.com/termux/proot, Termux's build. native/build.sh only changes where it looks for its libraries"),
    ("libtalloc 2.6.0", "LGPL-3.0-or-later", "https://talloc.samba.org, Termux's build, patched in the same way"),
    ("libandroid-shmem 0.7", "BSD-3-Clause", "https://github.com/termux/libandroid-shmem, Termux's build"),
    ("Termux terminal-view and terminal-emulator 0.118.3", "Apache-2.0", "https://github.com/termux/termux-app"),
    ("MediaTek NPU Engine at 91b11e3", "MIT", "https://github.com/charlesnchr/mediatek-npu-engine, npu/chat.cpp, see native/dimensity.sh"),
    ("llama.cpp at 9835ebd", "MIT", "https://github.com/ggml-org/llama.cpp with native/llama-v73.patch, and what its folder vendor/ holds"),
    ("KleidiAI 1.32.0", "Apache-2.0 AND BSD-3-Clause", "https://github.com/ARM-software/kleidiai, inside the CPU part of llama.cpp"),
    ("Qwen3.5's chat format", "Apache-2.0", "https://huggingface.co/Qwen/Qwen3.5-4B, with one condition taken out, see server/qwen3.5.jinja"),
    ("Qwen4's word list", "Apache-2.0", "https://huggingface.co/Qwen/Qwen4-35B-A3B, tiktoken.model in another form, see server/words.py"),
    ("Jetpack Compose, AndroidX, Kotlin, OkHttp", "Apache-2.0", "https://developer.android.com, https://kotlinlang.org, https://github.com/square/okhttp"),
    ("commonmark-java", "BSD-2-Clause", "https://github.com/commonmark/commonmark-java"),
    ("RaTeX 0.1.16, made after KaTeX", "MIT", "https://github.com/erweixin/RaTeX, unchanged, draws the formulas"),
    ("KaTeX's fonts", "OFL-1.1", "https://github.com/KaTeX/katex-fonts, unchanged, licences/katex-fonts.txt"),
    ("DM Sans, JetBrains Mono", "OFL-1.1", "licences/dm-sans.txt, licences/jetbrains-mono.txt"),
    ("Lucide icons", "ISC", "licences/lucide.txt"),
]
out = ["# What others made", "", "Palmwright's own code is under the MIT licence in `LICENSE`. An APK also contains the following. proot and the programs of the Linux system run as programs of their own.", "",
       "| Part | Licence | Source |", "| --- | --- | --- |", *(f"| {a} | {b} | {c} |" for a, b, c in PARTS), "",
       "The look follows [T3 Code](https://github.com/pingdotgg/t3code) (MIT). opencode, Bun, Qwen, MediaTek, Snapdragon and the other names belong to their owners, and none of them made or endorses this app.", "",
       "## The Linux system", "",
       f"Alpine Linux 3.25 with {len(packages)} packages, unchanged apart from deleted manuals and test suites. Alpine keeps the source and build recipe of each at `https://gitlab.alpinelinux.org/alpine/aports`, at the commit in the last column. Whoever hands out an APK also has to offer the source of the GPL parts. `tools/sources.py` collects it, with proot and libtalloc, and every release has it as `gpl-sources.tar`.", "",
       "| Package | Version | Licence | Commit |", "| --- | --- | --- | --- |", *(f"| {p} | {v} | {l} | {c[:12]} |" for p, v, l, c, _ in sorted(packages)), ""]
(R / "THIRD_PARTY.md").write_text("\n".join(out))
print(len(packages), "packages,", sum("GPL" in p[2] for p in packages), "under a GPL")
