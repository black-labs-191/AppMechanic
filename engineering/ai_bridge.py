"""JSON integration boundary for Android and Windows clients.

Transport-neutral request/response dictionaries. The UI must display proposal
diffs and require explicit user action before invoking apply or rollback.
"""
from dataclasses import dataclass
from pathlib import Path

from engineering.ai_proposals import approve, cancel, review, rollback, fingerprint
from engineering.ai_visual_intent import suggest, targets
from engineering.ai_resource_proposal import from_plan
from engineering.ai_automation import create_run, resume, cancel_run, load_run
from engineering.ai_provider import DEFAULT_ENDPOINT
from engineering.ai_security import project_context
from engineering.ai_provider import request_ai
from engineering.ai_proposals import save_proposal
from engineering.ai_transactions import recover
from engineering.project import Project


@dataclass(frozen=True)
class BridgeError:
    code: str
    message: str
    retryable: bool = False

    def payload(self):
        return {"ok": False, "error": {"code": self.code, "message": self.message,
                                         "retryable": self.retryable}}


class AIBridge:
    def __init__(self, store, model="gpt-4.1", endpoint=DEFAULT_ENDPOINT):
        self.store = Path(store)
        self.model = model
        self.endpoint = endpoint

    def dispatch(self, request):
        if not isinstance(request, dict) or not isinstance(request.get("action"), str):
            return BridgeError("invalid_request", "Action required").payload()
        action = request["action"]
        try:
            if action in ("catalog", "source_propose", "visual_suggest", "visual_propose",
                          "proposal_from_plan", "workflow_create"):
                project = Project(Path(request["source"]))
                if request.get("project") is not None and request["project"] != project.package:
                    raise ValueError("Project identity mismatch")
                if request.get("revision") is not None and request["revision"] != project.revision:
                    raise ValueError("Project revision mismatch")
            if action == "catalog":
                result = targets(request["source"])
            elif action == "source_propose":
                source = request["source"]
                files = request["files"]
                instruction = request["instruction"]
                if not isinstance(instruction, str) or len(instruction) > 4000:
                    raise ValueError("Invalid instruction")
                from engineering.ai_security import redact
                if redact(instruction) != instruction:
                    raise ValueError("Instruction contains sensitive content")
                if request.get("disclosure_approved") is not True:
                    raise PermissionError("Explicit provider disclosure authorization required")
                context = project_context(source, files)
                response = request_ai(context, instruction, self.model, self.endpoint)
                result = save_proposal(source, response, files, self.store)
            elif action == "visual_suggest":
                result = suggest(request["source"], request["instruction"], self.model, self.endpoint)
            elif action == "visual_propose":
                plan = suggest(request["source"], request["instruction"], self.model, self.endpoint)
                result = from_plan(request["source"], plan, self.store)
            elif action == "proposal_from_plan":
                result = from_plan(request["source"], request["plan"], self.store)
            elif action == "recovery_status":
                result = recover(self.store)
            elif action == "workflow_create":
                if request.get("disclosure_approved") is not True:
                    raise PermissionError("Explicit provider disclosure authorization required")
                result = create_run(request["source"], request["steps"], self.store,
                                    self.model, self.endpoint)
            elif action == "workflow_resume":
                result = resume(self.store, request["run_id"])
            elif action == "workflow_status":
                _, result = load_run(self.store, request["run_id"])
            elif action == "workflow_cancel":
                result = cancel_run(self.store, request["run_id"])
            elif action == "proposal_review":
                result = review(self.store, request["proposal_id"], include_diff=True)
                if request.get("project") is not None and request["project"] != result["project"]:
                    raise ValueError("Project identity mismatch")
                if request.get("revision") is not None and request["revision"] != result["revision"]:
                    raise ValueError("Project revision mismatch")
                result = {**result, "review_fingerprint": fingerprint(result)}
            elif action == "proposal_cancel":
                result = cancel(self.store, request["proposal_id"])
            elif action == "proposal_apply":
                if request.get("approved") is not True:
                    raise PermissionError("Explicit user approval required")
                current = review(self.store, request["proposal_id"], include_diff=True)
                if request.get("project") is not None and request["project"] != current["project"]:
                    raise ValueError("Project identity mismatch")
                if request.get("revision") is not None and request["revision"] != current["revision"]:
                    raise ValueError("Project revision mismatch")
                result = approve(self.store, request["proposal_id"], request["destination"],
                                 request.get("review_fingerprint"))
            elif action == "proposal_rollback":
                if request.get("approved") is not True:
                    raise PermissionError("Explicit user approval required")
                result = rollback(self.store, request["proposal_id"])
            else:
                return BridgeError("unknown_action", "Unsupported action").payload()
            return {"ok": True, "data": result}
        except (ValueError, KeyError, TypeError, OSError, PermissionError) as error:
            # Avoid exposing local paths or provider messages to UI logs.
            code = getattr(error, "code", "operation_rejected")
            return BridgeError(code, "Operation could not be completed",
                               bool(getattr(error, "retryable", False))).payload()
