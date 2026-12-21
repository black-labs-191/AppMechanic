"""Explicit native-to-portable staging adapters; never execute project payloads."""
import json
from pathlib import Path
import zipfile
from .archive import ProjectFormatError, _safe_path, MAX_FILE
from .secure_archive import inspect_archive

def detect_format(path):
    path = Path(path)
    if path.is_dir():
        if (path / "base.apk").is_file() and (path / "project.json").is_file():
            return "android-vault"
        if (path / "AndroidManifest.xml").is_file() or (path / "app/src/main/AndroidManifest.xml").is_file():
            return "android-source"
        if (path / "project.json").is_file():
            return "windows-workspace"
        return "unknown-directory"
    if not path.is_file():
        raise FileNotFoundError(path)
    if not zipfile.is_zipfile(path):
        return "unknown-file"
    with zipfile.ZipFile(path) as z:
        names = [i.filename for i in z.infolist()]
        if "manifest.json" in names:
            inspect_archive(path)
            return "portable-v1"
        if names == ["project.json"]:
            return "windows-blueprint-zip"
    return "unknown-zip"

def read_windows_blueprint_archive(path, *, max_bytes=1024*1024):
    """Read legacy desktop ZIP as opaque JSON; native Blueprint validation is still required."""
    path = Path(path)
    if not path.is_file() or path.is_symlink() or path.stat().st_size > max_bytes:
        raise ProjectFormatError("Invalid desktop archive size or type")
    with zipfile.ZipFile(path) as z:
        infos = z.infolist()
        if len(infos) != 1 or infos[0].filename != "project.json" or infos[0].file_size > max_bytes:
            raise ProjectFormatError("Expected single desktop project.json")
        data = z.read(infos[0])
    if len(data) > max_bytes:
        raise ProjectFormatError("Expanded desktop project exceeds limit")
    try:
        obj = json.loads(data)
    except (ValueError, UnicodeError) as exc:
        raise ProjectFormatError("Invalid desktop JSON") from exc
    if not isinstance(obj, dict):
        raise ProjectFormatError("Desktop project must be an object")
    return obj

def native_inventory(root, allowlist):
    """Inventory only explicitly selected native files, without dereferencing links."""
    root = Path(root).resolve(strict=True)
    if not root.is_dir():
        raise ProjectFormatError("Native root must be a directory")
    result = []
    seen = set()
    for name in allowlist:
        name = _safe_path(name)
        path = root.joinpath(*name.split("/"))
        if name in seen or path.is_symlink() or not path.is_file() or not path.resolve().is_relative_to(root):
            raise ProjectFormatError("Unsafe or repeated native entry")
        if path.stat().st_size > MAX_FILE:
            raise ProjectFormatError("Native file exceeds portable limit")
        seen.add(name)
        result.append({"path": name, "bytes": path.stat().st_size})
    return sorted(result, key=lambda item: item["path"])
