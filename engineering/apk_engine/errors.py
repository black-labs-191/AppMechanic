"""Stable JSONL errors; no subprocess diagnostic or credential disclosure."""
from .operations import Cancelled, StageError
from .archive import ApkError

RECOVERY = {
    "APPROVAL_REQUIRED": "Review and explicitly approve the current proposal.",
    "STALE_REVISION": "Refresh the project catalog and create a new proposal.",
    "CANCELLED": "Original APK is preserved; restart the operation if needed.",
    "TOOL_FAILURE": "Check installed Android tools and the reported stage.",
    "INVALID_INPUT": "Inspect the APK and supported standalone package constraints.",
    "IO_FAILURE": "Check destination permissions, free space and file availability.",
    "INTERNAL_ERROR": "Consult the local application diagnostics; report the operation ID.",
}
def error_response(operation, error):
    if isinstance(error, Cancelled):
        code = "CANCELLED"
    elif isinstance(error, PermissionError):
        code = "APPROVAL_REQUIRED"
    elif isinstance(error, StageError):
        code = "TOOL_FAILURE"
    elif isinstance(error, OSError):
        code = "IO_FAILURE"
    elif isinstance(error, ApkError):
        msg = str(error).lower()
        code = "STALE_REVISION" if any(k in msg for k in ("stale", "changed", "mismatch", "revision")) else "INVALID_INPUT"
    elif isinstance(error, (ValueError, KeyError, TypeError)):
        code = "INVALID_INPUT"
    else:
        code = "INTERNAL_ERROR"
    # Deliberately avoid forwarding raw tool output, which may contain secrets.
    return {"status": "cancelled" if code == "CANCELLED" else "failed",
            "code": code, "operation": operation, "stage": getattr(error, "stage", operation),
            "errorType": type(error).__name__,
            "message": str(error)[:300] if code in ("INVALID_INPUT", "STALE_REVISION", "APPROVAL_REQUIRED", "CANCELLED") else RECOVERY[code],
            "recoverable": code != "INTERNAL_ERROR", "recovery": RECOVERY[code]}
