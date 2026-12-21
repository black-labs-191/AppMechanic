"""Studio-compatible APK project adapter. Never runs source-project scripts."""
from pathlib import Path
import json
import os
import tempfile
from .archive import ApkError, sha256
from .importer import import_apk, check_standalone
from .binary import inspect_binary
from .dex import inspect_dex
from .modify import plan, rebuild
from .recovery import failure
from .operations import Cancellation, StageError
from .identity import project_id, revision_id, proposal_id, approval_record, require_approval

FORMAT = "appmechanic.apk-project.v1"

def atomic_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, temp = tempfile.mkstemp(prefix=".metadata-", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as stream:
            json.dump(value, stream, indent=2, sort_keys=True)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temp, path)
    finally:
        Path(temp).unlink(missing_ok=True)

def open_project(folder):
    root = Path(folder).resolve()
    record = json.loads((root / "apk-project.json").read_text("utf-8"))
    if record.get("format") != FORMAT or not isinstance(record.get("sourceSha256"), str):
        raise ApkError("Unsupported APK project format")
    digest = record["sourceSha256"]
    if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
        raise ApkError("Invalid project source digest")
    apk = root / "originals" / (digest + ".apk")
    if not apk.is_file() or sha256(apk) != digest:
        raise ApkError("Immutable original snapshot missing or changed")
    record.setdefault("projectId", project_id(digest))
    record.setdefault("revisionId", revision_id(digest))
    return root, record, apk

def create_project(source, folder):
    root = Path(folder).resolve()
    if (root / "apk-project.json").exists():
        raise ApkError("Project already exists")
    imported = import_apk(source, root / "originals")
    binary = inspect_binary(imported["path"])
    manifest = binary["manifest"]
    package = next((a["value"] for a in manifest["attributes"]
                    if a["element"] == "manifest" and a["name"] == "package"), None)
    record = {"format": FORMAT, "projectType": "apk", "sourceSha256": imported["sha256"],
              "package": package, "revision": imported["sha256"],
              "projectId": project_id(imported["sha256"]),
              "revisionId": revision_id(imported["sha256"]), "plan": None,
              "approval": None, "exports": []}
    atomic_json(root / "apk-project.json", record)
    return catalog(root)

def catalog(folder):
    root, record, apk = open_project(folder)
    binary = inspect_binary(apk)
    return {"project": record["package"], "projectId": record["projectId"],
            "revisionId": record["revisionId"], "proposalId": proposal_id(record["plan"]) if record["plan"] else None,
            "projectType": "apk", "format": FORMAT,
            "revision": record["revision"], "source": str(apk),
            "manifest": binary["manifest"], "resourceTable": binary["resourcesArsc"],
            "dex": inspect_dex(apk), "plan": record["plan"],
            "approval": record["approval"], "exports": record["exports"]}

def select_changes(folder, changes):
    root, record, apk = open_project(folder)
    proposal = plan(apk, changes)
    record["plan"] = proposal
    record["approval"] = None
    atomic_json(root / "apk-project.json", record)
    return proposal

def approve_plan(folder, expected_sha256):
    root, record, apk = open_project(folder)
    proposal = record.get("plan")
    if not proposal or proposal != plan(apk, proposal["changes"]):
        raise ApkError("Missing or stale modification plan")
    import hashlib
    canonical = json.dumps(proposal, sort_keys=True, separators=(",", ":")).encode()
    fingerprint = hashlib.sha256(canonical).hexdigest()
    if expected_sha256 != fingerprint:
        raise PermissionError("Plan fingerprint does not match displayed proposal")
    record["approval"] = approval_record(proposal, record["projectId"], record["revisionId"])
    atomic_json(root / "apk-project.json", record)
    return {"approved": True, "planSha256": fingerprint,
            "proposalId": proposal_id(proposal), "approval": record["approval"]}

def export_project(folder, output, keystore, store_password, alias, key_password, *, cancellation=None, progress=None):
    root, record, apk = open_project(folder)
    proposal = record.get("plan")
    if not proposal:
        raise ApkError("No selected modification plan")
    import hashlib
    fingerprint = hashlib.sha256(json.dumps(proposal, sort_keys=True, separators=(",", ":")).encode()).hexdigest()
    require_approval(record, proposal)
    if progress: progress({"stage": "preflight", "status": "running"})
    if proposal != plan(apk, proposal["changes"]):
        raise ApkError("Source or modification plan changed")
    if cancellation: cancellation.check()
    if progress: progress({"stage": "rebuild", "status": "running"})
    try:
        result = rebuild(apk, proposal, output, keystore, store_password, alias, key_password,
                         approve=True, cancellation=cancellation)
    except Exception as error:
        if progress: progress({"stage": getattr(error, "stage", "rebuild"), "status": "failed",
                               "errorType": type(error).__name__})
        raise
    if progress: progress({"stage": "verify", "status": "complete"})
    record["exports"].append({"path": result["output"], "sha256": result["sha256"],
                              "planSha256": fingerprint, "proposalId": proposal_id(proposal),
                              "revisionId": record["revisionId"]})
    atomic_json(root / "apk-project.json", record)
    if progress: progress({"stage": "export", "status": "complete", "output": result["output"]})
    return result
