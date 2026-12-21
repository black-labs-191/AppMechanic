"""Portable, bounded AppMechanic project snapshots (format 1).

No APK execution, build, signing, or project scripts are performed.
All imports are staged and validated before replacing a destination.
"""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import shutil
import tempfile
import zipfile

FORMAT = "appmechanic.project"
VERSION = 1
MAX_FILES = 4096
MAX_FILE = 128 * 1024 * 1024
MAX_TOTAL = 512 * 1024 * 1024
MAX_MANIFEST = 2 * 1024 * 1024


class ProjectFormatError(ValueError):
    pass


def _hash(data):
    return hashlib.sha256(data).hexdigest()


def _canonical(obj):
    return json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def _safe_path(name):
    if not isinstance(name, str) or not name or "\\" in name or "\x00" in name:
        raise ProjectFormatError("Invalid entry path")
    path = PurePosixPath(name)
    if path.is_absolute() or any(part in ("", ".", "..") for part in name.split("/")) or ":" in name:
        raise ProjectFormatError("Unsafe entry path")
    if name == "manifest.json" or name.startswith("."):
        raise ProjectFormatError("Reserved entry path")
    return name


def _files(source):
    source = Path(source).resolve(strict=True)
    if not source.is_dir():
        raise ProjectFormatError("Project must be a directory")
    entries = []
    total = 0
    for root, dirs, files in os.walk(source, followlinks=False):
        for name in dirs + files:
            path = Path(root, name)
            if path.is_symlink():
                raise ProjectFormatError("Symlinks are unsupported")
        for name in files:
            path = Path(root, name)
            if not path.is_file():
                raise ProjectFormatError("Special files are unsupported")
            rel = _safe_path(path.relative_to(source).as_posix())
            size = path.stat().st_size
            total += size
            if size > MAX_FILE or total > MAX_TOTAL or len(entries) >= MAX_FILES:
                raise ProjectFormatError("Project exceeds size or entry limits")
            entries.append((rel, path, size))
    return sorted(entries)


