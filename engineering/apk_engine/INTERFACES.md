# Android engine integration contract (Round 5)

The existing source-tree Studio project (`engineering.project.Project`) is not an APK project. Dispatch by `projectType: "apk"` to `engineering.apk_engine.studio`, otherwise retain the source-tree adapter.

## Identity and storage

`projectId = "apk:" + sourceSha256`; `revisionId = "sha256:" + sourceSha256`. These are stable for an immutable original, even when its project folder moves. `proposalId = "proposal:" + SHA256(canonical JSON plan)`. Canonical JSON uses sorted keys, compact separators and UTF-8. A plan is bound to source digest and exact before/after values. `approval` is a structured record containing projectId, revisionId, proposalId, approved=true and method=explicit. Selecting new changes clears approval. Existing legacy projects receive derived IDs when opened; approval must be explicitly renewed when migrating from a legacy string record.

## Studio API

`create_project(apk, folder)`, `catalog(folder)`, `select_changes(folder, changes)`, `approve_plan(folder, fingerprint)`, `export_project(folder, output, keystore, store_password, alias, key_password, cancellation=..., progress=...)`. The fingerprint accepted by `approve_plan` is the SHA-256 hex of the exact canonical plan JSON; the returned proposalId is its prefixed form. Export requires a matching approval record and checks the immutable original before rebuilding. Credentials must be supplied by trusted local UI prompts, never by AI proposals.

## JSONL bridge

Run `python -m engineering.apk_engine.studio_cli create APP.apk FOLDER`, `catalog FOLDER`, `select FOLDER --changes changes.json`, `approve FOLDER --fingerprint HASH`, or `export FOLDER --output OUT.apk --keystore KEY.jks --alias ALIAS`. Each stdout line is a JSON object with `event: progress|result|error`. Errors include stable `code`, `operation`, `stage`, `message`, `recoverable` and `recovery`. The export bridge prompts for passwords and handles SIGINT/SIGTERM cancellation. The Python API accepts a Cancellation token.

## Windows integration requirements

Implement a project-type dispatcher, process JSONL parser, progress UI, SIGINT cancellation, plan-diff approval view, secure password prompt, and output selector. Do not equate package name with projectId. Never reuse approval after a new proposal.

## AI integration requirements

AI may submit only proposed `type/name/before/after` changes to `select_changes`; it must never call approval or export. Human approval must be based on the exact displayed plan and fingerprint. Unsupported properties are read-only.

## Known limitations

Concurrent writers are not serialized, and metadata atomic replacement does not provide transaction isolation. Stage-level progress is coarse. Signature compatibility and split APKs are not fully supported. End-to-end operation is unverified because no tests, builds or CI were run.
