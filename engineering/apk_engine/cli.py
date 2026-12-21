"""Android APK engine CLI. No device installation or code execution from APKs."""
import argparse
import json
from pathlib import Path
import sys
from .archive import ApkError, validate
from .dex import inspect_dex
from .modify import plan, rebuild
from .tools import manifest, resources, verify, align_check

def main(argv=None):
    parser = argparse.ArgumentParser(description="AppMechanic authorized APK engine")
    command = parser.add_subparsers(dest="command", required=True)
    for name in ("inspect", "plan", "rebuild"):
        p = command.add_parser(name)
        p.add_argument("apk", type=Path)
        if name in ("plan", "rebuild"):
            p.add_argument("--changes", type=Path, required=True, help="JSON array of resource edits")
        if name == "rebuild":
            p.add_argument("--plan", type=Path, required=True)
            p.add_argument("--output", type=Path, required=True)
            p.add_argument("--keystore", type=Path, required=True)
            p.add_argument("--alias", required=True)
            p.add_argument("--approve", action="store_true")
    args = parser.parse_args(argv)
    try:
        if args.command == "inspect":
            result = {"archive": validate(args.apk), "dex": inspect_dex(args.apk),
                      "manifest": manifest(args.apk), "resources": resources(args.apk),
                      "signature": verify(args.apk)}
            try:
                align_check(args.apk)
                result["aligned"] = True
            except ApkError:
                result["aligned"] = False
        else:
            changes = json.loads(args.changes.read_text(encoding="utf-8"))
            if args.command == "plan":
                result = plan(args.apk, changes)
            else:
                import getpass
                request = json.loads(args.plan.read_text(encoding="utf-8"))
                if request["changes"] != changes:
                    raise ApkError("Changes differ from approved plan")
                result = rebuild(args.apk, request, args.output, args.keystore,
                                 getpass.getpass("Keystore password: "), args.alias,
                                 getpass.getpass("Key password: "), args.approve)
        print(json.dumps(result, indent=2))
        return 0
    except (ApkError, OSError, ValueError, KeyError, PermissionError) as exc:
        print(json.dumps({"status": "failed", "error": str(exc)}), file=sys.stderr)
        return 1

if __name__ == "__main__":
    sys.exit(main())
