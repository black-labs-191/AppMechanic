"""Bounded APK ingestion; never extracts untrusted entries by default."""
from pathlib import Path
import hashlib
import re
import zipfile

MAX_APK = 512 * 1024 * 1024
MAX_UNPACKED = 1024 * 1024 * 1024
DEX = re.compile(r"classes(?:[2-9][0-9]*)?\.dex\Z")

class ApkError(ValueError):
    pass

def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()

def validate(path):
    path = Path(path)
    if not path.is_file() or not 0 < path.stat().st_size <= MAX_APK:
        raise ApkError("APK missing, empty, or exceeds 512 MiB")
    try:
        with zipfile.ZipFile(path) as archive:
            entries = archive.infolist()
            if len(entries) > 100000:
                raise ApkError("Too many APK entries")
            names = set()
            unpacked = 0
            dex = []
            for entry in entries:
                name = entry.filename
                parts = name.split("/")
                if (not name or name.startswith("/") or "\\" in name or
                    any(p in ("", ".", "..") for p in parts if not (entry.is_dir() and p == parts[-1])) or
                    any(ord(c) < 32 for c in name) or name in names):
                    raise ApkError("Unsafe or duplicate archive entry")
                names.add(name)
                if (entry.external_attr >> 16) & 0o170000 == 0o120000:
                    raise ApkError("Symbolic link in archive")
                if entry.flag_bits & 1:
                    raise ApkError("Encrypted archive entry")
                unpacked += entry.file_size
                if unpacked > MAX_UNPACKED or entry.file_size > MAX_APK:
                    raise ApkError("Uncompressed archive exceeds limits")
                if DEX.fullmatch(name):
                    dex.append(name)
            if "AndroidManifest.xml" not in names or not dex:
                raise ApkError("Missing AndroidManifest.xml or classes.dex")
            if "classes.dex" not in dex:
                raise ApkError("Primary DEX missing")
            bad = archive.testzip()
            if bad:
                raise ApkError("Corrupt entry: " + bad)
            return {"sha256": sha256(path), "bytes": path.stat().st_size,
                    "entries": len(entries), "unpackedBytes": unpacked,
                    "dexFiles": sorted(dex, key=lambda n: (len(n), n)),
                    "resources": sum(n.startswith("res/") for n in names),
                    "assets": sum(n.startswith("assets/") for n in names),
                    "nativeLibraries": sorted(n for n in names if n.startswith("lib/") and n.endswith(".so"))}
    except (zipfile.BadZipFile, EOFError) as exc:
        raise ApkError("Invalid APK ZIP structure") from exc
