"""Recovery inspection of interrupted non-destructive restore directories."""
from pathlib import Path
import json
import os
import shutil
import tempfile

MARKER = ".appmechanic-incomplete"

def recovery_inventory(parent):
    """Report incomplete restores; never delete them automatically."""
    parent = Path(parent)
    rows = []
    for entry in parent.iterdir():
        if not entry.is_dir() or entry.is_symlink():
            continue
        marker = entry / MARKER
        if marker.is_file() and not marker.is_symlink():
            try:
                record = json.loads(marker.read_text("utf-8"))
            except (OSError, ValueError):
                record = {"state": "unreadable"}
            rows.append({"path": str(entry), "record": record, "action": "quarantine-and-review"})
    return rows

def create_marker(directory, project_id, revision):
    """Write an explicit not-ready marker before any restored content is published."""
    directory = Path(directory)
    if not directory.is_dir() or directory.is_symlink():
        raise ValueError("Recovery destination must be a real directory")
    payload = {"schema": 1, "state": "incomplete", "project_id": project_id, "revision": revision}
    marker = directory / MARKER
    with marker.open("x", encoding="utf-8") as out:
        json.dump(payload, out, sort_keys=True)
        out.flush()
        os.fsync(out.fileno())
    return marker

def finalize_marker(directory):
    """Mark a fully verified destination ready. Caller must validate native files first."""
    marker = Path(directory) / MARKER
    if marker.is_symlink() or not marker.is_file():
        raise ValueError("No valid recovery marker")
    marker.unlink()
