"""List the pieces of a model that consists of many files, for run/Shelf.kt: which bytes to fetch, and the SHA-256 of each piece. What
lies between them is empty, stays a hole on the phone and takes no room there.   python3 tools/pieces.py FOLDER > models/qwen4.txt

F NAME SIZE begins a file, and the lines below it are FIRST LENGTH SHA256."""
import hashlib
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

PAGE, GAP, MOST = 4096, 32, 32 << 20  # Shorter runs of empty pages than GAP are fetched too.


def pieces(f):
    out, size, at, run, empty = [f"F {f.name} {f.stat().st_size}"], f.stat().st_size, 0, None, 0
    zero = bytes(PAGE)

    def close(end):
        nonlocal run
        if run:
            out.append(f"{run[0]} {end - run[0]} {hashlib.sha256(b''.join(run[1])).hexdigest()}")
        run = None

    with f.open("rb") as g:
        full = -1  # Behind the last page that is not empty.
        while page := g.read(PAGE):
            if page == zero[: len(page)]:
                empty += 1
                if run:
                    run[1].append(page)
                    if empty > GAP:
                        run = (run[0], run[1][:-empty])
                        close(full)
            else:
                empty, full = 0, at + len(page)
                run = run or (at, [])
                run[1].append(page)
            at += len(page)
            if run and at - run[0] >= MOST:
                run = (run[0], run[1][: len(run[1]) - empty])
                close(full)
                empty = 0
        if run:
            run = (run[0], run[1][: len(run[1]) - empty])
            close(full)
    return out


folder = Path(sys.argv[1])
# A network that has a program is never loaded, see mediatek-npu-engine's npu/steps.py.
files = [f for f in sorted(folder.iterdir()) if f.suffix != ".net" or not f.with_suffix(".program").exists()]
with ThreadPoolExecutor(4) as pool:
    lines = [line for part in pool.map(pieces, files) for line in part]
print("\n".join(lines))
some = [int(line.split()[1]) for line in lines if line[0] != "F"]
print(f"{len(files)} files, {len(some)} pieces, {sum(some):,} bytes", file=sys.stderr)
