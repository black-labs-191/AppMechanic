# AI runtime integration — Round 6

## Host configuration

The trusted Windows desktop process must launch `python -m engineering.ai_host_stdio` with its working directory set to the AppMechanic repository/package root and with a private stdin/stdout pipe. The host speaks newline-delimited UTF-8 JSON: exactly one request per line and one response per line. Do not allow unrelated processes to access the pipe. Serialize calls to a single subprocess; do not interleave replies. The host is a backend process, not a public HTTP server.

Required environment: `APPMECHANIC_AI_STORE` (writable private directory outside any source project); `APPMECHANIC_AI_API_KEY` (provider key available only to trusted backend). Optional: `APPMECHANIC_AI_MODEL` (default `gpt-4.1`), `APPMECHANIC_AI_ENDPOINT` (default `https://api.openai.com/v1/responses`), `APPMECHANIC_AI_ALLOWED_HOST` (additional allowlisted HTTPS hostname, use only after verifying trust). The API endpoint must use HTTPS, port 443, path `/v1/responses`, no query or embedded credentials. Do not write the key into the repository, subprocess arguments, logs, proposal JSON, client requests, or UI state.

The Windows TypeScript host adapter is `engineering/contracts/windows-ai-host.ts`. The desktop application must supply a private, serialized exchange function and lifecycle management for the Python child process. The Kotlin adapter is `engineering/contracts/AndroidAiHost.kt`; the Android app must implement `AiHostChannel` using authenticated in-app IPC to a trusted engine. Python is not embedded in Android by these changes. A trusted remote engine is a separate deployment decision and requires authenticated TLS and explicit privacy controls.

## Project identities and approval

`project` is the manifest package; `revision` is the deterministic project tree digest from `Project`. For project-scoped requests clients should include both as preconditions. Proposals have a distinct opaque `proposal_id`, workflows a distinct `run_id`. The host returns the review's full diff and fingerprint. The UI must display the diff and require explicit user approval. The apply call must carry the same fingerprint, `approved=true`, and a fresh destination. The engine validates the fingerprint under its proposal lock and rejects stale/changed source. The approved result is a separate derived project, not an in-place overwrite.

Source-file requests and workflow creation additionally require `disclosure_approved=true` after the user authorizes transmission of the selected files. Visual resource suggestions transmit only bounded catalog metadata and instructions, not file contents. Provider credentials stay backend-only. Never auto-approve edits based on AI output.

## Cancellation, rollback, recovery

`proposal_cancel` cancels pending proposals. `workflow_cancel` is cooperative and durable, but cannot abort an already in-flight HTTPS request at the socket level. `proposal_rollback` requires approval and removes only an unchanged derived copy. `recovery_status` reports interrupted operations for manual reconciliation; it does not automatically delete or overwrite files.

## Remaining integration blockers

* The Windows desktop shell still needs to connect its UI, project picker, diff viewer and private subprocess manager to the supplied adapter.
* The Android app still needs an authenticated `AiHostChannel` and trusted execution backend. The Kotlin interface is not an embedded runtime.
* Existing resource planning handles named string/color values in unpacked Android projects; binary APK decoding, rebuild, signing and arbitrary drag/drop edits are separate engines.
* Model output, host transport, platform locks and crash recovery have not been tested or built in this round as instructed.
