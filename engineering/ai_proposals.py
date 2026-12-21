"""Review, approve, atomically stage, and roll back AI-generated file changes."""
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import shutil
import tempfile
import uuid

from engineering.ai_security import canonical, read_source, sha, strict_json
from engineering.project import Project, tree_id

MAX_EDITS = 12
MAX_REPLACEMENT = 48 * 1024


def validate_response(root, response, selected):
    if set(response) != {"summary", "findings", "changes"}:
        raise ValueError("Unexpected AI response fields")
    if not isinstance(response["summary"], str) or len(response["summary"]) > 3000:
        raise ValueError("Invalid summary")
    if not isinstance(response["findings"], list) or len(response["findings"]) > 32 or any(not isinstance(x, str) or len(x) > 1000 for x in response["findings"]):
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
        if not isinstance(edit["after"], str) or not edit["after"] or len(edit["after"].encode("utf-8")) > MAX_REPLACEMENT or "\0" in edit["after"]:
            raise ValueError("Invalid replacement")
        if not isinstance(edit["reason"], str) or not 1 <= len(edit["reason"]) <= 1000:
            raise ValueError("Change reason required")
        if before == edit["after"]:
            raise ValueError("Unchanged file in proposal")
    return response


def save_proposal(root, response, selected, store):
    project = Project(Path(root))
    validate_response(project.root, response, selected)
    identifier = uuid.uuid4().hex
    directory = Path(store) / identifier
    directory.mkdir(parents=True, exist_ok=False)
    record = {"id": identifier, "status": "pending", "created": datetime.now(timezone.utc).isoformat(),
              "source": str(project.root), "project": project.package, "revision": project.revision,
              "selected": selected, "response": response}
    atomic_json(directory / "proposal.json", record)
    return record


def atomic_json(path, value):
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as stream:
        json.dump(value, stream, indent=2)
        temp = Path(stream.name)
    os.replace(temp, path)


def load(store, identifier):
    if not isinstance(identifier, str) or len(identifier) != 32 or any(c not in "0123456789abcdef" for c in identifier):
        raise ValueError("Invalid proposal identifier")
    directory = Path(store) / identifier
    return directory, json.loads((directory / "proposal.json").read_text("utf-8"))


def approve(store, identifier, destination):
    directory, record = load(store, identifier)
    if record["status"] != "pending":
        raise ValueError("Only pending proposals can be approved")
    source = Project(Path(record["source"]))
    if source.package != record["project"] or source.revision != record["revision"]:
        raise ValueError("Source has changed; generate a new proposal")
    validate_response(source.root, record["response"], record["selected"])
    target = Path(destination).resolve()
    if target.exists() or target.is_relative_to(source.root) or source.root.is_relative_to(target):
        raise ValueError("Destination must be new and separate from source")
    if target.is_relative_to(directory.resolve()):
        raise ValueError("Destination cannot be inside proposal storage")
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as temporary:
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
        staged.rename(target)
    record.update(status="applied", destination=str(target), appliedRevision=changed.revision)
    atomic_json(directory / "proposal.json", record)
    return record


def rollback(store, identifier):
    directory, record = load(store, identifier)
    if record["status"] != "applied":
        raise ValueError("Only applied proposals can be rolled back")
    target = Path(record["destination"]).resolve()
    if not target.is_dir() or tree_id(target) != record["appliedRevision"]:
        raise ValueError("Modified destination changed; manual review required")
    # Rollback only removes our unmodified derived copy; original source was never edited.
    shutil.rmtree(target)
    record["status"] = "rolled_back"
    atomic_json(directory / "proposal.json", record)
    return record
