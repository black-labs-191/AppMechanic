"""Immutable integration candidate snapshot and release-gate planner."""
import re
from .archive import ProjectFormatError

SHA=re.compile(r"^[0-9a-f]{40}$")
BRANCHES=("feat/android-engine","feat/visual-editor","feat/windows-desktop","feat/ai-automation","feat/project-integration")
GATES=("schema-adapters","native-approval","identity-mapping","locking","backup-recovery",
       "archive-safety","signing-policy","runtime-dependencies","device-validation","desktop-validation")

def candidate_manifest(base_sha,heads,completed=()):
    if not isinstance(base_sha,str) or not SHA.fullmatch(base_sha):
        raise ProjectFormatError("Invalid integration base SHA")
    if not isinstance(heads,dict) or set(heads)!=set(BRANCHES):
        raise ProjectFormatError("All five branch heads required")
    if any(not isinstance(value,str) or not SHA.fullmatch(value) for value in heads.values()):
        raise ProjectFormatError("Invalid feature head SHA")
    done=set(completed)
    if not done.issubset(GATES):
        raise ProjectFormatError("Unknown release gate")
    return {"schema":"appmechanic.candidate/1","target":"feat/appmechanic-integration",
            "base":base_sha,"heads":dict(sorted(heads.items())),
            "gates":{gate:("reviewed" if gate in done else "pending") for gate in GATES},
            "merge_authorized":False,"ready":False}

def next_integration_step(manifest):
    if manifest.get("merge_authorized") is not True:
        return "obtain-explicit-feature-merge-authorization"
    pending=[k for k,v in manifest["gates"].items() if v!="reviewed"]
    return "resolve:"+pending[0] if pending else "manual-integration-review"
