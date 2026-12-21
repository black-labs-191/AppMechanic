"""Adapter descriptors for non-lossy native project interchange."""
from dataclasses import dataclass
from .compatibility import CAPABILITIES

@dataclass(frozen=True)
class AdapterDescriptor:
    name: str
    native_format: str
    readable: frozenset
    writable: frozenset

ANDROID_VAULT = AdapterDescriptor("android-vault", "android-private-vault", frozenset({"apk-original", "android-assets", "visual-draft"}), frozenset({"apk-original", "android-assets", "visual-draft"}))
WINDOWS_BLUEPRINT = AdapterDescriptor("windows-blueprint", "windows-project-json-zip", frozenset({"desktop-blueprint"}), frozenset({"desktop-blueprint"}))
SOURCE_TREE = AdapterDescriptor("source-tree", "android-source-directory", frozenset({"source-tree", "ai-proposal", "visual-draft"}), frozenset({"source-tree", "ai-proposal", "visual-draft"}))

def transfer_plan(source, destination, required):
    requested = frozenset(required)
    if not requested.issubset(CAPABILITIES):
        raise ValueError("Unknown transfer capability")
    unavailable = requested - source.readable
    unwritable = requested - destination.writable
    return {"source": source.name, "destination": destination.name,
            "required": sorted(requested), "missing_source": sorted(unavailable),
            "unsupported_destination": sorted(unwritable),
            "lossless": not unavailable and not unwritable,
            "action": "stage-and-convert" if not unavailable and not unwritable else "reject"}
