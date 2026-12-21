"""Append-only revision ledger with stale-write detection and hash chaining."""
import hashlib
import json
import os
from pathlib import Path
import tempfile


class HistoryError(ValueError):
    pass


def _encode(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode()


def _sha(value):
    return hashlib.sha256(_encode(value)).hexdigest()


def read_history(path):
    path = Path(path)
    if not path.exists():
        return []
    result = []
    previous = "0" * 64
    with path.open("r", encoding="utf-8") as source:
        for number, line in enumerate(source, 1):
            try:
                record = json.loads(line)
            except json.JSONDecodeError as exc:
                raise HistoryError("Malformed ledger entry") from exc
            if not isinstance(record, dict) or set(record) != {"revision", "parent_hash", "payload", "hash"}:
                raise HistoryError("Invalid ledger schema")
            content = {key: record[key] for key in ("revision", "parent_hash", "payload")}
            if (type(record["revision"]) is not int or record["revision"] != number
                    or record["parent_hash"] != previous or record["hash"] != _sha(content)
                    or not isinstance(record["payload"], dict)):
                raise HistoryError("Revision chain is inconsistent")
            previous = record["hash"]
            result.append(record)
    return result


def append_revision(path, expected_revision, payload):
    """Single-writer ledger; caller must provide an exclusive project lock.

    A full replacement of the ledger prevents partial-line publication.
    """
    if type(expected_revision) is not int or expected_revision < 0:
        raise HistoryError("Invalid expected revision")
    if not isinstance(payload, dict):
        raise HistoryError("Payload must be a mapping")
    path = Path(path)
    records = read_history(path)
    if len(records) != expected_revision:
        raise HistoryError("Stale revision; reload before applying changes")
    previous = records[-1]["hash"] if records else "0" * 64
    content = {"revision": expected_revision + 1, "parent_hash": previous, "payload": payload}
    records.append({**content, "hash": _sha(content)})
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, temp = tempfile.mkstemp(prefix=".history-", dir=path.parent)
    try:
        with os.fdopen(fd, "wb") as target:
            for record in records:
                target.write(_encode(record) + b"\n")
            target.flush()
            os.fsync(target.fileno())
        os.replace(temp, path)
    finally:
        if os.path.exists(temp):
            os.unlink(temp)
    return records[-1]
