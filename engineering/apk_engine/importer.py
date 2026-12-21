"""Immutable APK import snapshots and explicit split-package rejection."""
from pathlib import Path
import os
import shutil
import tempfile
import zipfile
from .archive import ApkError, sha256, validate
from .binary import inspect_binary

def check_standalone(apk):
    info = validate(apk)
    with zipfile.ZipFile(apk) as z:
        names = set(z.namelist())
        if "toc.pb" in names or "BundleConfig.pb" in names:
            raise ApkError("App bundle/split container unsupported: supply a standalone APK")
    xml = inspect_binary(apk)["manifest"]
    attributes = xml["attributes"]
    if any(a["element"] == "manifest" and a["name"] in ("split", "configForSplit") for a in attributes):
        raise ApkError("Split APK unsupported: provide a standalone base APK")
    return info

def import_apk(source, workspace):
    source, workspace = Path(source).resolve(), Path(workspace).resolve()
    info = check_standalone(source)
    workspace.mkdir(parents=True, exist_ok=True)
    destination = workspace / (info["sha256"] + ".apk")
    if destination.exists():
        if sha256(destination) != info["sha256"]:
            raise ApkError("Existing import snapshot hash mismatch")
        return {"path": str(destination), "sha256": info["sha256"], "reused": True}
    fd, temporary = tempfile.mkstemp(prefix=".import-", suffix=".apk", dir=workspace)
    try:
        with os.fdopen(fd, "wb") as out, source.open("rb") as stream:
            shutil.copyfileobj(stream, out, length=1024 * 1024)
            out.flush()
            os.fsync(out.fileno())
        if sha256(temporary) != info["sha256"]:
            raise ApkError("Source changed during import")
        # Exclusive destination creation: never overwrite another import.
        try:
            os.link(temporary, destination)
        except FileExistsError:
            if sha256(destination) != info["sha256"]:
                raise ApkError("Concurrent import conflict")
        return {"path": str(destination), "sha256": info["sha256"], "reused": False}
    finally:
        Path(temporary).unlink(missing_ok=True)
