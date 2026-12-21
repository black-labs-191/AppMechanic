"""Bounded, explicit source disclosure. Treat AI input and output as hostile data."""
import hashlib
import json
import re
from pathlib import Path

MAX_FILE = 48 * 1024
MAX_CONTEXT = 120 * 1024
ALLOWED = {".java", ".kt", ".xml", ".json", ".txt", ".md"}
PATH = re.compile(r"^[A-Za-z0-9_./-]{1,240}$")
SENSITIVE_PATH = re.compile(r"(?i)(^|/)(\.env(?:\..*)?|[^/]*\.(?:pem|key|p12|jks|keystore)|[^/]*(?:secret|credential|token|password|local\.properties)[^/]*)$")
SECRET = re.compile(r"(?im)(\b(?:api[_-]?key|secret|password|authorization|bearer|private[_-]?key|client[_-]?secret|access[_-]?token)\b\s*[:=]\s*)[^\s,;]+")
TOKEN = re.compile(r"(?i)(sk-[A-Za-z0-9_-]{12,}|gh[pousr]_[A-Za-z0-9_]{20,}|-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----)")
HIGH_ENTROPY = re.compile(r"(?i)\b(?:AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,}|xox[baprs]-[A-Za-z0-9-]{20,})\b")


def sha(data):
    return hashlib.sha256(data).hexdigest()


def canonical(root, name):
    if (not isinstance(name, str) or not PATH.fullmatch(name) or name.startswith("/")
            or any(part in ("", ".", "..") for part in name.split("/"))
            or SENSITIVE_PATH.search(name)):
        raise ValueError("Unsafe or sensitive project path")
    base = Path(root).resolve(strict=True)
    path = base / name
    if any(part.is_symlink() for part in [base, *(base / "/".join(name.split("/")[:i]) for i in range(1, len(name.split("/")) + 1))]):
        raise ValueError("Symlink source is unsupported")
    if not path.resolve(strict=True).is_relative_to(base) or not path.is_file():
        raise ValueError("Source file outside project")
    if path.suffix.lower() not in ALLOWED or path.stat().st_size > MAX_FILE:
        raise ValueError("Unsupported or oversized source file")
    return path


def read_source(root, name):
    path = canonical(root, name)
    data = path.read_bytes()
    if len(data) > MAX_FILE or b"\0" in data:
        raise ValueError("Unsupported or changed source file")
    return data.decode("utf-8", "strict"), sha(data)


def redact(value):
    return HIGH_ENTROPY.sub("[REDACTED]", TOKEN.sub("[REDACTED]", SECRET.sub(r"\1[REDACTED]", value)))


def context(root, names):
    if not isinstance(names, list) or not 1 <= len(names) <= 12 or len(set(names)) != len(names):
        raise ValueError("Select 1–12 unique source files")
    items, total = [], 0
    for name in names:
        content, checksum = read_source(root, name)
        cleaned = redact(content)
        if cleaned != content:
            raise ValueError("Selected file contains sensitive content; omit it rather than transmitting or editing a redacted copy")
        total += len(cleaned.encode("utf-8"))
        if total > MAX_CONTEXT:
            raise ValueError("AI context exceeds 120 KiB")
        items.append({"path": name, "sha256": checksum, "content": cleaned})
    return items


def project_context(root, names):
    """Only explicit files are transmitted; project metadata has no directory listing."""
    from engineering.project import Project
    project = Project(Path(root))
    selected = context(project.root, names)
    return {"project": {"package": project.package, "revision": project.revision,
                        "minSdk": project.minimum, "selectedCount": len(selected)},
            "files": selected}


def strict_json(text):
    if not isinstance(text, str) or len(text.encode("utf-8")) > 256 * 1024:
        raise ValueError("Invalid or oversized AI response")
    value = json.loads(text)
    if not isinstance(value, dict):
        raise ValueError("AI response must be a JSON object")
    return value
