"""AI-assisted analysis and approved automation for existing source modules."""
import argparse
from dataclasses import asdict
import json
from pathlib import Path
import sys

if not __package__:
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from engineering.ai_provider import request_ai
from engineering.ai_proposals import approve, load, rollback, save_proposal
from engineering.ai_security import context
from engineering.project import Change, Project, ResourcePlan

DEFAULT_STORE = Path("out/ai-proposals")


def resource_plan(root, edits):
    """Convert reviewed visual resource commands to the existing build-plan format."""
    project = Project(root)
    changes = []
    if not isinstance(edits, list) or not 1 <= len(edits) <= 64:
        raise ValueError("Expected 1–64 resource edits")
    for item in edits:
        if not isinstance(item, dict) or set(item) != {"file", "kind", "name", "after"}:
            raise ValueError("Expected file, kind, name, after")
        key = (item["file"], item["kind"], item["name"])
        if key not in project.values:
            raise ValueError("Unknown resource: " + str(key))
        changes.append(Change(*key, project.values[key], item["after"]))
    plan = ResourcePlan(project.package, project.revision, tuple(changes))
    project.validate(plan)
    return {"tool": plan.tool, "project": plan.project, "revision": plan.revision,
            "changes": [asdict(change) for change in plan.changes]}


def workflow(root, steps, store, model, endpoint):
    """Sequential analysis only. Each proposal remains pending until separately approved."""
    if not isinstance(steps, list) or not 1 <= len(steps) <= 10:
        raise ValueError("Workflow requires 1–10 steps")
    results = []
    for step in steps:
        if not isinstance(step, dict) or set(step) != {"files", "instruction"}:
            raise ValueError("Each step requires files and instruction")
        selected = context(root, step["files"])
        response = request_ai(selected, step["instruction"], model, endpoint)
        record = save_proposal(root, response, step["files"], store)
        results.append({"id": record["id"], "summary": response["summary"],
                        "findings": response["findings"], "changes": len(response["changes"]),
                        "status": "pending"})
    return results


def main():
    parser = argparse.ArgumentParser(description="AppMechanic opt-in AI review and approval")
    parser.add_argument("--source", type=Path)
    parser.add_argument("--store", type=Path, default=DEFAULT_STORE)
    parser.add_argument("--model", default="gpt-4.1")
    parser.add_argument("--endpoint", default="https://api.openai.com/v1/responses")
    commands = parser.add_mutually_exclusive_group(required=True)
    commands.add_argument("--analyze", type=Path, help="JSON: files[], instruction")
    commands.add_argument("--workflow", type=Path, help="JSON array of analysis steps")
    commands.add_argument("--resource-commands", type=Path, help="JSON array of resource changes")
    commands.add_argument("--review", help="Proposal ID")
    commands.add_argument("--apply", help="Proposal ID")
    commands.add_argument("--rollback", help="Proposal ID")
    parser.add_argument("--destination", type=Path)
    parser.add_argument("--approve", action="store_true")
    args = parser.parse_args()
    if args.analyze or args.workflow or args.resource_commands:
        if not args.source:
            parser.error("--source is required")
    if args.analyze:
        data = json.loads(args.analyze.read_text("utf-8"))
        if not isinstance(data, dict) or set(data) != {"files", "instruction"}:
            raise ValueError("Expected files and instruction")
        result = workflow(args.source, [data], args.store, args.model, args.endpoint)[0]
    elif args.workflow:
        result = workflow(args.source, json.loads(args.workflow.read_text("utf-8")),
                          args.store, args.model, args.endpoint)
    elif args.resource_commands:
        result = resource_plan(args.source, json.loads(args.resource_commands.read_text("utf-8")))
    elif args.review:
        _, result = load(args.store, args.review)
    elif args.apply:
        if not args.approve or not args.destination:
            raise PermissionError("Applying requires --approve and --destination")
        result = approve(args.store, args.apply, args.destination)
    else:
        if not args.approve:
            raise PermissionError("Rollback requires --approve")
        result = rollback(args.store, args.rollback)
    print(json.dumps(result, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError, PermissionError) as error:
        sys.exit(str(error))
