# Round 4 — common-ancestor comparison and target integration strategy

## Verified feature lineage
All four feature branch commit histories include `724cb42ac39e45452a3cbeec592ecd9b3115b3fb` before their feature-specific commits. Their changed-file inventories were reconstructed from per-commit metadata after that common commit, without merging or running builds/tests.

| Feature | Reviewed head | Commits since shared ancestor | Changed paths |
|---|---|---:|---|
| Android | `3571fd3` | 15 | 15 files, all `engineering/apk_engine/` |
| Visual | `149dd48` | 10 | `assets/designer.js`, `assets/projects.js`, `assets/workspace.css`, `docs/visual-editor.md` |
| Windows | `035fe4d` | 15 | 7 files under `desktop/` |
| AI | `7c49d55` | 18 | 18 files under `engineering/ai_*`, `engineering/ai_examples/`, and `docs/AI_AUTOMATION.md` |

**Exact changed-file overlap across these four feature branches: none.** This is based on commit metadata since the shared ancestor, not a simulated merge. Git-level conflicts, renames, runtime breakage and interface incompatibilities remain possible. Do not describe them as resolved.

## Integration target
Proposed eventual target: `feat/appmechanic-integration`. Do not create or populate it without a separately authorized integration operation. The current branch `feat/project-integration` owns only `project_integration/` and `docs/integration/`.

## Recommended controlled sequence
1. Pin and review exact feature heads, record their common ancestry and freeze the integration target baseline.
2. Integrate Android APK engine first, retaining its `apk-project.json` and fingerprint approval semantics.
3. Integrate visual editor second, treating XML and navigation as draft-only and binding source resource identities explicitly.
4. Integrate Windows desktop third; adapt `studio.flow/1` and legacy `project.json` ZIP without replacing Android formats.
5. Integrate AI fourth; preserve native AI review fingerprints and explicit user approval, do not allow AI to sign APKs.
6. Integrate `feat/project-integration` last; connect shared envelopes, migration, ledger and recovery after native adapters are reviewed.

## Exact resolutions required (semantic conflicts, not confirmed Git text conflicts)
- `engineering.apk_engine.studio` approval uses canonical compact JSON hash. **Resolution:** retain its native fingerprint and require separate human approval; shared envelope cannot approve.
- `engineering.ai_bridge.review_fingerprint` uses a different serialization and fields. **Resolution:** retain native AI fingerprint; do not substitute shared digest.
- Windows `studio.flow/1` ZIP vs portable v1 ZIP. **Resolution:** explicit `migrate_windows_zip` and Java `Blueprint.read` validation; preserve original.
- Android vault vs APK Studio `apk-project.json`. **Resolution:** separate adapters; never assume the same project identity or asset encoding.
- AI `fcntl.flock` vs cooperative directory lock. **Resolution:** choose a single cross-platform lock authority and update native writers only during authorized integration.
- AI rollback deletes a derived copy vs shared restore-as-new-revision. **Resolution:** separate `discard_derived_copy` from `restore_revision`.
- Visual navigation metadata not exported to Android XML. **Resolution:** preserve as editor metadata and mark unsupported runtime behavior.

## Release blockers
Native converter for `assets.bin`; Android mobile service boundary for Python SDK engine; Windows Java Blueprint validator bridge; shared revision mapping; cross-platform lock authority; crash-safe atomic publication; full migration fixtures and integrity checks; security review of secrets/signing keys; device/desktop validation. No tests, builds, CI or merges were performed.
