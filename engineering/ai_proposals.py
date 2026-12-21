"""Validated multi-file proposals, unified diffs and approval-gated staged copies."""
from datetime import datetime, timezone
import difflib
import hashlib
import hmac
import json
import os
from pathlib import Path
import shutil
import tempfile
import uuid

from engineering.ai_security import canonical, read_source, sha, redact
from engineering.ai_transactions import locked, transition, write_json, timestamp
from engineering.project import Project, tree_id

MAX_EDITS = 12
MAX_REPLACEMENT = 48 * 1024


def validate_response(root, response, selected):
    if not isinstance(response, dict) or set(response) != {"summary", "findings", "changes"}:
        raise ValueError("Unexpected AI response fields")
    if not isinstance(response["summary"], str) or len(response["summary"]) > 3000:
        raise ValueError("Invalid summary")
    if (not isinstance(response["findings"], list) or len(response["findings"]) > 32
            or any(not isinstance(x, str) or len(x) > 1000 for x in response["findings"])):
        raise ValueError("Invalid findings")
    edits = response["changes"]
    if not isinstance(edits, list) or len(edits) > MAX_EDITS:
        raise ValueError("Too many changes")
    seen = set()
    for edit in edits:
        if not isinstance(edit, dict) or set(edit) != {"path", "before_sha256", "after", "reason"}:
            raise ValueError("Invalid change schema")
        name = edit["path"]
        if name not in selected or name in seen:
            raise ValueError("Change references unselected or duplicate file")
        seen.add(name)
        before, checksum = read_source(root, name)
        if edit["before_sha256"] != checksum:
            raise ValueError("Source revision mismatch")
        if (not isinstance(edit["after"], str) or not edit["after"]
                or len(edit["after"].encode("utf-8")) > MAX_REPLACEMENT or "\0" in edit["after"]):
            raise ValueError("Invalid replacement")
        if not isinstance(edit["reason"], str) or not 1 <= len(edit["reason"]) <= 1000:
            raise ValueError("Change reason required")
        if redact(before) != before or redact(edit["after"]) != edit["after"]:
            raise ValueError("Sensitive source or generated secret detected")
        if before == edit["after"]:
            raise ValueError("Unchanged file in proposal")
    return response


def proposal_diff(root, response):
    result = []
    for edit in response["changes"]:
        before, checksum = read_source(root, edit["path"])
        if checksum != edit["before_sha256"]:
            raise ValueError("Source changed; diff is stale")
        patch = "".join(difflib.unified_diff(
            before.splitlines(keepends=True), edit["after"].splitlines(keepends=True),
            fromfile="before/" + edit["path"], tofile="after/" + edit["path"], n=3))
        result.append({"path": edit["path"], "reason": edit["reason"], "diff": patch})
    return result


def save_proposal(root, response, selected, store):
    project = Project(Path(root))
    validate_response(project.root, response, selected)
    identifier = uuid.uuid4().hex
    directory = Path(store) / identifier
    directory.mkdir(parents=True, exist_ok=False, mode=0o700)
    record = {"id": identifier, "status": "pending", "created": timestamp(),
              "source": str(project.root), "project": project.package, "revision": project.revision,
              "selected": list(selected), "response": response,
              "history": [{"at": timestamp(), "status": "pending"}]}
    write_json(directory / "proposal.json", record)
    return record


def load(store, identifier):
    if not isinstance(identifier, str) or len(identifier) != 32 or any(c not in "0123456789abcdef" for c in identifier):
        raise ValueError("Invalid proposal identifier")
    directory = Path(store) / identifier
    return directory, json.loads((directory / "proposal.json").read_text("utf-8"))


def review(store, identifier, include_diff=False):
    directory, record = load(store, identifier)
    if include_diff:
        record = {**record, "diffs": proposal_diff(record["source"], record["response"])}
    return record


def fingerprint(record):
    payload = {"id": record["id"], "revision": record["revision"],
               "response": record["response"], "diffs": record["diffs"]}
    return hashlib.sha256(json.dumps(payload, sort_keys=True, ensure_ascii=False).encode("utf-8")).hexdigest()


def approve(store, identifier, destination, review_fingerprint=None):
    directory, _ = load(store, identifier)
    with locked(directory):
        _, record = load(store, identifier)
        if record["status"] != "pending":
            raise ValueError("Only pending proposals can be approved")
        if not isinstance(review_fingerprint, str):
            raise PermissionError("Reviewed proposal fingerprint required")
        current = review(store, identifier, include_diff=True)
        if not hmac.compare_digest(review_fingerprint, fingerprint(current)):
            raise PermissionError("Proposal differs from reviewed revision")
        source = Project(Path(record["source"]))
        if source.package != record["project"] or source.revision != record["revision"]:
            raise ValueError("Source changed; regenerate proposal")
        validate_response(source.root, record["response"], record["selected"])
        target = Path(destination).resolve()
        storage = Path(store).resolve()
        if (target.exists() or target == source.root or target.is_relative_to(source.root)
                or source.root.is_relative_to(target) or target.is_relative_to(storage)
                or storage.is_relative_to(target)):
            raise ValueError("Destination must be new and separate from source and storage")
        target.parent.mkdir(parents=True, exist_ok=True)
        record["destination"] = str(target)
        transition(directory, record, "applying")
        try:
            with tempfile.TemporaryDirectory(dir=target.parent, prefix=".appmechanic-stage-") as temporary:
                staged = Path(temporary) / "project"
                source.snapshot(staged)
                for edit in record["response"]["changes"]:
                    path = canonical(staged, edit["path"])
                    if sha(path.read_bytes()) != edit["before_sha256"]:
                        raise ValueError("Snapshot mismatch")
                    path.write_text(edit["after"], encoding="utf-8")
                changed = Project(staged)
                if changed.package != source.package or tree_id(source.root) != record["revision"]:
                    raise ValueError("Modified project invalid or original changed")
                record["appliedRevision"] = changed.revision
                staged.rename(target)
            transition(directory, record, "applied")
            return record
        except Exception as error:
            # A crash between rename and journal update is recoverable by inspection.
            if target.exists():
                transition(directory, record, "recovery_required", "Destination exists; inspect before retry")
            else:
                transition(directory, record, "pending", "Application failed; no destination committed")
            raise


def rollback(store, identifier):
    directory, _ = load(store, identifier)
    with locked(directory):
        _, record = load(store, identifier)
        if record["status"] != "applied":
            raise ValueError("Only applied proposals can be rolled back")
        target = Path(record["destination"]).resolve()
        if (not target.is_dir() or target.is_symlink()
                or tree_id(target) != record["appliedRevision"]):
            raise ValueError("Derived copy changed; manual recovery required")
        transition(directory, record, "rolling_back")
        try:
            shutil.rmtree(target)
            transition(directory, record, "rolled_back")
            return record
        except Exception:
            transition(directory, record, "recovery_required", "Rollback interrupted; inspect destination")
            raise


def cancel(store, identifier):
    directory, _ = load(store, identifier)
    with locked(directory):
        _, record = load(store, identifier)
        if record["status"] != "pending":
            raise ValueError("Only pending proposals can be cancelled")
        return transition(directory, record, "cancelled")
