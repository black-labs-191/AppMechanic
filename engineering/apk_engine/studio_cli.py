"""JSON-line Studio integration entry point; secrets never accepted in JSON requests."""
import argparse
import getpass
import hashlib
import json
import sys
import signal
from .studio import create_project, catalog, select_changes, approve_plan, export_project
from .recovery import failure
from .operations import StageError, Cancelled, Cancellation
from .errors import error_response
from .identity import proposal_id

def main(argv=None):
    parser = argparse.ArgumentParser(description="AppMechanic Studio APK bridge")
    sub = parser.add_subparsers(dest="action", required=True)
    create = sub.add_parser("create")
    create.add_argument("apk")
    create.add_argument("folder")
    for action in ("catalog", "select", "approve", "export"):
        cmd = sub.add_parser(action)
        cmd.add_argument("folder")
        if action == "select":
            cmd.add_argument("--changes", required=True)
        if action == "approve":
            cmd.add_argument("--fingerprint", required=True)
        if action == "export":
            cmd.add_argument("--output", required=True)
            cmd.add_argument("--keystore", required=True)
            cmd.add_argument("--alias", required=True)
    args = parser.parse_args(argv)
    def progress(event):
        print(json.dumps({"event": "progress", **event}), flush=True)
    try:
        if args.action == "create":
            result = create_project(args.apk, args.folder)
        elif args.action == "catalog":
            result = catalog(args.folder)
        elif args.action == "select":
            changes = json.loads(open(args.changes, encoding="utf-8").read())
            result = select_changes(args.folder, changes)
            result = {"plan": result, "proposalId": proposal_id(result), "fingerprint": hashlib.sha256(
                json.dumps(result, sort_keys=True, separators=(",", ":")).encode()).hexdigest()}
        elif args.action == "approve":
            result = approve_plan(args.folder, args.fingerprint)
        else:
            progress({"stage": "credentials", "status": "required"})
            store = getpass.getpass("Keystore password: ")
            key = getpass.getpass("Key password: ")
            token = Cancellation()
            def cancel_signal(signum, frame):
                token.cancel()
            signal.signal(signal.SIGINT, cancel_signal)
            if hasattr(signal, "SIGTERM"):
                signal.signal(signal.SIGTERM, cancel_signal)
            result = export_project(args.folder, args.output, args.keystore, store,
                                    args.alias, key, cancellation=token, progress=progress)
        print(json.dumps({"event": "result", "data": result}), flush=True)
        return 0
    except Exception as error:
        report = error_response(args.action, error)
        print(json.dumps({"event": "error", **report}), flush=True)
        return 1

if __name__ == "__main__":
    sys.exit(main())
