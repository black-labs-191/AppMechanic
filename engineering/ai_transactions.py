"""Durable proposal state, interprocess locking and recovery records."""
from contextlib import contextmanager
from datetime import datetime, timezone
try:
    import fcntl
except ImportError:
    fcntl = None
    import msvcrt
import json
import os
from pathlib import Path
import tempfile


def timestamp():
    return datetime.now(timezone.utc).isoformat()


def write_json(path, data):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as stream:
        os.chmod(stream.name, 0o600)
        json.dump(data, stream, indent=2, ensure_ascii=False)
        stream.flush()
        os.fsync(stream.fileno())
        temporary = stream.name
    os.replace(temporary, path)
    if os.name != "nt":
        descriptor = os.open(path.parent, os.O_RDONLY)
        try:
            os.fsync(descriptor)
        finally:
            os.close(descriptor)


@contextmanager
def locked(directory):
    directory = Path(directory)
    directory.mkdir(parents=True, exist_ok=True)
    lockfile = directory / ".lock"
    with lockfile.open("a+b") as handle:
        os.chmod(lockfile, 0o600)
        if fcntl is not None:
            fcntl.flock(handle, fcntl.LOCK_EX)
        else:
            handle.seek(0)
            if handle.read(1) == b"":
                handle.seek(0)
                handle.write(b"0")
                handle.flush()
            handle.seek(0)
            msvcrt.locking(handle.fileno(), msvcrt.LK_LOCK, 1)
        try:
            yield
        finally:
            if fcntl is not None:
                fcntl.flock(handle, fcntl.LOCK_UN)
            else:
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)


def transition(directory, record, state, detail=None):
    event = {"at": timestamp(), "status": state}
    if detail:
        event["detail"] = detail
    record.setdefault("history", []).append(event)
    record["status"] = state
    write_json(Path(directory) / "proposal.json", record)
    return record


def recover(store):
    """Read-only recovery inventory. Never infer that an interrupted rename succeeded."""
    rows = []
    base = Path(store)
    if not base.is_dir():
        return rows
    for path in sorted(base.glob("*/proposal.json")):
        try:
            record = json.loads(path.read_text("utf-8"))
            status = record.get("status")
            if status not in ("applying", "rolling_back", "recovery_required"):
                continue
            destination = record.get("destination")
            target = Path(destination) if isinstance(destination, str) and destination else None
            exists = bool(target and target.exists())
            rows.append({"id": record.get("id"), "status": status,
                         "destination": destination, "destinationExists": exists,
                         "action": "manual_review_required"})
        except (OSError, ValueError, TypeError):
            rows.append({"id": path.parent.name, "status": "unreadable",
                         "action": "manual_review_required"})
    runs = base / "runs"
    if runs.is_dir():
        for path in sorted(runs.glob("*/run.json")):
            try:
                run = json.loads(path.read_text("utf-8"))
                if run.get("status") in ("interrupted", "stale", "blocked_on_dependency_copy"):
                    rows.append({"id": run.get("id"), "kind": "workflow",
                                 "status": run["status"], "action": "review_run_before_resume"})
            except (OSError, ValueError, TypeError):
                rows.append({"id": path.parent.name, "kind": "workflow",
                             "status": "unreadable", "action": "manual_review_required"})
    return rows
