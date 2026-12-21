"""Non-destructive backup selection and recovery planning."""
from pathlib import Path
from .archive import verify_project, ProjectFormatError
from .history import read_history

def inspect_backups(paths, project_id=None):
    rows = []
    for item in paths:
        path = Path(item)
        try:
            manifest = verify_project(path)
            if project_id is not None and manifest["project_id"] != project_id:
                raise ProjectFormatError("Project identity mismatch")
            rows.append({"path": str(path), "valid": True, "project_id": manifest["project_id"],
                         "revision": manifest["revision"], "files": len(manifest["files"])})
        except (OSError, ValueError) as error:
            rows.append({"path": str(path), "valid": False, "reason": str(error)})
    return rows

def recovery_plan(backups, history_path, project_id):
    if not isinstance(project_id, str) or not project_id:
        raise ValueError("Project identity required")
    ledger = read_history(history_path)
    candidates = [row for row in inspect_backups(backups, project_id) if row["valid"]]
    candidates.sort(key=lambda row: (row["revision"], row["path"]), reverse=True)
    return {"project_id": project_id, "ledger_revision": len(ledger),
            "ledger_head": ledger[-1]["hash"] if ledger else "0" * 64,
            "candidates": candidates, "recommended": candidates[0] if candidates else None,
            "policy": "Restore to a new directory only; preserve original and ledger"}
