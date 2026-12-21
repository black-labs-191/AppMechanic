"""AppMechanic AI CLI: analyze, review, approve, rollback, visual and workflows."""
import argparse
import json
from pathlib import Path
import sys

if not __package__:
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from engineering.ai_automation import create_run, resume, cancel_run, load_run
from engineering.ai_provider import DEFAULT_ENDPOINT, ProviderError
from engineering.ai_proposals import approve, cancel, review, rollback, fingerprint
from engineering.ai_transactions import recover
from engineering.ai_visual import compile_visual
from engineering.project import Project, Change, ResourcePlan
from dataclasses import asdict

DEFAULT_STORE = Path("out/ai-proposals")


def resource_plan(root, edits):
    project = Project(root)
    if not isinstance(edits, list) or not 1 <= len(edits) <= 64:
        raise ValueError("Expected 1–64 resource edits")
    changes = []
    for item in edits:
        if not isinstance(item, dict) or set(item) != {"file", "kind", "name", "after"}:
            raise ValueError("Expected file, kind, name, after")
        key = (item["file"], item["kind"], item["name"])
        if key not in project.values:
            raise ValueError("Unknown resource")
        changes.append(Change(*key, project.values[key], item["after"]))
    plan = ResourcePlan(project.package, project.revision, tuple(changes))
    project.validate(plan)
    return {"tool": plan.tool, "project": plan.project, "revision": plan.revision,
            "changes": [asdict(c) for c in plan.changes]}


def main():
    parser = argparse.ArgumentParser(description="Approval-gated AppMechanic AI automation")
    parser.add_argument("--source", type=Path)
    parser.add_argument("--store", type=Path, default=DEFAULT_STORE)
    parser.add_argument("--model", default="gpt-4.1")
    parser.add_argument("--endpoint", default=DEFAULT_ENDPOINT)
    commands = parser.add_mutually_exclusive_group(required=True)
    for flag in ("analyze", "workflow", "resource-commands", "visual-commands"):
        commands.add_argument("--" + flag, type=Path)
    for flag in ("review", "diff", "apply", "rollback", "cancel", "resume", "cancel-run", "run-status"):
        commands.add_argument("--" + flag)
    commands.add_argument("--recover", action="store_true")
    parser.add_argument("--destination", type=Path)
    parser.add_argument("--approve", action="store_true")
    parser.add_argument("--review-fingerprint", help="SHA-256 fingerprint from a fresh --diff review")
    args = parser.parse_args()
    if any((args.analyze, args.workflow, args.resource_commands, args.visual_commands)) and not args.source:
        parser.error("--source is required")
    if args.analyze or args.workflow:
        data = json.loads((args.analyze or args.workflow).read_text("utf-8"))
        if args.analyze:
            if not isinstance(data, dict) or set(data) != {"files", "instruction"}:
                raise ValueError("Expected files and instruction")
            steps = [{"id": "review", "files": data["files"], "instruction": data["instruction"], "depends_on": []}]
        else:
            steps = data
        run = create_run(args.source, steps, args.store, args.model, args.endpoint)
        result = resume(args.store, run["id"])
    elif args.resource_commands:
        result = resource_plan(args.source, json.loads(args.resource_commands.read_text("utf-8")))
    elif args.visual_commands:
        result = compile_visual(args.source, json.loads(args.visual_commands.read_text("utf-8")))
    elif args.review or args.diff:
        result = review(args.store, args.review or args.diff, include_diff=True)
        result = {**result, "review_fingerprint": fingerprint(result)}
    elif args.apply:
        if not args.approve or not args.destination or not args.review_fingerprint:
            raise PermissionError("Applying requires --approve, --destination and --review-fingerprint")
        result = approve(args.store, args.apply, args.destination, args.review_fingerprint)
    elif args.rollback:
        if not args.approve:
            raise PermissionError("Rollback requires --approve")
        result = rollback(args.store, args.rollback)
    elif args.cancel:
        result = cancel(args.store, args.cancel)
    elif args.resume:
        result = resume(args.store, args.resume)
    elif args.cancel_run:
        result = cancel_run(args.store, args.cancel_run)
    elif args.run_status:
        _, result = load_run(args.store, args.run_status)
    else:
        result = recover(args.store)
    print(json.dumps(result, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError, PermissionError, ProviderError) as error:
        sys.exit(str(error))
