"""Review-only mapping of stable Android APK identifiers to shared envelopes."""
import re
from .archive import ProjectFormatError
from .contracts import make_envelope

_SHA = re.compile(r"^[0-9a-f]{64}$")

def android_identity(source_sha256):
    if not isinstance(source_sha256,str) or not _SHA.fullmatch(source_sha256):
        raise ProjectFormatError("Invalid APK source checksum")
    return {"project_id":"apk:"+source_sha256,"revision_id":"sha256:"+source_sha256}

def android_catalog_envelope(source_sha256,catalog):
    identity=android_identity(source_sha256)
    if not isinstance(catalog,dict):
        raise ProjectFormatError("Invalid Android catalog")
    return make_envelope(identity["project_id"],"android-apk","inspect",
                         "apk-sha256",source_sha256,catalog,("apk-original",))

def ai_source_identity(package,tree_sha256):
    if not isinstance(package,str) or not package.strip() or not isinstance(tree_sha256,str) or not _SHA.fullmatch(tree_sha256):
        raise ProjectFormatError("Invalid source project identity")
    return {"project_id":"source:"+package,"revision_id":"sha256:"+tree_sha256,
            "native_project":package,"native_revision":tree_sha256}
