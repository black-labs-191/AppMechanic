> Historical baseline. Use [the current audit](FOUNDATION.md) and [delivery ledger](DELIVERY.md) for version 1.3 and the revised phase order.

# AppMechanic AI Pro • engineering audit

## Baseline

Audited commit `2985011` (1.1.0, API 26–35 target range, no maximum SDK). The clean checkout matched GitHub main. Rebuilt using the existing scripts. APK v2/v3 verification, 49 Java checks, simulated bridge browser flows and AAPT2 preview XML compilation and linking passed. There was no connected Android device. No live model request was made.

| Layer | Existing implementation | Finding and Phase 1 decision |
| --- | --- | --- |
| Android shell | Single Java Activity, bundled HTML/CSS/JS in WebView, JSON messages, Android document picker | Reuse the local UI and native bridge. Make settings persist without saving package contents or API keys. Keep navigation away from imported content. |
| Workspace | Archive indexes ZIPs with bounds and path checks. VisualIndex reads a subset of binary XML and string tables. PackageManager reads metadata. | Preserve originals. Keep session edits separate from files and exported XML. Avoid running code from an archive. |
| UI | studio.js combines routing, the bridge, home, text and file tools. designer.js manages layout drafts and snapshots. Light-only CSS and session-specific tabs. | Isolate navigation and personalization from the editors. Build the browser preview from the actual packaged sample. |
| AI | Assistant.java sends selected text or a buffer and a prompt to the OpenAI Responses API after confirmation. | No agent runtime. Preserve opt-in review. Never treat model output as commands. |
| Build | Linux shell, pinned SDK 35 downloads, ECJ, D8, AAPT2, zipalign, debug key and apksigner. GitHub Actions verifies its uploaded artifact. | This builds AppMechanic itself. It is not an end-user compiler. Keep the existing path and extend tests. |

## Risks and gates

- Activity or process death can lose drafts. Recent documents are handles to original files, not snapshots. Keep explicit export and discard controls until recovery storage is implemented.
- The worker serializes requests. Large base64 JSON replies and resource tables can exhaust small heaps. Measure memory on low-RAM phones before expanding file limits. Add streaming and cancellation in later phases.
- The WebView bridge is privileged. Imported text must remain escaped. Never load untrusted documents into the bridge, expose an unrestricted tool executor or retain API keys in preferences, logs or the preview.
- Component, layout and string resolution are best effort. A reconstructed screen cannot prove runtime behavior. Split installs, Compose, server state, signature trust and launch behavior require distinct test paths.
- CI generates a new debug certificate on clean machines. Release distribution needs controlled keys, version policy and a migration plan. Test upgrades, TalkBack, back gestures, insets, picker cancellation, large text, offline behavior, revocation and OEM WebViews on hardware.
- Test scope is reported per build. Browser fixtures exercise UI contracts, not Android framework calls. No emulator, physical device or remote model has been certified by these checks.
