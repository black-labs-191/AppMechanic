"""Hardened portable archive intake and non-destructive publication.

Keeps format-v1 bytes compatible while rejecting unsafe ZIP metadata.
"""
from __future__ import annotations
import hashlib
import os
from pathlib import Path
import shutil
import stat
import tempfile
import zipfile
from .archive import verify_project, ProjectFormatError, MAX_TOTAL, MAX_FILE

MAX_ARCHIVE_BYTES = 640 * 1024 * 1024
MAX_RATIO = 200

def inspect_archive(path):
    path = Path(path)
    if not path.is_file() or path.is_symlink() or path.stat().st_size > MAX_ARCHIVE_BYTES:
        raise ProjectFormatError("Archive missing, symbolic or oversized")
    with zipfile.ZipFile(path) as z:
        for info in z.infolist():
            kind = stat.S_IFMT(info.external_attr >> 16)
            if kind not in (0, stat.S_IFREG) or info.is_dir():
                raise ProjectFormatError("Unsupported ZIP file type")
            if info.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED):
                raise ProjectFormatError("Unsupported ZIP compression")
            if info.file_size > MAX_FILE and info.filename != "manifest.json":
                raise ProjectFormatError("Oversized ZIP member")
            if info.file_size and (info.compress_size == 0 or info.file_size > max(1, info.compress_size) * MAX_RATIO):
                raise ProjectFormatError("Excessive ZIP expansion ratio")
        return verify_project(path)

def restore_new(archive_path, destination):
    """Publish by creating destination exclusively; never replace an existing path."""
    manifest = inspect_archive(archive_path)
    destination = Path(destination).absolute()
    parent = destination.parent.resolve(strict=True)
    if destination.name in ("", ".", "..") or destination.exists() or destination.is_symlink():
        raise FileExistsError(destination)
    stage = Path(tempfile.mkdtemp(prefix=".am-restore-", dir=parent))
    published = False
    try:
        with zipfile.ZipFile(archive_path) as z:
            total = 0
            for record in manifest["files"]:
                target = stage.joinpath(*record["path"].split("/"))
                target.parent.mkdir(parents=True, exist_ok=True)
                digest = hashlib.sha256()
                copied = 0
                with z.open("files/" + record["path"]) as src, target.open("xb") as dst:
                    while True:
                        block = src.read(1024 * 1024)
                        if not block:
                            break
                        copied += len(block)
                        total += len(block)
                        if copied > record["size"] or total > MAX_TOTAL:
                            raise ProjectFormatError("Extracted data exceeds declared limits")
                        digest.update(block)
                        dst.write(block)
                    dst.flush()
                    os.fsync(dst.fileno())
                if copied != record["size"] or digest.hexdigest() != record["sha256"]:
                    raise ProjectFormatError("Extracted content changed")
        # An exclusive directory creation avoids replacing an existing project.
        destination.mkdir(mode=0o700)
        published = True
        try:
            for child in stage.iterdir():
                child.rename(destination / child.name)
        except Exception:
            # Destination was created by this call and is not yet advertised.
            shutil.rmtree(destination)
            raise
        return manifest
    finally:
        if stage.exists():
            shutil.rmtree(stage)
