"""Explicitly approved, constrained resource editing and APK rebuild/sign workflow."""
from pathlib import Path
import json
import os
import re
import shutil
import tempfile
import xml.etree.ElementTree as ET
from .archive import ApkError, sha256, validate
from .tools import APKTOOL, TOOLS, execute, verify

NAME = re.compile(r"[a-z][a-z0-9_]*\Z")
COLOR = re.compile(r"#[0-9a-fA-F]{6}(?:[0-9a-fA-F]{2})?\Z")

def plan(apk, changes):
    info = validate(apk)
    if not isinstance(changes, list) or not 1 <= len(changes) <= 64:
        raise ApkError("Expected 1 to 64 resource edits")
    seen = set()
    for item in changes:
        if not isinstance(item, dict) or set(item) != {"type", "name", "before", "after"}:
            raise ApkError("Resource edit requires type, name, before and after")
        kind, name, before, after = (item[k] for k in ("type", "name", "before", "after"))
        if kind not in ("string", "color") or not isinstance(name, str) or not NAME.fullmatch(name):
            raise ApkError("Unsupported resource type or name")
        if not all(isinstance(x, str) for x in (before, after)) or before == after:
            raise ApkError("Resource values must be distinct strings")
        if kind == "color" and not COLOR.fullmatch(after):
            raise ApkError("Expected hex RGB or RGBA color")
        if kind == "string" and (not 0 < len(after) <= 1024 or any(ord(c) < 32 for c in after)):
            raise ApkError("String value invalid or too long")
        if (kind, name) in seen:
            raise ApkError("Duplicate resource change")
        seen.add((kind, name))
    return {"sourceSha256": info["sha256"], "changes": changes, "format": 1}

def edit_decoded(root, changes):
    directory = root / "res"
    found = {}
    for path in sorted(directory.glob("values*/**/*.xml")):
        if path.is_symlink():
            raise ApkError("Symlink in decoded resources")
        try:
            tree = ET.parse(path)
        except ET.ParseError as exc:
            raise ApkError("Invalid decoded resource XML: " + str(path)) from exc
        touched = False
        for node in tree.getroot():
            kind = node.tag
            name = node.get("name")
            for change in changes:
                key = (change["type"], change["name"])
                if key != (kind, name):
                    continue
                # Only edit the default resource definition, never locale overrides.
                if path.parent.name != "values":
                    continue
                if len(node) or node.text != change["before"]:
                    raise ApkError("Resource is complex or stale: " + name)
                if key in found:
                    raise ApkError("Ambiguous resource definition: " + name)
                node.text = change["after"]
                found[key] = str(path.relative_to(root))
                touched = True
        if touched:
            tree.write(path, encoding="utf-8", xml_declaration=True)
    expected = {(c["type"], c["name"]) for c in changes}
    if set(found) != expected:
        raise ApkError("Resource not found in default values: " + str(sorted(expected - set(found))))
    return found

def rebuild(apk, request, output, keystore, store_password, key_alias, key_password, approve=False):
    if not approve:
        raise PermissionError("Rebuilding requires explicit approval")
    apk, output, keystore = Path(apk).resolve(), Path(output).resolve(), Path(keystore).resolve()
    if not keystore.is_file():
        raise ApkError("Signing keystore missing")
    if not key_alias or not store_password or not key_password:
        raise ApkError("Signing credentials required")
    expected = plan(apk, request["changes"])
    if request != expected:
        raise ApkError("Plan changed or source APK hash mismatch")
    if output == apk:
        raise ApkError("Refusing to overwrite original APK")
    if output.exists():
        raise ApkError("Output exists; select a new path")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="appmechanic-") as work:
        root = Path(work)
        decoded = root / "decoded"
        execute([*APKTOOL, "d", "-f", "-o", decoded, apk], timeout=300)
        edited = edit_decoded(decoded, request["changes"])
        unsigned = root / "unsigned.apk"
        aligned = root / "aligned.apk"
        execute([*APKTOOL, "b", decoded, "-o", unsigned], timeout=300)
        execute([TOOLS / "zipalign", "-f", "-p", "4", unsigned, aligned])
        signed = root / "signed.apk"
        env = os.environ.copy()
        # apksigner accepts password via environment rather than exposing secrets in process arguments.
        env["APPMECHANIC_STORE_PASS"] = store_password
        env["APPMECHANIC_KEY_PASS"] = key_password
        try:
            result = __import__("subprocess").run(
                [str(TOOLS / "apksigner"), "sign", "--ks", str(keystore),
                 "--ks-key-alias", key_alias, "--ks-pass", "env:APPMECHANIC_STORE_PASS",
                 "--key-pass", "env:APPMECHANIC_KEY_PASS", "--out", str(signed), str(aligned)],
                env=env, stdout=__import__("subprocess").PIPE, stderr=__import__("subprocess").STDOUT,
                timeout=180, check=False)
        except (OSError, __import__("subprocess").TimeoutExpired) as exc:
            raise ApkError("Signing process unavailable or timed out") from exc
        if result.returncode:
            raise ApkError("APK signing failed: " + result.stdout.decode("utf-8", "replace")[-1000:])
        verify(signed)
        validate(signed)
        shutil.copyfile(signed, output)
    return {"output": str(output), "sha256": sha256(output), "sourceSha256": expected["sourceSha256"],
            "edited": edited, "signature": "verified"}
