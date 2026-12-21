# AppMechanic Android engine integration contracts

## Studio APK project format

The APK adapter is in `engineering.apk_engine.studio`; it does not replace the source-tree `engineering.project.Project` interface. `create_project(apk, directory)` stores a content-addressed original under `originals/<sha256>.apk` and writes `apk-project.json`. `catalog(directory)` returns Studio-compatible `project` and `revision` with APK-specific manifest, resource-table and DEX analysis.

`select_changes(directory, changes)` stores the proposed SHA-bound plan and clears prior approval. The caller must display the exact plan and fingerprint before invoking `approve_plan(directory, fingerprint)`. Fingerprint = SHA-256 of canonical JSON of the plan (sorted keys, compact separators). `export_project` rejects missing/stale approvals, requires signing credentials and delegates to the existing verified rebuild workflow.

## Process bridge

Run `python -m engineering.apk_engine.studio_cli create app.apk project-dir` and `python -m engineering.apk_engine.studio_cli catalog project-dir`. For proposals use `select project-dir --changes changes.json`, then `approve project-dir --fingerprint <fingerprint>`, then `export project-dir --output modified.apk --keystore release.jks --alias release`. Credentials are prompted interactively; they are never part of project JSON or CLI arguments. Results and progress are newline-delimited JSON with `event` values `progress`, `result`, `error`. The Python API also supports `Cancellation` tokens.

## Missing interfaces for other teams

- Windows: project-type dispatcher, plan comparison and explicit approval UI, credential prompt, process stdout JSONL reader, cancellation signal.
- AI: proposal-only adapter outputting the constrained change schema; never invoke approval or signing from AI.
- Visual editor: mapping editable default resource properties to `type/name`; unsupported properties remain read-only.
- Android mobile: service boundary for this Python/SDK-based worker. No native Android integration is implemented.

No Windows, AI or visual-editor files were modified.
