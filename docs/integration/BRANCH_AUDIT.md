# Cross-branch integration audit (2026-12-22)

Reviewed branch heads without merging: `feat/android-engine` 18c643f, `feat/windows-desktop` 6b89d00, `feat/visual-editor` 7afda13, `feat/ai-automation` 128ec04. This is a source review, not a compatibility test.

| Branch | Observed native interface | Integration mismatch / action |
|---|---|---|
| Android engine | `engineering/apk_engine/` added; original `engineering/project.py` source model remains | Source tree revisions are SHA-256 tree IDs, while Android vault uses UUID and portable envelope uses integer revisions. Introduce identity mapping adapter. |
| Windows desktop | `DesktopWorkspace.java` stores `project.json` Blueprint and exports a ZIP containing only `project.json` | Its ZIP is **not** portable format v1 (`manifest.json` + `files/`). Do not import it with portable importer without explicit conversion. Windows history uses timestamped JSON files rather than hash-chained ledger. |
| Visual editor | `docs/visual-editor.md` describes screen-specific undo/redo and XML draft export | Undo/redo is session-local and XML drafts are not installed APK changes. Snapshot draft as a typed artifact; never equate preview with rebuilt APK. |
| AI automation | `engineering/ai_proposals.py` stores proposal ID, package, source-tree digest, selected files, approval status; `ai_workflow.py` emits resource plans | AI rollback deletes an unchanged derived copy; shared rollback contract instead creates a new revision. Keep these semantics distinct. Require proposal digest, project identity, source digest and explicit approval mapping. |

## File overlap
Four branches modify separate primary directories: Android `engineering/apk_engine/`, Windows `desktop/`, editor `assets/` and `docs/`, AI `engineering/ai_*.py`. Integration branch only writes `project_integration/` and `docs/integration/`. Existing `docs/DELIVERY.md` and `docs/FOUNDATION.md` changed on visual branch; avoid editing them here. No textual merge conflict was established; API and archive-format mismatches remain.

## Blocking integration risks
1. No agreed native adapter for Windows Blueprint ZIP or Android vault binary assets.
2. Cross-platform project ID, source-tree hash, and integer ledger revision are not interchangeable.
3. The hash chain detects accidental modification but not malicious complete ledger replacement. External trust anchor required.
4. Current ledger writer assumes external exclusive locking; no multi-process lock or durable directory fsync.
5. Portable archive does not automatically exclude private keys. Native exporters must implement allowlists before production.
6. Current ZIP importer must be hardened for concurrent destination creation, ZIP metadata and post-extraction revalidation before exposure.
7. Existing archive v1 compatibility is frozen; new metadata should use a negotiated v2 envelope rather than silently changing v1.

## Release gate
Require reviewed native adapters, migration fixtures, explicit user approval for AI apply, platform storage permissions, integrity validation, backup recovery drills, and security review. Tests/builds/CI deliberately not run.
