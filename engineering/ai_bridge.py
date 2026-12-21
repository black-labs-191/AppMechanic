"""JSON integration boundary for Android and Windows clients.

Transport-neutral request/response dictionaries. The UI must display proposal
diffs and require explicit user action before invoking apply or rollback.
"""
from dataclasses import dataclass
from pathlib import Path
import hashlib
import json
import hmac

from engineering.ai_proposals import approve, cancel, review, rollback
from engineering.ai_visual_intent import suggest, targets
from engineering.ai_resource_proposal import from_plan
from engineering.ai_automation import create_run, resume, cancel_run, load_run
from engineering.ai_provider import DEFAULT_ENDPOINT
from engineering.ai_security import project_context
from engineering.ai_provider import request_ai
from engineering.ai_proposals import save_proposal


@dataclass(frozen=True)
class BridgeError:
    code: str
    message: str
    retryable: bool = False

    def payload(self):
        return {"ok": False, "error": {"code": self.code, "message": self.message,
                                         "retryable": self.retryable}}


def review_fingerprint(record):
    payload = {"id": record["id"], "revision": record["revision"],
               "response": record["response"], "diffs": record["diffs"]}
    return hashlib.sha256(json.dumps(payload, sort_keys=True, ensure_ascii=False).encode("utf-8")).hexdigest()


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
            elif action == "workflow_create":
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
                result = {**result, "review_fingerprint": review_fingerprint(result)}
            elif action == "proposal_cancel":
                result = cancel(self.store, request["proposal_id"])
            elif action == "proposal_apply":
                if request.get("approved") is not True:
                    raise PermissionError("Explicit user approval required")
                current = review(self.store, request["proposal_id"], include_diff=True)
                fingerprint = request.get("review_fingerprint")
                if not isinstance(fingerprint, str) or not hmac.compare_digest(fingerprint, review_fingerprint(current)):
                    raise PermissionError("Review the current diff before approval")
                result = approve(self.store, request["proposal_id"], request["destination"])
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
