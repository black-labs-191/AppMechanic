"""Approval-gated APK resource and manifest modifications with staged signing."""
from pathlib import Path
import os
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from .archive import ApkError, sha256, validate
from .manifest_edit import edit_manifest, validate_change
from .tools import APKTOOL, TOOLS, execute, verify, align_check
from .recovery import compare_structure
from .operations import run, StageError
from .importer import check_standalone

NAME = re.compile(r"[a-z][a-z0-9_]*\Z")
COLOR = re.compile(r"#[0-9a-fA-F]{6}(?:[0-9a-fA-F]{2})?\Z")

def plan(apk, changes):
    info = validate(apk)
    if not isinstance(changes, list) or not 1 <= len(changes) <= 64:
        raise ApkError("Expected 1 to 64 edits")
    seen = set()
    for item in changes:
        if not isinstance(item, dict) or set(item) != {"type", "name", "before", "after"}:
            raise ApkError("Expected type, name, before, after")
        kind, name, before, after = (item[k] for k in ("type", "name", "before", "after"))
        if kind == "manifest":
            validate_change(item)
        else:
            if kind not in ("string", "color") or not isinstance(name, str) or not NAME.fullmatch(name):
                raise ApkError("Unsupported resource type or name")
            if not all(isinstance(x, str) for x in (before, after)) or before == after:
                raise ApkError("Resource values must be distinct strings")
            if kind == "color" and not COLOR.fullmatch(after):
                raise ApkError("Expected hex color")
            if kind == "string" and (not 0 < len(after) <= 1024 or any(ord(c) < 32 for c in after)):
                raise ApkError("Invalid string value")
        if (kind, name) in seen: raise ApkError("Duplicate change")
        seen.add((kind, name))
    return {"sourceSha256": info["sha256"], "changes": changes, "format": 1}

def edit_decoded(root, changes):
    requested = {(c["type"], c["name"]): c for c in changes}
    found = {}
    for path in sorted((root / "res" / "values").glob("*.xml")):
        if path.is_symlink(): raise ApkError("Resource symlink unsupported")
        content = path.read_bytes()
        if b"<!DOCTYPE" in content or b"<!ENTITY" in content:
            raise ApkError("Unsafe resource XML")
        tree = ET.parse(path)
        touched = False
        for node in tree.getroot():
            key = (node.tag, node.get("name"))
            if key not in requested: continue
            change = requested[key]
            if len(node) or node.text != change["before"] or key in found:
                raise ApkError("Ambiguous, complex or stale resource: " + str(key))
            node.text = change["after"]
            found[key] = str(path.relative_to(root))
            touched = True
        if touched:
            tree.write(path, encoding="utf-8", xml_declaration=True)
    if set(found) != set(requested):
        raise ApkError("Default resource not found: " + str(sorted(set(requested) - set(found))))
    return found

def rebuild(apk, request, output, keystore, store_password, key_alias, key_password, approve=False, cancellation=None, progress=None):
    if not approve: raise PermissionError("Explicit approval required")
    apk, output, keystore = (Path(x).resolve() for x in (apk, output, keystore))
    if not keystore.is_file() or not key_alias or not store_password or not key_password:
        raise ApkError("Signing credentials or keystore missing")
    if not isinstance(request, dict) or "changes" not in request:
        raise ApkError("Invalid plan")
    check_standalone(apk)
    expected = plan(apk, request["changes"])
    if request != expected: raise ApkError("Plan changed or APK revision mismatch")
    if output == apk or output.exists(): raise ApkError("Output must be a new path")
    if output.parent.resolve() == keystore.parent.resolve() and output.name == keystore.name:
        raise ApkError("Output cannot overwrite signing key")
    resource_changes = [c for c in request["changes"] if c["type"] != "manifest"]
    manifest_changes = [c for c in request["changes"] if c["type"] == "manifest"]
    def emit(stage, status):
        if progress: progress({"stage": stage, "status": status})
    with tempfile.TemporaryDirectory(prefix="appmechanic-") as work:
        root = Path(work)
        decoded = root / "decoded"
        emit("decode", "running")
        run([*APKTOOL, "d", "-f", "-o", decoded, apk], stage="decode", cancellation=cancellation)
        # Apktool output is untrusted: prohibit symlinks throughout the decoded tree.
        for entry in decoded.rglob("*"):
            if entry.is_symlink(): raise ApkError("Decoded symlink unsupported")
        emit("decode", "complete")
        emit("edit", "running")
        edited = {}
        if resource_changes: edited.update(edit_decoded(decoded, resource_changes))
        if manifest_changes: edited["manifest"] = edit_manifest(decoded, manifest_changes)
        emit("edit", "complete")
        unsigned, aligned, signed = (root / name for name in ("unsigned.apk", "aligned.apk", "signed.apk"))
        if cancellation: cancellation.check()
        emit("build", "running")
        run([*APKTOOL, "b", decoded, "-o", unsigned], stage="build", cancellation=cancellation)
        emit("build", "complete")
        emit("align", "running")
        run([TOOLS / "zipalign", "-f", "-p", "4", unsigned, aligned], stage="align", cancellation=cancellation)
        align_check(aligned)
        emit("align", "complete")
        emit("sign", "running")
        env = os.environ.copy()
        env["APPMECHANIC_STORE_PASS"] = store_password
        env["APPMECHANIC_KEY_PASS"] = key_password
        run([TOOLS / "apksigner", "sign", "--ks", keystore,
             "--ks-key-alias", key_alias, "--ks-pass", "env:APPMECHANIC_STORE_PASS",
             "--key-pass", "env:APPMECHANIC_KEY_PASS", "--out", signed, aligned],
            stage="sign", cancellation=cancellation, timeout=180, env=env)
        emit("sign", "complete")
        emit("verify", "running")
        signature = verify(signed)
        align_check(signed)
        validate(signed)
        invariants = compare_structure(apk, signed, request["changes"])
        if sha256(apk) != expected["sourceSha256"]:
            raise ApkError("Source APK changed during rebuild")
        emit("verify", "complete")
        if cancellation: cancellation.check()
        emit("publish", "running")
        output.parent.mkdir(parents=True, exist_ok=True)
        # Exclusive creation ensures concurrent jobs cannot overwrite an existing artifact.
        created = False
        try:
            with output.open("xb") as dest:
                created = True
                with signed.open("rb") as src:
                    while block := src.read(1024 * 1024):
                        if cancellation: cancellation.check()
                        dest.write(block)
                dest.flush()
                os.fsync(dest.fileno())
            if cancellation: cancellation.check()
        except BaseException:
            if created: output.unlink(missing_ok=True)
            raise
        emit("publish", "complete")
        #
                while block := src.read(1024 * 1024):
                    if cancellation: cancellation.check()
                    dest.write(block)
                dest.flush()
                os.fsync(dest.fileno())
        except BaseException:
            output.unlink(missing_ok=True)
            raise
    return {"output": str(output), "sha256": sha256(output),
            "sourceSha256": expected["sourceSha256"], "edited": edited,
            "signature": signature[-3000:], "invariants": invariants}
