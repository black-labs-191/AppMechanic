"""Pure-data normalization for Android, AI and Windows review contracts.

These functions do not approve, apply, rebuild, sign or execute native code.
"""
from .contracts import make_envelope, fingerprint
from .archive import ProjectFormatError

def android_studio_plan(project_id, apk_sha256, plan):
    if not isinstance(plan, dict):
        raise ProjectFormatError("Android plan must be an object")
    return {"envelope": make_envelope(project_id, "android-apk", "propose",
            "apk-sha256", apk_sha256, plan, ("apk-original",)),
            "native_plan_fingerprint": fingerprint(plan),
            "approval": "native-android-approval-required",
            "signing": "native-credential-prompt-required"}

def windows_blueprint(project_id, revision, blueprint):
    if not isinstance(blueprint, dict) or blueprint.get("id") != project_id:
        raise ProjectFormatError("Windows Blueprint project ID mismatch")
    if blueprint.get("format") not in (None, "studio.flow/1"):
        raise ProjectFormatError("Unsupported Blueprint format")
    return {"envelope": make_envelope(project_id, "windows-blueprint", "inspect",
            "opaque-native", revision, blueprint, ("desktop-blueprint",)),
            "native_validation": "Blueprint.read required"}

def visual_xml_draft(project_id, source_revision, xml_text, source_path):
    if not isinstance(xml_text, str) or not xml_text or len(xml_text.encode("utf-8")) > 1024*1024:
        raise ProjectFormatError("Invalid XML draft")
    if not isinstance(source_path, str) or not source_path.endswith(".xml") or ".." in source_path.split("/"):
        raise ProjectFormatError("Invalid draft source path")
    payload = {"source_path": source_path, "xml": xml_text}
    return {"envelope": make_envelope(project_id, "visual-xml-draft", "propose",
            "opaque-native", source_revision, payload, ("visual-draft",)),
            "payload": payload, "runtime_effect": "none-until-native-apply"}

def ai_review(project_id, source_tree_sha256, record):
    if not isinstance(record, dict) or not isinstance(record.get("id"), str):
        raise ProjectFormatError("Invalid AI review record")
    return {"envelope": make_envelope(project_id, "ai-proposal", "review",
            "sha256-tree", source_tree_sha256, record, ("ai-proposal",)),
            "approval": "native-AI-review-fingerprint-required",
            "apply_allowed": False}
