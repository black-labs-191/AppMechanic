"""Stable, content-derived identifiers shared by Studio and its process bridge."""
import hashlib
import json
from .archive import ApkError

def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")).hexdigest()

def project_id(source_sha256):
    return "apk:" + source_sha256

def revision_id(source_sha256):
    return "sha256:" + source_sha256

def proposal_id(proposal):
    return "proposal:" + digest(proposal)

def approval_record(proposal, project, revision):
    return {"proposalId": proposal_id(proposal), "projectId": project,
            "revisionId": revision, "approved": True, "method": "explicit"}

def require_approval(record, proposal):
    expected = approval_record(proposal, record["projectId"], record["revisionId"])
    if record.get("approval") != expected:
        raise PermissionError("Approval missing, stale, or belongs to a different project revision")
    return expected
