"""Cooperative cross-process project locks with explicit ownership.

Locks must be honored by all native writers. Never auto-steal a stale lock.
"""
import json
import os
from pathlib import Path
import socket
import time
import uuid

class ProjectBusyError(RuntimeError):
    pass

class ProjectLock:
    def __init__(self, workspace):
        self.workspace = Path(workspace)
        self.path = self.workspace / ".appmechanic-write.lock"
        self.token = None

    def acquire(self):
        self.workspace.mkdir(parents=True, exist_ok=True)
        token = uuid.uuid4().hex
        try:
            self.path.mkdir(mode=0o700)
        except FileExistsError as exc:
            raise ProjectBusyError("Workspace is locked; inspect owner before recovery") from exc
        try:
            info = {"token": token, "pid": os.getpid(), "host": socket.gethostname(),
                    "created_unix": int(time.time())}
            (self.path / "owner.json").write_text(json.dumps(info, sort_keys=True), encoding="utf-8")
            self.token = token
            return info
        except BaseException:
            try:
                (self.path / "owner.json").unlink(missing_ok=True)
                self.path.rmdir()
            finally:
                raise

    def release(self):
        if self.token is None:
            return
        try:
            info = json.loads((self.path / "owner.json").read_text(encoding="utf-8"))
            if info.get("token") != self.token:
                raise ProjectBusyError("Lock ownership changed; refusing to release")
            (self.path / "owner.json").unlink()
            self.path.rmdir()
            self.token = None
        except FileNotFoundError as exc:
            raise ProjectBusyError("Lock disappeared; ownership uncertain") from exc

    def __enter__(self):
        self.acquire()
        return self

    def __exit__(self, kind, value, traceback):
        self.release()

def inspect_lock(workspace):
    path = Path(workspace) / ".appmechanic-write.lock"
    if not path.exists():
        return {"locked": False}
    try:
        info = json.loads((path / "owner.json").read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {"locked": True, "owner": None, "recovery": "manual review"}
    return {"locked": True, "owner": info, "recovery": "manual review"}
