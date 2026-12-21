"""Structured failure reports and post-build invariants for approved APK changes."""
from pathlib import Path
import json
import re
import zipfile
from .archive import ApkError, sha256, validate
from .binary import inspect_binary
from .dex import inspect_dex

def compare_structure(original, candidate, changes):
    before, after = validate(original), validate(candidate)
    if before["sha256"] == after["sha256"]:
        raise ApkError("Rebuild produced unchanged APK")
    original_dex = inspect_dex(original)
    modified_dex = inspect_dex(candidate)
    if len(original_dex) != len(modified_dex):
        raise ApkError("Rebuild changed multidex file count")
    for old, new in zip(original_dex, modified_dex):
        if old["sha256"] != new["sha256"]:
            raise ApkError("Rebuild unexpectedly changed DEX: " + old["file"])
    old_xml = inspect_binary(original)["manifest"]
    new_xml = inspect_binary(candidate)["manifest"]
    if not old_xml["elements"] or not new_xml["elements"]:
        raise ApkError("Manifest elements missing after rebuild")
    manifest_changes = [c for c in changes if c["type"] == "manifest"]
    for change in manifest_changes:
        key = change["name"]
        target = "application" if key in ("debuggable", "allowBackup", "usesCleartextTraffic", "label") else "manifest"
        candidates = [a["value"] for a in new_xml["attributes"] if a["element"] == target and a["name"] == key]
        if change["after"] not in candidates:
            raise ApkError("Compiled manifest value not found: " + key)
    return {"originalSha256": before["sha256"], "modifiedSha256": after["sha256"],
            "dexPreserved": True, "manifestEditsVerified": len(manifest_changes),
            "originalEntries": before["entries"], "modifiedEntries": after["entries"]}

def failure(stage, error):
    name = type(error).__name__
    message = str(error)
    suggestions = {
        "decode": "Check APK integrity, supported Apktool version, and framework resources.",
        "edit": "Refresh the approved plan; ensure resource names and previous values still match.",
        "build": "Inspect Apktool build diagnostics and unsupported resource formats.",
        "align": "Confirm zipalign is installed and the generated archive is valid.",
        "sign": "Check keystore path, key alias, passwords, and signing tool availability.",
        "verify": "Inspect signature and APK structural verification errors.",
        "publish": "Choose a new writable output path and verify available disk space.",
    }
    return {"status": "failed", "stage": stage, "errorType": name,
            "error": message[-2000:], "recovery": suggestions.get(stage, "Review the operation error.")}
