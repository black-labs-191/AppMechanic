# Visual editor capabilities and boundaries

The Design studio opens parsed static XML layouts, creates local mockups, and supports popup-style previews. Select a component to change its label, width (fill/fit), padding, spacing, enabled state, typography, alignment and color. Drag controls to reorder them or use the Up/Down buttons for touch and keyboard access. Duplicate, remove, and insert are single-action commands. Switch between phone, tablet and wide preview widths without changing the underlying design.

Undo/redo history is kept separately for each open screen during the current editing session. Opening another screen and returning preserves that screen's history. Reset restores the original reconstructed model. Export generates a **new XML layout draft**, not an in-place modification of the installed APK.

## Important limitations

- Static XML reconstruction cannot reproduce runtime view hierarchies, Android themes, data binding, animations, native input method behavior or custom views.
- Preview widths are approximations, not pixel-accurate Android device emulation.
- Image elements remain placeholders and do not embed bitmap resources.
- Exported XML is a linear layout with fixed safe widget types. Popup appearance is represented by wrap-content height; showing the popup still requires host app code.
- Project backup behavior and native APK rebuild/signing are separate systems. No APK is modified simply by editing a visual preview.
- This branch intentionally does not alter Android core, Windows desktop or AI backend code.
- Tests, builds and CI were not run by request. Review and device validation remain necessary.

## Extended editing workflow

- The hierarchy lists every component in the current flat screen model, including its optional logical group name. Groups label related controls; they are **not** nested Android ViewGroups.
- Multi-select toggles individual controls; Select all selects the screen's components. Copy and Paste transfer sanitized component data between open screens within the current session. Alignment applies to the selection.
- Duplicate screen creates a separate editable mockup with its own undo history; it does not duplicate a compiled Activity.
- Navigation targets reference existing screen paths as editor metadata only. They do not change Android runtime navigation, and are not emitted into exported layout XML.
- Responsive presets change preview width, not Android density, resource qualifiers or runtime measurements.
- The undo stack is capped at 25 snapshots per screen, held in memory. Clipboard and history are reset with the designer session.

## Editing safeguards

Multi-selection operations preserve selected indices where appropriate. Bulk removal deletes selected rows in descending order. Undo and redo retain up to 25 snapshots each per open screen. Advanced JSON now rejects invalid group and target metadata instead of silently dropping it.

## Navigation overview

The Navigation panel lists mapped links from all currently loaded editor screens, including missing targets. The inspector preserves an unavailable target as a visible missing option so it can be corrected rather than silently erased. Navigation remains editor-only metadata and is excluded from generated Android XML.

## Round 3 component workflows

Welcome, Settings, Form and Confirmation dialog templates are editable starting points and replace the current screen in one undoable action. Reusable named components capture selected controls as independent copies, with 30 per-session definitions. Bulk editing validates selected alignment, width, text size, padding and spacing together before a single undoable change. The Edit text shortcut uses the existing selected control and 512-character text limit. All remain static editor features; no executable navigation or native APK changes are implied.

## Canvas interactions and responsive workspace

Double-click a canvas control to edit its text; a single click selects it. Drag a selected control to reorder the vertical layout; if multiple selected controls are dragged together they retain their original relative order. The canvas remains a static Android XML approximation. The workspace rearranges for narrower screens and provides accessible screen/dialog control groups. Desktop drag-and-drop does not imply touch gesture support on every WebView.

## Round 4 portable project format

The versioned `appmechanic.visual.v1` JSON envelope contains screen path, display name, custom flag, current model and original model. Component IDs are deterministically assigned to legacy rows and explicit IDs are validated. The native `projectSave` drafts field uses these normalized screen records; the existing drafts loader continues to accept earlier saved copies. Import validates the complete document before mutation, rejects duplicate paths, unknown original APK layouts and conflicts with edited screens. No scripts or executable data are evaluated. The Project data dialog offers explicit JSON interchange.

## Structured modification interface (Android, Windows and AI)

The UI accepts an explicit JSON proposal with `schema: "appmechanic.visual.operations.v1"` and an `operations` array (1–100 entries). Each operation has `type` and `screen`. Supported types: `set-screen` with `property` in `popup|hidden|accent` and `value`; `set-property` with `componentId`, editable `property`, `value`; `insert-control` with `index` and full `control`; `remove-control` with `componentId`; `move-control` with `componentId` and destination `index`. Screens must be opened in the editor before targeting. The proposal is staged and validated in memory, then explicitly approved by the user. No AI-generated text is executed. A successful approval updates the canvas and preserves per-screen undo snapshots. Host integrations should transport JSON as data, never as executable JS, and should distinguish preview changes from APK rebuild operations. Navigation targets and popup state are editor metadata until Android/Windows host adapters implement their runtime equivalents.

## Round 5 identity and migration rules

A screen ID is derived deterministically from its immutable layout path and is included as `id` on exported screen records. Older records without `id` remain accepted. A supplied mismatching ID is rejected. Component IDs are preserved when supplied, checked for duplicates, and allocated without collisions when absent. New inserted controls use unique IDs independent of their current row order. Legacy Studio drafts without IDs are migrated in memory when loaded; the host's existing project-save payload remains a `drafts` array. The preview does not execute navigation or popup behavior.

## External editor adapter contract

`VisualEditorBridge` is a plain-data JavaScript adapter for integrations that run inside the existing Studio WebView. Its methods are `exportProject()`, `validateProject(document)`, `importProject(document)`, `exportProposal(operations)`, `validateProposal(proposal)`, `applyApprovedProposal(proposal)`, `listScreens()`, and `getScreen(path)`. These are synchronous in-process methods, not native bridge commands or network endpoints. Windows and Android hosts must implement their own authenticated transport and explicit user approval before calling `applyApprovedProposal`; external callers must not treat this low-level method as authorization. The Studio UI approval dialog records a revision and model fingerprints at review time, rejecting changes between review and confirmation. The editor's proposal dialog can export a valid example JSON proposal for the selected screen. The API returns plain JSON-compatible values and never returns live model references. AI systems should generate proposals only; no automatic application is authorized.

## Round 6 integration approval contract

`reviewProposal(proposal)` validates and returns an in-memory review snapshot; `applyReviewedProposal(review)` rechecks the revision and fingerprints before applying. The host MUST show the review to a human and call apply only after explicit confirmation. This is not cryptographic authorization: never accept serialized reviews from an untrusted AI client. Proposals address screens by either layout path or stable `screen_...` ID. Canonical paths remain storage keys. Generated IDs for inserted controls are session-unique. Native navigation, popup execution, Android rebuilding and Windows file transport remain separate host responsibilities.

## Round 6 legacy drafts and replay protection

Saved project drafts continue to accept records without `id`, while rejecting duplicate paths and incorrect supplied screen IDs. Importing a replacement screen clears that screen's old undo/redo history, including when it was not currently open. Review objects are registered in a private WeakSet and consumed once when applied; fabricated JSON review objects and repeated application are rejected. This only protects the in-process adapter; the Windows/Android coordinator must still implement the visible approval decision and any persistent transaction log. Preview presets and popup rendering remain unchanged.
