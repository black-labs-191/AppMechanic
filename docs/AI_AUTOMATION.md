# AppMechanic AI automation

This is an opt-in, command-line integration for **existing Android source modules**. It is not an autonomous APK patcher. AI output is always a **proposal**, not an executable command. No generated code is run by this module.

## Configuration

Set `APPMECHANIC_AI_API_KEY` in your local environment. The key is never written into a proposal. The default endpoint is the HTTPS OpenAI Responses API. A different HTTPS provider can be specified with `--endpoint` only if it implements the same Responses API contract. Source content is sent to the configured remote provider **only when** you invoke `--analyze` or `--workflow`. Review and apply do not contact AI.

The selected source must satisfy `engineering.project.Project` (manifest, Java/Kotlin and resources). Supported AI input files are UTF-8 Java, Kotlin, XML, JSON, TXT, and Markdown. File selection is explicit; symlinks, traversal and binary files are rejected. Files larger than 48 KiB and total context over 120 KiB are rejected. Basic secret patterns are redacted, but **redaction is not guaranteed**: inspect selected files before disclosure.

## Analyze and propose

Create `request.json`:

```json
{
  "files": ["res/values/strings.xml"],
  "instruction": "Suggest clearer wording for the settings screen, preserving resource IDs."
}
```

Then run:

```sh
python3 -m engineering.ai_workflow --source /path/to/module --analyze request.json --model gpt-4.1
```

The command prints a proposal ID and saves the full response under `out/ai-proposals/<id>/proposal.json`. Review the actual replacement text and reasons before approval:

```sh
python3 -m engineering.ai_workflow --review PROPOSAL_ID
python3 -m engineering.ai_workflow --apply PROPOSAL_ID --destination /path/to/new-copy --approve
```

Applying checks the original project revision, each original file digest, and the resulting project's basic validity. It writes to a **new directory** and leaves the original untouched. Rollback deletes only that unchanged derived copy:

```sh
python3 -m engineering.ai_workflow --rollback PROPOSAL_ID --approve
```

If the derived copy changed after application, rollback refuses to delete it.

## Visual resource commands

For the existing Android resource workflow, create `resource-edits.json`:

```json
[
  {"file":"res/values/strings.xml","kind":"string","name":"app_name","after":"AppMechanic"}
]
```

Run `python3 -m engineering.ai_workflow --source /path/to/module --resource-commands resource-edits.json > plan.json`. This creates a validated `resources.build` plan, compatible with `engineering.worker`. Building/signing still requires its existing explicit approval and toolchain; no build is automatically launched.

## Multi-step workflow

A workflow file is a JSON array of up to 10 objects with `files` and `instruction` matching the single-step request format. Invoke `--workflow workflow.json`. Each step independently analyzes the **unchanged** source and creates a separate pending proposal. No step auto-approves or applies another step's changes. This avoids chaining unreviewed model output.

## Security and limitations

- AI-generated text is untrusted. Human review is mandatory before applying.
- The tool does not execute AI instructions, shell commands, or generated scripts.
- The source module is not overwritten; apply creates a new copy and rollback deletes only the unchanged copy.
- Network privacy depends on the configured AI provider; use only with files you are authorized to disclose.
- A valid proposal is not proof of compilation, functional correctness, security, or successful APK rebuilding.
- Concurrent apply operations for the same proposal are not serialized; do not approve the same proposal from multiple processes simultaneously.
- Existing Android UI and Windows interfaces are not yet wired to this command-line subsystem.
- No tests, builds, or CI were run as requested.
