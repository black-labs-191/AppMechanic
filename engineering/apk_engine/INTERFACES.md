# Android engine integration contracts

## Project management

`studio.create_project(apk, directory)` creates a content-addressed original under `originals/` and `apk-project.json`. `studio.catalog(directory)` returns Studio-style `project` and `revision` plus APK-specific `projectType`, `manifest`, `resourceTable`, `dex`, `plan`, `approval`, and `exports`. This is a **separate APK project type** from `engineering.project.Project`, which accepts Android source trees only.

`studio.select_changes(directory, changes)` creates a SHA-bound plan and invalidates prior approval. `studio.approve_plan(directory, fingerprint)` requires a SHA-256 fingerprint of canonical JSON (sorted keys, compact separators) of the exact plan shown to the operator. `studio.export_project(...)` requires this approval and invokes the existing rebuild/sign/export pipeline. It accepts an optional cancellation token and progress callback.

## Interfaces needed by other teams

- **Windows:** project-type dispatcher between Android source and APK project, UI for plan preview and explicit fingerprint approval, keystore credential prompt, output picker, progress/cancel wiring.
- **AI:** suggestions must output only the constrained `[{type,name,before,after}]` proposal schema; no direct signing or automatic approval. AI changes must go through `select_changes` and human approval.
- **Visual editor:** map supported resource properties to stable `type/name` edits and show unsupported resources as read-only.
- **Android app:** Python engine currently runs as a desktop/worker module; mobile runtime needs a native IPC/service boundary rather than direct import.

No Windows, AI, or visual-editor source files were changed.
