"""Trusted local JSON-lines process host for Windows AppMechanic.

The parent application owns this child process, its stdin/stdout, and user authorization.
Do not expose this process on a public socket or pass provider credentials in JSON.
"""
import json
import os
import sys

from engineering.ai_bridge import AIBridge
from engineering.ai_provider import DEFAULT_ENDPOINT

MAX_LINE = 256 * 1024


def main():
    store = os.environ.get("APPMECHANIC_AI_STORE")
    if not store:
        raise SystemExit("APPMECHANIC_AI_STORE must be configured")
    bridge = AIBridge(store, model=os.environ.get("APPMECHANIC_AI_MODEL", "gpt-4.1"),
                      endpoint=os.environ.get("APPMECHANIC_AI_ENDPOINT", DEFAULT_ENDPOINT))
    while True:
        line = sys.stdin.buffer.readline(MAX_LINE + 1)
        if not line:
            break
        if len(line) > MAX_LINE or not line.endswith(b"\n"):
            raise SystemExit("AI host input exceeds allowed message size")
        try:
            request = json.loads(line)
            response = bridge.dispatch(request)
        except (ValueError, UnicodeError, TypeError):
            response = {"ok": False, "error": {"code": "invalid_request",
                        "message": "Invalid JSON request", "retryable": False}}
        sys.stdout.write(json.dumps(response, ensure_ascii=False, separators=(",", ":")) + "\n")
        sys.stdout.flush()


if __name__ == "__main__":
    main()
