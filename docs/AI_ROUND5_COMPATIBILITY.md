# Round 5: AI integration compatibility

## Boundaries
The Python engine lives in `engineering/`. `engineering/contracts/ai-client.ts` defines typed Windows/TypeScript request and response envelopes and a user-confirmation helper. `engineering/contracts/AiClient.kt` defines Kotlin DTOs and a host-provided client interface. Neither file creates a socket, embeds a Python interpreter in Android, or authenticates an IPC caller. Host integration and DTO serialization are required.

## Identity
`project` is the explicit Android manifest package. `revision` is the deterministic source-tree SHA-256 returned by `Project`. Clients must not replace these with display names, APK filenames or timestamps. `proposal_id` and `run_id` are distinct opaque 32-character hexadecimal identifiers.

## Approval protocol
`proposal_review` returns unified diffs and `review_fingerprint`. Display all diffs and obtain a deliberate user action. Send that fingerprint with `approved: true` and a new destination to `proposal_apply`. The backend now verifies the fingerprint **under the proposal lock**, along with pending status, source package, source revision, selected-file checksums and destination restrictions. A stale or modified proposal is rejected. Never infer approval from a model response.

## Recovery and cancellation
`recovery_status` returns the read-only inventory of interrupted transactions and workflows. `proposal_cancel` cancels pending proposals; `workflow_cancel` sets cooperative cancellation. `proposal_rollback` requires explicit approval and only removes a derived project copy whose revision matches the recorded applied revision. Recovery does not silently delete or overwrite projects.

## Platform constraints
The proposal transaction layer supports POSIX `flock` and Windows `msvcrt.locking`. Windows journal writes avoid directory fsync, which is not supported there. Android runtime integration is **not** provided by these contracts: the host must supply an authenticated IPC transport and suitable runtime, or a trusted remote service with separate authorization and privacy controls. The existing source-project parser requires an unpacked Android source module, not a binary APK. APK decode/rebuild/signing must be integrated separately.

## Privacy and verification
Keep the provider key in the trusted environment; never pass it through client JSON. Selected source disclosure is bounded and must be explicitly authorized. Heuristic secret detection is not comprehensive. No tests, builds or CI were run; platform compatibility and crash recovery are unverified.