def export_project(source, destination, project_id, revision=0):
    """Create an independently verifiable archive without modifying the source."""
    if not isinstance(project_id, str) or not project_id or len(project_id) > 128:
        raise ProjectFormatError("Invalid project identifier")
    if type(revision) is not int or revision < 0:
        raise ProjectFormatError("Invalid revision")
    destination = Path(destination)
    entries = _files(source)
    manifest = {"format": FORMAT, "version": VERSION, "project_id": project_id,
                "revision": revision, "files": []}
    destination.parent.mkdir(parents=True, exist_ok=True)
    fd, temp = tempfile.mkstemp(prefix=".appmechanic-", suffix=".tmp", dir=destination.parent)
    os.close(fd)
    try:
        with zipfile.ZipFile(temp, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
            for name, path, size in entries:
                with path.open("rb") as stream:
                    data = stream.read(MAX_FILE + 1)
                if len(data) != size:
                    raise ProjectFormatError("Source changed during export")
                manifest["files"].append({"path": name, "size": size, "sha256": _hash(data)})
                archive.writestr("files/" + name, data)
            encoded = _canonical(manifest)
            if len(encoded) > MAX_MANIFEST:
                raise ProjectFormatError("Manifest too large")
            archive.writestr("manifest.json", encoded)
        verify_project(temp)
        os.replace(temp, destination)
    finally:
        if os.path.exists(temp):
            os.unlink(temp)
    return manifest


def verify_project(archive_path):
    """Verify schema, exact entry set, size bounds, hashes and ZIP safety."""
    try:
        with zipfile.ZipFile(archive_path) as archive:
            infos = archive.infolist()
            names = [item.filename for item in infos]
            if len(names) != len(set(names)) or len(names) > MAX_FILES + 1:
                raise ProjectFormatError("Duplicate or excessive archive entries")
            if "manifest.json" not in names:
                raise ProjectFormatError("Missing manifest")
            for item in infos:
                if item.is_dir() or (item.external_attr >> 16) & 0o170000 == 0o120000:
                    raise ProjectFormatError("Directories and links are unsupported")
                if item.flag_bits & 1:
                    raise ProjectFormatError("Encrypted archives are unsupported")
            meta = archive.getinfo("manifest.json")
            if meta.file_size > MAX_MANIFEST:
                raise ProjectFormatError("Manifest too large")
            manifest = json.loads(archive.read(meta))
            if not isinstance(manifest, dict) or set(manifest) != {"format", "version", "project_id", "revision", "files"}:
                raise ProjectFormatError("Invalid manifest schema")
            if manifest["format"] != FORMAT or type(manifest["version"]) is not int or manifest["version"] != VERSION:
                raise ProjectFormatError("Unsupported format version")
            if not isinstance(manifest["project_id"], str) or not 0 < len(manifest["project_id"]) <= 128:
                raise ProjectFormatError("Invalid project identifier")
            if type(manifest["revision"]) is not int or manifest["revision"] < 0:
                raise ProjectFormatError("Invalid revision")
            records = manifest["files"]
            if not isinstance(records, list) or len(records) > MAX_FILES:
                raise ProjectFormatError("Invalid file inventory")
            expected = {"manifest.json"}
            total = 0
            for record in records:
                if not isinstance(record, dict) or set(record) != {"path", "size", "sha256"}:
                    raise ProjectFormatError("Invalid file record")
                name = "files/" + _safe_path(record["path"])
                size = record["size"]
                checksum = record["sha256"]
                if name in expected or type(size) is not int or size < 0 or size > MAX_FILE:
                    raise ProjectFormatError("Duplicate or oversized file")
                if not isinstance(checksum, str) or len(checksum) != 64 or any(c not in "0123456789abcdef" for c in checksum):
                    raise ProjectFormatError("Invalid digest")
                expected.add(name)
                total += size
                if total > MAX_TOTAL or archive.getinfo(name).file_size != size:
                    raise ProjectFormatError("File size mismatch")
                with archive.open(name) as stream:
                    h = hashlib.sha256()
                    read = 0
                    while True:
                        block = stream.read(1024 * 1024)
                        if not block:
                            break
                        read += len(block)
                        if read > size:
                            raise ProjectFormatError("Unexpected file length")
                        h.update(block)
                    if read != size or h.hexdigest() != checksum:
                        raise ProjectFormatError("File checksum mismatch")
            if set(names) != expected:
                raise ProjectFormatError("Unexpected archive entries")
            return manifest
    except (zipfile.BadZipFile, KeyError, json.JSONDecodeError, UnicodeError, EOFError) as exc:
        raise ProjectFormatError("Invalid or damaged project archive") from exc


def import_project(archive_path, destination, *, overwrite=False):
    """Verify first, extract to a sibling staging directory, then atomically publish.

    Overwrite is intentionally forbidden: callers must retain the existing project
    and explicitly select a new destination for a restore or historical revision.
    """
    if overwrite:
        raise ProjectFormatError("Destructive overwrite is unsupported")
    destination = Path(destination).absolute()
    if destination.exists() or destination.is_symlink():
        raise FileExistsError(destination)
    manifest = verify_project(archive_path)
    destination.parent.mkdir(parents=True, exist_ok=True)
    stage = Path(tempfile.mkdtemp(prefix=".appmechanic-restore-", dir=destination.parent))
    try:
        with zipfile.ZipFile(archive_path) as archive:
            for record in manifest["files"]:
                target = stage.joinpath(*record["path"].split("/"))
                target.parent.mkdir(parents=True, exist_ok=True)
                with archive.open("files/" + record["path"]) as src, target.open("xb") as dst:
                    shutil.copyfileobj(src, dst, length=1024 * 1024)
        if destination.exists() or destination.is_symlink():
            raise FileExistsError(destination)
        stage.rename(destination)
    finally:
        if stage.exists():
            shutil.rmtree(stage)
    return manifest
