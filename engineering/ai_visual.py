"""Structured visual operations compiled to existing resource plans, not arbitrary code."""
from dataclasses import asdict
from engineering.project import Change, Project, ResourcePlan

SUPPORTED = {"set_text": "string", "set_color": "color"}


def compile_visual(root, commands):
    project = Project(root)
    if not isinstance(commands, list) or not 1 <= len(commands) <= 64:
        raise ValueError("Expected 1–64 visual commands")
    changes = []
    for command in commands:
        if not isinstance(command, dict) or set(command) != {"op", "file", "name", "value"}:
            raise ValueError("Visual command requires op, file, name, value")
        kind = SUPPORTED.get(command["op"])
        if not kind:
            raise ValueError("Unsupported visual operation")
        key = (command["file"], kind, command["name"])
        if key not in project.values:
            raise ValueError("Unknown visual resource")
        changes.append(Change(*key, project.values[key], command["value"]))
    plan = ResourcePlan(project.package, project.revision, tuple(changes))
    project.validate(plan)
    return {"tool": plan.tool, "project": plan.project, "revision": plan.revision,
            "changes": [asdict(c) for c in plan.changes]}
