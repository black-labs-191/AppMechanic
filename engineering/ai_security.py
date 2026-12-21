"""Safety boundary for AI source review: bounded, opt-in disclosure and immutable plans."""
import hashlib
import json
import re
from pathlib import Path

MAX_FILE = 48 * 1024
MAX_CONTEXT = 120 * 1024
ALLOWED = {".java", ".kt", ".xml", ".json", ".txt", ".md"}
SECRET = re.compile(r"(?i)(api[_-]?key|secret|password|authorization|bearer|private[_-]?key|client[_-]?secret)\s*[:=]\s*[^\s,;]+")
TOKEN = re.compile(r"(?i)(sk-[A-Za-z0-9_-]{12,}|gh[pousr]_[A-Za-z0-9_]{20,}|-----BEGIN [A-Z ]*PRIVATE KEY-----)")
PATH = re.compile(r"^[A-Za-z0-9_./-]{1,240}$")


def canonical(root, name):
    if not isinstance(name, str) or not PATH.fullmatch(name) or name.startswith("/") or any(p in (".", "..") for p in name.split("/")):
        raise ValueError("Invalid relative project path")
    base = Path(root).resolve(strict=True)
    path = base / name
    if path.is_symlink() or not path.resolve().is_relative_to(base) or not path.is_file():
        raise ValueError("File outside project or unsupported link")
    if path.suffix.lower() not in ALLOWED or path.stat().st_size > MAX_FILE:
        raise ValueError("Unsupported or oversized source file")
    return path


def sha(data):
    return hashlib.sha256(data).hexdigest()


def read_source(root, name):
    data = canonical(root, name).read_bytes()
    if b"\0" in data:
        raise ValueError("Binary source is unsupported")
    return data.decode("utf-8", "strict"), sha(data)


def redact(value):
    return TOKEN.sub("[REDACTED]", SECRET.sub("[REDACTED]", value))


def context(root, names):
    if not isinstance(names, list) or not 1 <= len(names) <= 12 or len(set(names)) != len(names):
        raise ValueError("Select 1 to 12 unique files")
    items = []
    total = 0
    for name in names:
        content, checksum = read_source(root, name)
        cleaned = redact(content)
        total += len(cleaned.encode("utf-8"))
        if total > MAX_CONTEXT:
            raise ValueError("Context exceeds 120 KiB")
        items.append(dict(path=name, sha256=checksum, content=cleaned))
    return items


def strict_json(text):
    if not isinstance(text, str) or len(text) > 128000:
        raise ValueError("Invalid or oversized AI response")
    value = json.loads(text)
    if not isinstance(value, dict):
        raise ValueError("AI response must be a JSON object")
    return value
