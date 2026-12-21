# Round 3 — branch integration plan

Reviewed heads (read-only):
- Android `feat/android-engine`: `6ba5863`
- Visual `feat/visual-editor`: `1075735`
- Windows `feat/windows-desktop`: `8a29e61`
- AI `feat/ai-automation`: `b3a9699`
- Integration baseline `feat/project-integration`: `17957ff`

## Recommended integration order (not an instruction to merge automatically)
1. **Android engine** — establish native APK and source-project import/rebuild interfaces, immutable original APK identity, signing policy.
2. **Visual editor** — bind exported XML drafts to Android resource paths and stable source digests; retain editor-only navigation and history separately.
3. **Windows desktop** — adapt Blueprint ZIP and workspace history to portable envelopes; do not equate Blueprint screens with Android runtime layouts.
4. **AI automation** — map proposal approvals, expected source digests and rollback states onto shared revision events; preserve native AI transaction semantics.
5. **Project integration** — add adapters after each native contract is reviewed; consolidate recovery, format negotiation and ledger state.

Windows and visual editor may be integrated in either order after Android contracts are frozen; AI is last among feature producers because it consumes project and visual resource identifiers. Merge sequence must be revisited after branch diffs and validation.

## Overlap and schema risk matrix
| Interface | Current mismatch | Required resolution |
|---|---|---|
| Android vault vs portable | `base.apk`, `assets.bin`, `drafts.json` vs `manifest.json` and `files/` | Native converter, explicit file allowlist, SHA-256 integrity |
| Windows workspace vs portable | Single `project.json` ZIP, timestamped revision files | Blueprint-aware migration and revision bridge |
| Editor vs Android | XML draft and mock navigation do not change APK | Explicit draft artifact and apply pipeline |
| AI vs shared ledger | Tree SHA-256 revision and proposal statuses vs integer revision and hash head | Revision mapping, approval digest and event mapping |
| AI locking vs integration | AI uses POSIX `fcntl.flock` on `.lock`; integration uses cooperative directory lock | Agree one cross-platform lock protocol; do not assume mutual exclusion |
| Rollback semantics | AI deletes derived copy; shared history expects restore-as-new-revision | Distinguish discard-derived-copy from historical restore |
| Dependency/runtime | Android Java, Windows Java/JSON, Python engineering/AI, platform-specific POSIX locks | Separate runtime adapters; avoid importing AI modules into Android/Windows directly |

## File conflict policy
No active branch files were modified. Distinct primary ownership: `engineering/apk_engine/`, `assets/` and editor docs, `desktop/`, `engineering/ai_*.py`, and `project_integration/`. Shared files such as `engineering/project.py`, `README.md`, `docs/DELIVERY.md`, and build configuration must be diffed before integration. Directory listings alone cannot prove absence of conflicts.

## Required release gates
Native schema validation, adapter-level integrity checks, migration and restore fixtures, crash recovery drills, path traversal and ZIP-bomb review, signing-key exclusion, multi-process locking, and device/desktop functional validation. None were executed in this session.
