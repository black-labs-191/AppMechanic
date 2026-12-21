# Native compatibility adapter notes

`native_formats.detect_format` distinguishes portable v1, Windows single-file Blueprint ZIP, Android private vault, and Android source directory. `read_windows_blueprint_archive` safely parses the legacy desktop ZIP without claiming to validate its Java `Blueprint.read` schema. Native Java validation is required before importing into Windows.

`native_inventory` inventories allowlisted files without following symlinks. Android `assets.bin` requires an Android-native decoder; no unsafe Python reinterpretation is performed. Source-tree and Android APK revisions remain distinct.

Native adapter entry points must declare provenance, content digest, project ID, revision kind, and required capabilities. Format detection is not authorization to import, rebuild or sign.
