# AI workflow integration — Round 4

Use `engineering.ai_bridge.AIBridge` inside a **trusted local process**. Android and Windows frontends can use the same JSON contract in `engineering/ai_contract.json`; this repository change does not implement UI transport or authentication.

## Source proposals
Send `{"action":"source_propose","source":"/project","files":["res/values/strings.xml"],"instruction":"Improve label clarity"}`. The backend validates a bounded explicit file selection, checks recognizable secrets, sends the selected content to the configured HTTPS provider, validates the returned full-file replacements and persists a pending proposal. No files are modified.

## Visual proposals
Send `{"action":"visual_propose","source":"/project","instruction":"Change the greeting label to Welcome"}`. The backend sends a minimized catalog of existing resource IDs and component hints, compiles the returned named-resource edits with Studio's `ResourcePlan` validation and persists a pending proposal. Unsupported operations are rejected. The provider is not trusted to invent components.

## Review and explicit approval
1. Call `proposal_review` with the proposal ID.
2. Display every unified diff, the target project and destination. Never render AI content as executable markup.
3. On a deliberate user action, call `proposal_apply` with `approved:true`, the **exact** `review_fingerprint` from the review response, and a new destination path. The bridge rejects missing or stale fingerprints.
4. The source remains untouched. The destination is a derived copy. `proposal_rollback` requires explicit approval and deletes only an unchanged derived copy; it is not an undo patch for a modified project.

The fingerprint prevents accidental application of a different reviewed revision, but is not a user-authentication mechanism. Only trusted authenticated local IPC should call the bridge.

## Workflow continuation
Use `workflow_create`, `workflow_resume`, `workflow_status` and `workflow_cancel`. Each dependent step uses its single approved parent copy; no branch merges occur. Provider cancellation is cooperative and may wait for network timeout. Recovery remains read-only and may require manual intervention.

## Security boundaries
Keep `APPMECHANIC_AI_API_KEY` in the trusted process environment. Avoid logging requests, prompts, response bodies or credentials. Recognizable secrets and sensitive filenames are rejected, but no heuristic filter guarantees removal of all personal or sensitive data. Explicitly authorize selected files before provider transmission. No tests, builds or CI checks were performed in this round.
