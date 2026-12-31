"""Checks the table of speech packs in Langs.kt against the files themselves, without downloading them.

For every pack: it is in the repository's list at the revision that Models.kt uses, with the same size and SHA-256; the
unpacked size (the last bytes of the gzip) and the language codes (the header of the model) are the ones in the table; every
code has a name. About 3 MB travel.   python tools/packs.py
HF_BASE and HF_HEADER ("name: value") can point to a mirror of https://huggingface.co.
"""
import concurrent.futures, json, os, re, struct, sys, urllib.request, zlib
from pathlib import Path

SRC = Path(__file__).parent.parent / "app/src/main/java/com/sm/nevis"
BASE = os.environ.get("HF_BASE", "https://huggingface.co").rstrip("/")
HEAD = {"User-Agent": "Mozilla/5.0"} | dict([map(str.strip, os.environ["HF_HEADER"].split(":", 1))] if os.environ.get("HF_HEADER") else [])
kt = (SRC / "Langs.kt").read_text("utf-8")
REV = re.search(r"TinyASR/resolve/(\w+)/", (SRC / "Models.kt").read_text("utf-8"))[1]
rows = [r.split() for r in kt.split('PACKS = """')[1].split('"""')[0].strip().splitlines()]
names = "".join(re.findall(r'"([^"]*)"', kt.split("NAMES =")[1].split("val packs")[0])).split("|")
codes = {n.split(" ")[0].rstrip("!") for n in names}


def get(path, span=None):
    for turn in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(BASE + path, headers=HEAD | ({"Range": "bytes=" + span} if span else {})), timeout=40) as a:
                assert not span or a.status == 206
                return a.read()
        except Exception as e:
            if turn == 4: raise


def langs(b):
    at = 4
    def u32():
        nonlocal at; at += 4; return struct.unpack_from("<I", b, at - 4)[0]
    def word():
        nonlocal at; n = struct.unpack_from("<" + WIDE, b, at)[0]; at += struct.calcsize(WIDE) + n; return b[at - n:at].decode()
    for WIDE in "HBI":
        try:
            at = 4
            for _ in range(u32()): word(); u32()
            text = {}
            for _ in range(u32()): k = word(); text[k] = word()
            if "lang.0" in text: return [text[f"lang.{i}"] for i in range(99) if f"lang.{i}" in text]
        except (struct.error, UnicodeDecodeError): pass
    raise ValueError("header not read")


files = {f["path"]: f for f in json.loads(get(f"/api/models/TelegramMessenger/TinyASR/tree/{REV}/models?recursive=true&expand=true"))}


def check(row):
    name, wire, size, sha, mine = row
    path = f"models/{name}.tzf.gz"; f = files.get(path); bad = []
    if not f: return name, ["not in the repository"]
    if (f["size"], f["lfs"]["oid"]) != (int(wire), sha): bad.append("size or SHA-256")
    url = f"/TelegramMessenger/TinyASR/resolve/{REV}/{path}"
    if struct.unpack("<I", get(url, f"{int(wire) - 4}-{int(wire) - 1}"))[0] != int(size): bad.append("unpacked size")
    have = langs(zlib.decompressobj(31).decompress(get(url, "0-24575")))
    if extra := set(mine.split(",")) - set(have): bad.append(f"codes it does not have: {extra}")
    if extra := set(mine.split(",")) - codes: bad.append(f"codes without a name: {extra}")
    return name, bad


with concurrent.futures.ThreadPoolExecutor(5) as x: out = list(x.map(check, rows))
for name, bad in out:
    if bad: print(name, bad)
lost = codes - {c for r in rows for c in r[4].split(",")}
print(f"{len(rows)} packs, {len(codes)} choices, {sum(1 for _, b in out if b)} packs with a fault, names without a pack: {lost or 'none'}")
print("in the repository but not used:", sorted(set(p[7:-7] for p in files if p.endswith(".tzf.gz")) - {r[0] for r in rows}))
sys.exit(any(b for _, b in out) or bool(lost))
