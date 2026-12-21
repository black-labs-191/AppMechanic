# AI Automation — current CLI

This module is an opt-in, source-project AI assistant. It does **not** modify arbitrary APK binaries or automatically run generated code. All AI-generated replacements are untrusted until reviewed. The existing `engineering.worker` remains responsible for authorized build and signing operations.

## Privacy and credentials

Set `APPMECHANIC_AI_API_KEY` in the local process environment. Never put it in a workflow JSON, command argument, or committed file. The default endpoint is `https://api.openai.com/v1/responses`. Additional HTTPS hosts require explicit `APPMECHANIC_AI_ALLOWED_HOST`; they must expose `/v1/responses`. Redirects are rejected. Requests set `store=false`. Basic credential patterns and sensitive filenames are excluded/redacted, but **redaction is not a guarantee**: review files before requesting analysis. Only explicitly selected files and minimal project metadata are transmitted.

File limits: up to 12 selected UTF-8 source files, 48 KiB each, 120 KiB combined context. Unsupported, binary, sensitive, traversal and symlink paths are rejected.

## Review a single request

Create `request.json` containing `{"files":["res/values/card.xml"],"instruction":"Suggest clearer labels without changing resource IDs."}`.

```sh
python3 -m engineering.ai_workflow --source engineering/sample --analyze request.json
```

The result includes a workflow run ID and proposal ID. To inspect before any write:

```sh
python3 -m engineering.ai_workflow --review PROPOSAL_ID
python3 -m engineering.ai_workflow --diff PROPOSAL_ID
```

Apply only after reviewing the complete replacement text:

```sh
python3 -m engineering.ai_workflow --apply PROPOSAL_ID --destination /new/project-copy --approve
python3 -m engineering.ai_workflow --rollback PROPOSAL_ID --approve
```

Apply creates a separate project copy and leaves the original untouched. Rollback refuses to remove a modified copy. Rollback is a destructive deletion of the derived copy, not a reverse patch.

## Structured visual edits

Use `engineering/ai_examples/visual-commands.json` and:

```sh
python3 -m engineering.ai_workflow --source engineering/sample --visual-commands engineering/ai_examples/visual-commands.json > plan.json
```

The output is a validated `resources.build` plan accepted by the existing worker. Only `set_text` and `set_color` on supported named resources are allowed. This command does not execute a build.

## Dependency-aware workflows

Use `engineering/ai_examples/dependent-workflow.json`:

```sh
python3 -m engineering.ai_workflow --source engineering/sample --workflow engineering/ai_examples/dependent-workflow.json
python3 -m engineering.ai_workflow --run-status RUN_ID
python3 -m engineering.ai_workflow --resume RUN_ID
python3 -m engineering.ai_workflow --cancel-run RUN_ID
python3 -m engineering.ai_workflow --recover
```

A dependent step waits until all prerequisite proposals are explicitly applied. No proposal is auto-approved. Workflow run IDs and proposal IDs are distinct. A completed step does not automatically modify the original source; subsequent analysis still uses the original source revision.

## Limitations and recovery

Provider errors expose stable codes and retryability rather than raw server bodies. A run may be resumed after an interrupted provider call. Cancellation is checked before and after network calls; it cannot interrupt an in-flight blocking network request immediately. Pending proposals may be cancelled with `--cancel PROPOSAL_ID`.

Proposal journal writes are atomic and locked for normal concurrent approval/rollback operations, but a process crash between filesystem rename and journal update can leave a derived directory requiring manual reconciliation. `--recover` reports interrupted proposal states; it does not perform automatic destructive recovery. The current journal is not a complete transactional filesystem database.

Multi-file proposals replace entire selected files. Structural validation checks basic Android source-project constraints, not compilation, semantic correctness or security of generated code. User review is essential. Windows and Android UI integration, APK-level modifications, build/sign integration and production-grade recovery remain future work.

No tests, builds or CI checks were run for this development session.
