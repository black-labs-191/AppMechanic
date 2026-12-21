# Round 5 — first unified development candidate assembly

## Target status
`feat/appmechanic-integration` was created from `main` at `4e0dd7d7cac10147d183f8e3d77f3a6bb1340022`. No feature branches were merged. The five feature branches have not been modified by target creation.

## Latest inspected heads
- Android: `053011033e1567c50cbcb4a8132602cc905a12a7`
- Visual: `ab3e0dcbf599391535d5515d94e615f16d4ba59a`
- Windows: `54bc8e79e72ef1319f72197842b81c2cb4b0114e`
- AI: `4496b9371ba9e3959b331c69bc13f274d92b28b5` at initial snapshot. **AI moved again** during this review (new `360a09f` commit); refresh and pin all heads before integration.
- Project integration before Round 5: `cbd9832cb1b3de48d56548b253dfa9bd20c29a59`

## Ancestry
Four active feature branches descend from common commit `724cb42ac39e45452a3cbeec592ecd9b3115b3fb`. Integration branch descends from `4e0dd7d7cac10147d183f8e3d77f3a6bb1340022`, which also appears in feature history and is the target's starting commit. Therefore the integration branch is based on a later main snapshot than the four feature branches. Before merging, inspect all changes between the shared feature ancestor and main baseline to avoid accidentally reverting or duplicating main work.

## Recommended merge order
1. Freeze exact heads and collect branch-to-target three-way diffs. Request explicit user authorization for feature merges.
2. Android engine — preserve `apk-project.json`, content-derived IDs, JSONL protocol and native approval/signing.
3. Visual editor — retain Android/browser bridge commands and editor-only XML/navigation metadata.
4. Windows desktop — retain `studio.flow/1`, DesktopIntegration interface and built-in FlowPackage behavior. External Android adapter remains unregistered.
5. AI automation — retain source-tree revision, proposal fingerprints, approval and cross-platform transaction locking.
6. Project integration — connect typed envelopes, backup/migration, revision mapping and recovery.
7. Review candidate in target, then separately authorize validation. Never merge to main without authorization.

## Updated overlap finding
Reviewed feature-specific commit file inventories show disjoint primary paths: Android `engineering/apk_engine/`, visual `assets/` and `docs/visual-editor.md`, Windows `desktop/`, AI `engineering/ai_*`, `engineering/contracts/`, `docs/AI_*`. Integration owns `project_integration/` and `docs/integration/`. No exact same-path collisions were found in the inspected feature commits, but full Git three-way merge conflict simulation was not run.

## Required resolutions
- **Windows Android engine adapter:** implement `DesktopIntegration` using Studio JSONL with subprocess isolation, cancellation, user-controlled signing prompts, and verified output. Do not substitute built-in FlowPackage for arbitrary APK rebuild.
- **AI-to-Android:** translate only supported resource change proposals; retain Android plan fingerprint and AI review fingerprint independently. Require both appropriate approvals.
- **Visual-to-Android:** map resource `type/name` and supported XML attributes; unsupported runtime navigation remains metadata.
- **Identity:** namespace APK source SHA, AI source-tree SHA, Windows Blueprint ID, and integer portable ledger revision.
- **Locking:** AI now documents Windows `msvcrt` support, but shared directory locks still do not coordinate with AI transaction locks. One authority is required.
- **Storage:** preserve native project ZIPs; migrations must be opt-in, non-destructive and validated by native readers.
- **Release:** Java 17, JSON-java, apksig, ECJ, bundled assets, Python/Android SDK tools and AI provider dependencies must be packaged separately per platform. No end-to-end host transport is installed.

No tests, builds, CI checks or feature merges were run.
