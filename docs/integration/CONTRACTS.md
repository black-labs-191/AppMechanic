# Project integration contract — draft v1

## Existing components and boundary
- Android: `src/ProjectVault.java` persists `base.apk`, `project.json`, `drafts.json`, and `assets.bin` in a UUID directory. Its internal format is **not** the portable format.
- Python engineering: `engineering/project.py` handles source-module revisions as SHA-256 file-tree digests; these are **not** Android vault UUIDs.
- Windows: `desktop/Desktop.java` is a separate frontend. It must not assume the Android vault's private directory is directly readable.
- AI and visual editor: proposals must remain data-only until the user approves an apply operation.

## Portable format
`project_integration/archive.py` provides `export_project`, `verify_project`, and `import_project` for a bounded, versioned ZIP envelope. Manifest contains format, version, project_id, monotonically managed revision, and per-file SHA-256 checksums. All payload paths are relative under `files/`. No executable project hooks run on import. Unknown format versions fail closed.

A producer must first export its own native project to a *staging directory* with stable filenames, then call the portable exporter. A consumer imports to a *new* directory, checks the manifest and content hashes, and maps files into its own native representation only after validation. This library does not automatically convert Android APK edits into Windows source edits or vice versa.

## Integration operations
1. **Open:** identify native format and capabilities; never execute imported scripts.
2. **Snapshot:** freeze a consistent native state; assign an immutable revision; export verified portable archive.
3. **Propose:** include project_id, base revision, changed paths, expected old hashes, proposed new hashes, origin (AI/editor/manual), and human-readable summary.
4. **Approve:** show file-level diff and destructive implications to user. Approval is scoped to proposal digest and base revision.
5. **Apply:** reject stale revision; stage all changes; validate limits and allowed paths; commit atomically; append immutable history record.
6. **Rollback:** restore a verified snapshot as a *new revision*; preserve prior history and the current state.
7. **Transfer:** negotiate format version and capability flags; unsupported capabilities must be retained as opaque files or rejected, never silently dropped.

## Proposed shared event record
```json
{"schema":1,"event_id":"uuid","project_id":"uuid","revision":2,
 "parent_revision":1,"actor":"user","operation":"apply",
 "proposal_sha256":"64 lowercase hex","timestamp":"ISO-8601 UTC",
 "files":[{"path":"res/values/strings.xml","before_sha256":"64 lowercase hex",
           "after_sha256":"64 lowercase hex"}]}
```
The event schema is a contract proposal, not yet wired into Android or Windows.

## Risks and decisions
- **High:** Android vault restore checks `base.apk` length, not cryptographic integrity. Portable checksums do not repair legacy vault entries.
- **High:** No shared revision/locking mechanism across Android, desktop, AI and editor. Reject stale writes before integration.
- **High:** Android `assets.bin` is a custom binary edit stream; it needs a documented converter and path policy before cross-platform transfer.
- **High:** Signing keys and credentials must never be included in portable project exports.
- **Medium:** The Python source revision digest and Android UUID are different identity domains. Define stable project identity separately from content revision.
- **Medium:** Large APKs may exceed portable per-file limits; negotiate size limits and fail explicitly.
- **Medium:** ZIP validation alone does not prove APK authenticity, signing, or safety. Preserve original signatures and distinguish original from rebuilt packages.
- **Medium:** Restore publication relies on same-filesystem atomic rename. Durability across power loss still needs platform-specific fsync and crash recovery.
- **Coordination:** Other planned feature branches were not visible at review time; only `feat/project-backup-restore` and `main` were listed. Re-review before any integration PR.

## Ownership
This branch owns `project_integration/` and `docs/integration/`. Other branch files remain untouched. No automatic merge to main.
