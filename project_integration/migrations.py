"""Portable v1 migration utilities with explicit, lossless boundaries."""
import hashlib
import json
from pathlib import Path
import tempfile
from .archive import ProjectFormatError, export_project, verify_project
from .native_formats import read_windows_blueprint_archive

def migration_receipt(source_format, target_format, project_id, source_hash, files):
    if not all(isinstance(v, str) and v for v in (source_format, target_format, project_id, source_hash)):
        raise ProjectFormatError("Incomplete migration provenance")
    return {"schema": 1, "source_format": source_format, "target_format": target_format,
            "project_id": project_id, "source_sha256": source_hash,
            "files": sorted(files), "lossless": True, "native_validation": "required"}

def migrate_windows_zip(source, destination, project_id, revision=0):
    """Wrap legacy Windows project.json into portable v1; do not rewrite Blueprint JSON."""
    obj = read_windows_blueprint_archive(source)
    source = Path(source)
    raw = source.read_bytes()
    with tempfile.TemporaryDirectory(prefix="am-blueprint-migrate-") as temp:
        path = Path(temp) / "project.json"
        # Preserve JSON structure, not original ZIP byte layout.
        path.write_text(json.dumps(obj, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
        result = export_project(temp, destination, project_id, revision)
    receipt = migration_receipt("windows-blueprint-zip", "portable-v1", project_id,
                                hashlib.sha256(raw).hexdigest(), ["project.json"])
    receipt["lossless"] = False
    receipt["note"] = "JSON values retained; formatting and ZIP metadata normalized"
    return {"manifest": result, "receipt": receipt}

def plan_portable_migration(source):
    manifest = verify_project(source)
    return {"source_version": manifest["version"], "target_version": 1,
            "action": "retain", "project_id": manifest["project_id"],
            "files": len(manifest["files"])}
