"""Policy-enforced staging for cross-platform portable exports."""
from pathlib import Path
import os
import re
import shutil
import tempfile
from .archive import export_project, _safe_path, ProjectFormatError, MAX_TOTAL, MAX_FILES

FORBIDDEN = re.compile(
    r"(^|/)(?:\.env(?:\..*)?|id_rsa|id_ed25519|credentials(?:\.json)?|"
    r"secrets?(?:\..*)?|.*\.(?:jks|keystore|p12|pfx|pem|key))$",
    re.IGNORECASE,
)

def export_selected(source, destination, project_id, revision, paths):
    """Export only explicitly selected files; reject symlinks and credential names.

    This is a policy boundary, not content-based secret detection. Native
    adapters must additionally inspect their own metadata for credentials.
    """
    source = Path(source).resolve(strict=True)
    if not source.is_dir():
        raise ProjectFormatError("Source must be a directory")
    if not isinstance(paths, (list, tuple)) or not paths or len(paths) > MAX_FILES:
        raise ProjectFormatError("Explicit nonempty file allowlist required")
    names = []
    total = 0
    for name in paths:
        name = _safe_path(name)
        if name in names or FORBIDDEN.search(name):
            raise ProjectFormatError("Duplicate or prohibited export path")
        path = source.joinpath(*name.split("/"))
        if not path.is_file() or path.is_symlink() or not path.resolve().is_relative_to(source):
            raise ProjectFormatError("Unsafe export source")
        total += path.stat().st_size
        if total > MAX_TOTAL:
            raise ProjectFormatError("Export exceeds size limits")
        names.append(name)
    with tempfile.TemporaryDirectory(prefix="appmechanic-export-") as temporary:
        stage = Path(temporary)
        for name in names:
            original = source.joinpath(*name.split("/"))
            target = stage.joinpath(*name.split("/"))
            target.parent.mkdir(parents=True, exist_ok=True)
            with original.open("rb") as src, target.open("xb") as dst:
                shutil.copyfileobj(src, dst, length=1024 * 1024)
        return export_project(stage, destination, project_id, revision)
