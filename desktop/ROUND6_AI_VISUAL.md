# Round 6 AI and visual editor review boundaries

The Windows client now offers **Inspect AI review** for a saved `proposal_review` response. It validates the pending status, 32-character proposal ID, SHA-256 fingerprint and a nonempty bounded diff collection. It shows each diff with project and revision identities. It never applies changes or treats the JSON file as an approval token.

The AI branch contract `engineering/ai_contract.json` v4 requires an authenticated trusted-local IPC transport. `proposal_review` must be freshly fetched from the backend and `proposal_apply` must receive the exact `review_fingerprint`, `approved: true`, project, revision, and a separate destination after human approval. The backend enforces stale-proposal rejection. Windows currently has no authenticated transport, so no remote apply action is exposed.

The `appmechanic.visual.operations.v1` proposal format and `appmechanic.visual.v1` screen document belong to the WebView visual editor, not the portable `studio.flow/1` JSON model. Windows does not reinterpret them as Studio JSON. Integration needs a trusted WebView bridge and an explicit cross-format converter if Studio interoperability is desired.

Android Studio CLI project identities are based on immutable APK hashes, while AI project identity is a manifest package plus source-tree revision; these must remain separate. No tests, builds, or CI were run.
