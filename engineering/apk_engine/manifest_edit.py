"""Approval-bound, narrowly scoped manifest edits on decoded XML."""
import xml.etree.ElementTree as ET
from .archive import ApkError

ANDROID = "{http://schemas.android.com/apk/res/android}"
BOOLS = {"debuggable", "allowBackup", "usesCleartextTraffic"}
ATTRIBUTES = {"versionName", "label", *BOOLS}

def validate_change(item):
    if not isinstance(item, dict) or set(item) != {"type", "name", "before", "after"}:
        raise ApkError("Manifest edit must contain type, name, before, after")
    if item["type"] != "manifest" or item["name"] not in ATTRIBUTES:
        raise ApkError("Unsupported manifest attribute")
    if not all(isinstance(item[k], str) for k in ("before", "after")):
        raise ApkError("Manifest values must be strings")
    if item["before"] == item["after"]:
        raise ApkError("Manifest edit unchanged")
    if item["name"] in BOOLS and item["after"] not in ("true", "false"):
        raise ApkError("Expected true or false")
    if not 0 < len(item["after"]) <= 256 or any(ord(c) < 32 for c in item["after"]):
        raise ApkError("Invalid manifest value")

def edit_manifest(root, changes):
    path = root / "AndroidManifest.xml"
    if path.is_symlink(): raise ApkError("Manifest symlink unsupported")
    content = path.read_bytes()
    if b"<!DOCTYPE" in content or b"<!ENTITY" in content:
        raise ApkError("Unsafe XML declaration")
    tree = ET.parse(path)
    manifest = tree.getroot()
    if manifest.tag != "manifest": raise ApkError("Invalid decoded manifest root")
    application = manifest.find("application")
    for change in changes:
        validate_change(change)
        name = change["name"]
        target = application if name in BOOLS | {"label"} else manifest
        if target is None: raise ApkError("Application element missing")
        attribute = ANDROID + name
        if target.get(attribute) != change["before"]:
            raise ApkError("Stale manifest attribute: " + name)
        target.set(attribute, change["after"])
    ET.register_namespace("android", "http://schemas.android.com/apk/res/android")
    tree.write(path, encoding="utf-8", xml_declaration=True)
    return [c["name"] for c in changes]
