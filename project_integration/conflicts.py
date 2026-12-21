"""Revision preconditions and portable proposal conflict detection.

No project content is changed by this module.
"""
import hashlib
import json
from .history import read_history, HistoryError
from .archive import _safe_path, ProjectFormatError

def _digest(obj):
    return hashlib.sha256(json.dumps(obj, sort_keys=True, separators=(",", ":")).encode()).hexdigest()

def head(path):
    rows = read_history(path)
    return {"revision": len(rows), "hash": rows[-1]["hash"] if rows else "0" * 64}

def require_head(path, expected_revision, expected_hash):
    current = head(path)
    if type(expected_revision) is not int or expected_revision < 0 or not isinstance(expected_hash, str):
        raise HistoryError("Invalid revision precondition")
    if current != {"revision": expected_revision, "hash": expected_hash}:
        raise HistoryError("Revision conflict: refresh the project and reapprove")
    return current

def compare_inventory(base_manifest, current_manifest, changes):
    """Return conflicts for proposed before hashes; do not silently rebase."""
    if base_manifest["project_id"] != current_manifest["project_id"]:
        raise ProjectFormatError("Project identity conflict")
    base = {r["path"]: r["sha256"] for r in base_manifest["files"]}
    current = {r["path"]: r["sha256"] for r in current_manifest["files"]}
    conflicts = []
    seen = set()
    for change in changes:
        if not isinstance(change, dict) or set(change) != {"path", "before_sha256", "after_sha256"}:
            raise ProjectFormatError("Invalid change contract")
        name = _safe_path(change["path"])
        if name in seen:
            raise ProjectFormatError("Duplicate changed path")
        seen.add(name)
        before = change["before_sha256"]
        after = change["after_sha256"]
        if not all(isinstance(v, str) and len(v) == 64 and all(c in "0123456789abcdef" for c in v) for v in (before, after)):
            raise ProjectFormatError("Invalid change checksum")
        if base.get(name) != before or current.get(name) != before:
            conflicts.append({"path": name, "reason": "Stale or missing base file"})
    return {"conflicts": conflicts, "applicable": not conflicts,
            "base_revision": base_manifest["revision"], "current_revision": current_manifest["revision"],
            "proposal_digest": _digest(changes)}
