"""Collect the source of everything in the APK that is under a GPL, with the recipes it was built with: the packages of the Linux system
from Alpine, and proot and libtalloc from Termux. It goes with every release that has an APK.   python3 tools/sources.py   writes
build/gpl-sources.tar. Run linux/build.sh first."""
import hashlib
import io
import re
import subprocess
import tarfile
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

R = Path(__file__).resolve().parent.parent
TO = R / "build" / "gpl-sources"
APORTS = "https://gitlab.alpinelinux.org/alpine/aports/-/archive/{0}/aports.tar.gz?path={1}/{2}"
DIST = "https://distfiles.alpinelinux.org/distfiles/v3.25/"
TERMUX = "a54002b513f0"  # The commit of termux-packages with the versions in tools/setup.sh.


def get(url):
    for again in (True, True, False):
        try:
            return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "curl/8"}), timeout=120).read()
        except Exception:
            if not again:
                raise


def unpack(data, to):
    """The files below the first folder with a recipe in it."""
    with tarfile.open(fileobj=io.BytesIO(data)) as t:
        for m in t.getmembers():
            if m.isfile() and ".." not in m.name:
                f = to / Path(m.name).name if m.name.count("/") <= 3 else to / "/".join(m.name.split("/")[3:])
                f.parent.mkdir(parents=True, exist_ok=True)
                f.write_bytes(t.extractfile(m).read())


def alpine(origin, commit):
    to = TO / "alpine" / origin
    for repository in ("main", "community"):
        try:
            unpack(get(APORTS.format(commit, repository, origin)), to)
        except urllib.error.HTTPError:
            continue
        if (to / "APKBUILD").exists():
            break
    sums = re.search(r'sha512sums="\n?(.*?)"', (to / "APKBUILD").read_text(), re.S)
    for line in (sums[1] if sums else "").splitlines():
        if len(line.split()) != 2:
            continue
        want, name = line.split()
        if not (to / name).exists():
            (to / name).write_bytes(get(DIST + name))
        assert hashlib.sha512((to / name).read_bytes()).hexdigest() == want, (origin, name)
    return origin


def termux(name):
    to = TO / "termux" / name
    listing = get(f"https://api.github.com/repos/termux/termux-packages/contents/packages/{name}?ref={TERMUX}")
    for url in re.findall(r'"download_url":\s*"([^"]+)"', listing.decode()):
        to.mkdir(parents=True, exist_ok=True)
        (to / url.split("?")[0].rsplit("/", 1)[1]).write_bytes(get(url))
    text = (to / "build.sh").read_text()
    env = subprocess.run(["bash", "-c", text.split("\ntermux_")[0] + '\necho "$TERMUX_PKG_SRCURL $TERMUX_PKG_SHA256 $TERMUX_PKG_VERSION"'], capture_output=True, text=True).stdout.split()
    data = get(env[0])
    assert hashlib.sha256(data).hexdigest() == env[1], name
    (to / env[0].rsplit("/", 1)[1]).write_bytes(data)
    return f"{name} {env[2]}"


if __name__ == "__main__":
    for where in ("./lib", "./usr/lib"):
        raw = subprocess.run(["tar", "-xzOf", R / "build/linux/arm64.tgz", f"{where}/apk/db/installed"], capture_output=True).stdout
        if raw:
            break
    some = set()
    for block in raw.decode().split("\n\n"):
        d = {line[0]: line[2:] for line in block.splitlines() if len(line) > 2 and line[1] == ":"}
        if "GPL" in d.get("L", ""):
            some.add((d["o"], d["c"]))
    with ThreadPoolExecutor(6) as pool:
        done = list(pool.map(lambda x: alpine(*x), sorted(some))) + list(pool.map(termux, ("proot", "libtalloc")))
    subprocess.run(["tar", "-cf", R / "build/gpl-sources.tar", "-C", TO.parent, TO.name], check=True)
    print(len(done), "sources:", ", ".join(done), f"{(R / 'build/gpl-sources.tar').stat().st_size / 1e6:.0f} MB")
