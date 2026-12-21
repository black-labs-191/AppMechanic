"""Read-only compatibility preflight for cross-component operations."""
from .contracts import validate_envelope
from .archive import ProjectFormatError

COMPATIBILITY = {
 ("android-apk","visual-xml-draft"): "native-resource-mapping-required",
 ("android-apk","ai-proposal"): "android-change-schema-adapter-required",
 ("android-source","ai-proposal"): "tree-revision-and-native-approval-required",
 ("windows-blueprint","visual-xml-draft"): "explicit-screen-conversion-required",
 ("windows-blueprint","ai-proposal"): "blueprint-review-adapter-required",
}

def preflight(source, destination, *, operation="export"):
    a=validate_envelope(source)
    b=validate_envelope(destination)
    if a["project_id"] != b["project_id"]:
        raise ProjectFormatError("Project identity mismatch")
    if operation not in ("export","review","propose","restore"):
        raise ProjectFormatError("Operation not available through preflight")
    if a["kind"] == b["kind"]:
        if a["revision"] != b["revision"]:
            return {"allowed":False,"reason":"revision-conflict","requires_approval":False}
        return {"allowed":True,"reason":"same-native-format","requires_approval":operation!="review"}
    reason=COMPATIBILITY.get((a["kind"],b["kind"]))
    if reason is None:
        reason=COMPATIBILITY.get((b["kind"],a["kind"]),"no-registered-adapter")
    return {"allowed":False,"reason":reason,"requires_approval":False}

def dependency_matrix():
    return {
        "android-engine": {"runtime":"Python + Android SDK tooling","interface":"JSONL CLI / Studio plan","platform":"host worker"},
        "visual-editor": {"runtime":"JavaScript + Android/browser bridge","interface":"project* commands and XML drafts","platform":"browser/Android UI"},
        "windows-desktop": {"runtime":"Java + org.json","interface":"Blueprint.read / workspace ZIP","platform":"Windows desktop"},
        "ai-automation": {"runtime":"Python + provider HTTP client; fcntl for transactions","interface":"AIBridge.dispatch JSON","platform":"POSIX worker"},
        "project-integration": {"runtime":"Python standard library","interface":"portable ZIP and typed envelopes","platform":"host adapter"},
    }
