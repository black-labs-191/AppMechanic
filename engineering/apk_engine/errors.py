"""Stable error codes for UI clients; never expose credentials."""
from .operations import Cancelled, StageError

RECOVERY = {
    "APPROVAL_REQUIRED": "Display the current proposal and obtain explicit operator approval.",
    "STALE_REVISION": "Reload the project and generate a new proposal.",
    "CANCELLED": "The original APK is preserved. Retry when ready.",
    "TOOL_FAILURE": "Review the failed stage, installed SDK tools and the APK compatibility.",
    "INVALID_INPUT": "Check input APK integrity and supported standalone APK format.",
    "IO_FAILURE": "Check disk space, permissions and the selected output path.",
}
def error_response(operation, error):
    message = str(error)
    if isinstance(error, Cancelled):
        code = "CANCELLED"
    elif isinstance(error, PermissionError):
        code = "APPROVAL_REQUIRED"
    elif isinstance(error, StageError):
        code = "TOOL_FAILURE"
    elif isinstance(error, OSError):
        code = "IO_FAILURE"
    elif "stale" in message.lower() or "changed" in message.lower() or "mismatch" in message.lower():
        code = "STALE_REVISION"
    else:
        code = "INVALID_INPUT"
    return {"status": "cancelled" if code == "CANCELLED" else "failed",
            "code": code, "operation": operation,
            "stage": getattr(error, "stage", operation),
            "errorType": type(error).__name__, "message": message[-1200:],
            "recoverable": True, "recovery": RECOVERY[code]}
