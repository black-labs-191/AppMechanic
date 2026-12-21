# AppMechanic AI integration contract

Import `AIBridge` from `engineering.ai_bridge` in a trusted local process. Android and Windows clients can send JSON requests through their own authenticated local IPC layer; this module does not expose a network server. Never expose the bridge directly to an untrusted website or public socket.

`catalog` returns bounded screen component hints and existing named resource identifiers. `visual_suggest` sends only a bounded catalog to the configured provider, then validates returned named-resource edits against `Project.validate`. It returns a proposed `resources.build` plan; it never writes to the project. `proposal_from_plan` converts that plan to a durable proposal and unified diffs, which clients must show before enabling approval. `proposal_apply` requires `approved: true` from a deliberate user action and creates a separate project copy. `proposal_rollback` also requires approval and refuses modified derived copies.

`workflow_create` stores a sequence of bounded file reviews. `workflow_resume` generates proposals, waits for approval, then uses the explicitly approved derived copy for the next dependent review. Only one predecessor per step is supported. A run never merges branches of derived copies. `workflow_cancel` requests cooperative cancellation; a blocking HTTPS request can continue until its timeout.

API keys must be supplied via the trusted process environment as `APPMECHANIC_AI_API_KEY`, never in JSON. The selected source files may be sent to the provider; recognized secret-bearing files are rejected. Catalog metadata may contain user-visible text and should be reviewed for sensitivity before transmission. Detection is heuristic, not a complete DLP system.

Clients must treat all returned model text as untrusted, render diffs as plain text, and never execute proposed code. Do not auto-approve, auto-build, auto-sign, or auto-delete. The integration is unverified; no tests or builds have been run.
