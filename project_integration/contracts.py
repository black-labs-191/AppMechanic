"""Versioned, transport-neutral integration envelope and operation preconditions."""
import hashlib
import json
from .archive import ProjectFormatError

SCHEMA = "appmechanic.integration/1"
KINDS = frozenset({"android-apk","android-source","visual-xml-draft","windows-blueprint","ai-proposal"})
OPERATIONS = frozenset({"inspect","export","propose","review","apply","restore","rollback"})

def canonical(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False, allow_nan=False).encode("utf-8")

def fingerprint(value):
    return hashlib.sha256(canonical(value)).hexdigest()

def validate_envelope(value):
    if not isinstance(value, dict) or set(value) != {"schema","project_id","kind","operation","revision","payload_sha256","capabilities"}:
        raise ProjectFormatError("Invalid integration envelope fields")
    if value["schema"] != SCHEMA or value["kind"] not in KINDS or value["operation"] not in OPERATIONS:
        raise ProjectFormatError("Unsupported integration schema or operation")
    if not isinstance(value["project_id"], str) or not 1 <= len(value["project_id"]) <= 128:
        raise ProjectFormatError("Invalid project identity")
    if not isinstance(value["revision"], dict) or set(value["revision"]) != {"scheme","value"}:
        raise ProjectFormatError("Revision must declare its identity scheme")
    if value["revision"]["scheme"] not in ("integer-ledger","sha256-tree","apk-sha256","opaque-native"):
        raise ProjectFormatError("Unsupported revision scheme")
    revision = value["revision"]["value"]
    if not isinstance(revision, str) or not revision or len(revision) > 128:
        raise ProjectFormatError("Invalid revision value")
    digest = value["payload_sha256"]
    if not isinstance(digest, str) or len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
        raise ProjectFormatError("Invalid payload digest")
    caps = value["capabilities"]
    if not isinstance(caps, list) or len(caps) != len(set(caps)) or any(not isinstance(x,str) or len(x)>64 for x in caps):
        raise ProjectFormatError("Invalid capabilities")
    return value

def make_envelope(project_id, kind, operation, revision_scheme, revision_value, payload, capabilities=()):
    value = {"schema": SCHEMA, "project_id": project_id, "kind": kind,
             "operation": operation, "revision": {"scheme": revision_scheme, "value": str(revision_value)},
             "payload_sha256": fingerprint(payload), "capabilities": sorted(set(capabilities))}
    return validate_envelope(value)

def verify_payload(envelope, payload):
    validate_envelope(envelope)
    if fingerprint(payload) != envelope["payload_sha256"]:
        raise ProjectFormatError("Integration payload changed")
    return True
