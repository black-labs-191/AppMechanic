"""Strict portable format negotiation and explicit non-destructive migration plans."""
from dataclasses import dataclass
from .archive import FORMAT, VERSION, ProjectFormatError

CAPABILITIES = frozenset({"source-tree", "apk-original", "android-assets", "visual-draft", "ai-proposal", "desktop-blueprint", "revision-ledger"})

@dataclass(frozen=True)
class Compatibility:
    readable: bool
    writable: bool
    migration_required: bool
    reason: str

def negotiate(format_name, version, required=(), supported=CAPABILITIES):
    if format_name != FORMAT:
        return Compatibility(False, False, False, "Unrecognized project format")
    if type(version) is not int or version < 1:
        return Compatibility(False, False, False, "Invalid schema version")
    if version > VERSION:
        return Compatibility(False, False, False, "Newer archive version; upgrade required")
    missing = set(required) - set(supported)
    if missing:
        return Compatibility(False, False, False, "Unsupported required capabilities: " + ", ".join(sorted(missing)))
    return Compatibility(True, version == VERSION, version != VERSION, "Compatible" if version == VERSION else "Explicit migration required")

def migration_plan(manifest, target_version=VERSION):
    if not isinstance(manifest, dict):
        raise ProjectFormatError("Manifest must be an object")
    version = manifest.get("version")
    if manifest.get("format") != FORMAT or type(version) is not int:
        raise ProjectFormatError("Unknown source schema")
    if type(target_version) is not int or target_version != VERSION:
        raise ProjectFormatError("Unsupported migration destination")
    if version == VERSION:
        return {"action": "retain", "source_version": version, "target_version": VERSION, "lossless": True}
    raise ProjectFormatError("No registered migration for this schema; retain original bytes")
