"""Dependency-aware, resumable AI review workflows. No unapproved edits execute."""
import json
from pathlib import Path
import uuid

from engineering.ai_provider import request_ai, ProviderError
from engineering.ai_proposals import load, save_proposal
from engineering.ai_security import project_context
from engineering.ai_transactions import locked, timestamp, write_json
from engineering.project import Project

MAX_STEPS = 10


def validate_steps(steps):
    if not isinstance(steps, list) or not 1 <= len(steps) <= MAX_STEPS:
        raise ValueError("Workflow requires 1–10 steps")
    names = set()
    for step in steps:
        if not isinstance(step, dict) or set(step) != {"id", "files", "instruction", "depends_on"}:
            raise ValueError("Step requires id, files, instruction, depends_on")
        name, deps = step["id"], step["depends_on"]
        if not isinstance(name, str) or not name.isidentifier() or len(name) > 48 or name in names:
            raise ValueError("Duplicate or invalid step ID")
        if not isinstance(deps, list) or len(deps) > 1 or len(set(deps)) != len(deps) or any(dep not in names for dep in deps):
            raise ValueError("Dependencies must reference earlier steps without duplicates")
        if not isinstance(step["instruction"], str) or not 1 <= len(step["instruction"]) <= 4000:
            raise ValueError("Invalid instruction")
        if not isinstance(step["files"], list) or not 1 <= len(step["files"]) <= 12:
            raise ValueError("Invalid file selection")
        names.add(name)
    return steps


def create_run(root, steps, store, model, endpoint):
    validate_steps(steps)
    project = Project(Path(root))
    # Validate every selected file before any remote transmission.
    for step in steps:
        project_context(project.root, step["files"])
    identifier = uuid.uuid4().hex
    directory = Path(store) / "runs" / identifier
    directory.mkdir(parents=True, exist_ok=False, mode=0o700)
    record = {"id": identifier, "status": "pending", "source": str(project.root),
              "project": project.package, "revision": project.revision,
              "model": model, "endpoint": endpoint, "steps": steps,
              "results": {}, "created": timestamp(), "events": []}
    write_json(directory / "run.json", record)
    return record


def load_run(store, identifier):
    if not isinstance(identifier, str) or len(identifier) != 32 or any(c not in "0123456789abcdef" for c in identifier):
        raise ValueError("Invalid run ID")
    directory = Path(store) / "runs" / identifier
    return directory, json.loads((directory / "run.json").read_text("utf-8"))


def resume(store, identifier):
    directory, _ = load_run(store, identifier)
    with locked(directory):
        _, run = load_run(store, identifier)
        if (directory / "cancel").exists() and run["status"] != "completed":
            run["status"] = "cancelled"
            run["events"].append({"at": timestamp(), "event": "cancelled"})
            write_json(directory / "run.json", run)
            return run
        if run["status"] in ("cancelled", "completed", "stale"):
            return run
        project = Project(Path(run["source"]))
        if project.revision != run["revision"] or project.package != run["project"]:
            run["status"] = "stale"
            run["events"].append({"at": timestamp(), "event": "source_revision_changed"})
            write_json(directory / "run.json", run)
            return run
        # Reconcile approvals before checking downstream dependencies.
        for item in run["results"].values():
            _, proposal = load(store, item["proposal"])
            item["status"] = proposal["status"]
        for step in run["steps"]:
            name = step["id"]
            if name in run["results"]:
                continue
            if (directory / "cancel").exists():
                run["status"] = "cancelled"
                run["events"].append({"at": timestamp(), "event": "cancelled"})
                write_json(directory / "run.json", run)
                return run
            dependencies = [run["results"].get(dep) for dep in step["depends_on"]]
            if any(not dep or dep.get("status") != "applied" for dep in dependencies):
                continue
            try:
                # Each dependent step reads the approved derived project copy.
                # A single parent avoids ambiguous merging of independent copies.
                step_root = project.root
                if step["depends_on"]:
                    parent = run["results"][step["depends_on"][0]]
                    _, approved = load(store, parent["proposal"])
                    step_root = Path(approved["destination"])
                    derived = Project(step_root)
                    if derived.revision != approved["appliedRevision"] or derived.package != run["project"]:
                        raise ValueError("Approved dependency copy is stale or modified")
                selected = project_context(step_root, step["files"])
                response = request_ai(selected, step["instruction"], run["model"], run["endpoint"],
                                      cancelled=lambda: (directory / "cancel").exists())
                if (directory / "cancel").exists():
                    run["status"] = "cancelled"
                    run["events"].append({"at": timestamp(), "event": "cancelled_before_proposal"})
                    write_json(directory / "run.json", run)
                    return run
                proposal = save_proposal(step_root, response, step["files"], store)
                run["results"][name] = {"proposal": proposal["id"], "status": "pending"}
                run["events"].append({"at": timestamp(), "step": name, "event": "proposal_created"})
            except ProviderError as error:
                run["events"].append({"at": timestamp(), "step": name, "event": error.code,
                                      "retryable": error.retryable})
                run["status"] = "cancelled" if error.code == "cancelled" else "interrupted"
                write_json(directory / "run.json", run)
                return run
            except (ValueError, OSError) as error:
                run["events"].append({"at": timestamp(), "step": name, "event": "validation_or_io_error"})
                run["status"] = "interrupted"
                write_json(directory / "run.json", run)
                return run
            write_json(directory / "run.json", run)
        # Refresh the states of approved proposals. Dependencies are never auto-approved.
        for name, item in run["results"].items():
            _, proposal = load(store, item["proposal"])
            item["status"] = proposal["status"]
        run["status"] = "completed" if len(run["results"]) == len(run["steps"]) and all(
            item["status"] == "applied" for item in run["results"].values()) else "waiting_for_approval"
        write_json(directory / "run.json", run)
        return run


def cancel_run(store, identifier):
    directory, _ = load_run(store, identifier)
    (directory / "cancel").touch()
    with locked(directory):
        _, run = load_run(store, identifier)
        if run["status"] != "completed":
            run["status"] = "cancelled"
            run["events"].append({"at": timestamp(), "event": "cancelled"})
            write_json(directory / "run.json", run)
        return run
