"""Android APK engine CLI; inspection is read-only, modifications require approval."""
import argparse
import getpass
import json
from pathlib import Path
import sys
from .archive import ApkError, validate
from .binary import inspect_binary
from .dex import inspect_dex
from .modify import plan, rebuild
from .importer import import_apk, check_standalone
from .recovery import failure
from .operations import StageError, Cancelled
from .tools import manifest, resources, verify, align_check

def main(argv=None):
    parser = argparse.ArgumentParser(description="AppMechanic authorized APK engine")
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("inspect", "import", "plan", "rebuild"):
        command = commands.add_parser(name)
        command.add_argument("apk", type=Path)
        if name == "import":
            command.add_argument("--workspace", type=Path, required=True)
        if name in ("plan", "rebuild"):
            command.add_argument("--changes", type=Path, required=True)
        if name == "rebuild":
            command.add_argument("--plan", type=Path, required=True)
            command.add_argument("--output", type=Path, required=True)
            command.add_argument("--keystore", type=Path, required=True)
            command.add_argument("--alias", required=True)
            command.add_argument("--approve", action="store_true")
    args = parser.parse_args(argv)
    try:
        if args.command == "import":
            result = import_apk(args.apk, args.workspace)
        elif args.command == "inspect":
            result = {"archive": validate(args.apk), "dex": inspect_dex(args.apk),
                      "binary": inspect_binary(args.apk),
                      "manifestDump": manifest(args.apk),
                      "resourceDump": resources(args.apk),
                      "signature": verify(args.apk)}
            try:
                align_check(args.apk)
                result["aligned"] = True
            except ApkError as error:
                result["aligned"] = False
                result["alignmentError"] = str(error)
        else:
            check_standalone(args.apk)
            changes = json.loads(args.changes.read_text(encoding="utf-8"))
            if args.command == "plan":
                result = plan(args.apk, changes)
            else:
                if not args.approve:
                    raise PermissionError("Rebuild requires --approve")
                request = json.loads(args.plan.read_text(encoding="utf-8"))
                if request.get("changes") != changes:
                    raise ApkError("Changes differ from approved plan")
                result = rebuild(args.apk, request, args.output, args.keystore,
                                 getpass.getpass("Keystore password: "), args.alias,
                                 getpass.getpass("Key password: "), True)
        print(json.dumps(result, indent=2))
        return 0
    except (ApkError, OSError, ValueError, KeyError, PermissionError, TypeError) as error:
        report = failure(error.stage if isinstance(error, StageError) else args.command, error)
        report["operation"] = args.command
        print(json.dumps(report), file=sys.stderr)
        return 1

if __name__ == "__main__":
    sys.exit(main())
