"""Cancellation, bounded subprocesses, and stage-aware recoverable errors."""
import os
import subprocess
import threading
import time
from .archive import ApkError

class Cancelled(ApkError):
    pass

class StageError(ApkError):
    def __init__(self, stage, reason):
        self.stage = stage
        super().__init__(str(reason))

class Cancellation:
    def __init__(self):
        self._event = threading.Event()
    def cancel(self):
        self._event.set()
    def check(self):
        if self._event.is_set():
            raise Cancelled("Operation cancelled")

def run(args, *, stage, cancellation=None, timeout=300, env=None, cwd=None):
    """No shell; stop child processes on cancellation/timeout; limit diagnostics."""
    if cancellation: cancellation.check()
    try:
        process = subprocess.Popen([str(arg) for arg in args], stdin=subprocess.DEVNULL,
                                   stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                   cwd=cwd, env=env, start_new_session=(os.name != "nt"))
    except OSError as exc:
        raise StageError(stage, "Unable to start tool: " + str(exc)) from exc
    deadline = time.monotonic() + timeout
    output = bytearray()
    try:
        while True:
            if cancellation: cancellation.check()
            if time.monotonic() > deadline:
                raise StageError(stage, "Tool timed out")
            try:
                data, _ = process.communicate(timeout=0.25)
                output.extend(data[-1024 * 1024:])
                break
            except subprocess.TimeoutExpired:
                continue
        if process.returncode:
            raise StageError(stage, "Tool exited %s: %s" %
                             (process.returncode, output.decode("utf-8", "replace")[-2000:]))
        return output.decode("utf-8", "replace")
    except BaseException:
        if process.poll() is None:
            process.kill()
            process.communicate()
        raise
