# Round 5 — Windows desktop integration boundaries

The Windows desktop is the central entry point for portable Studio projects. The project explorer, designer, preview, modification review, revision history, and portable ZIP export operate on validated studio.flow/1 JSON. APK resource inspection remains strictly read-only and does not transform arbitrary APK screens into Studio controls.

## External Android engine adapter

`DesktopIntegration` declares ANALYZE, MODIFY, REBUILD, SIGN, EXPORT operations with typed requests, results, cancellation polling and progress callbacks. No adapter is registered by default; unsupported operations fail visibly and do not pretend to succeed.

A production adapter must supply: (1) an APK analyzer with safe binary-manifest/resource/DEX handling; (2) authorized modification plan semantics and conflict checks; (3) rebuild and alignment support; (4) signing credentials and verification; (5) atomic export with output ownership; (6) cooperative cancellation, error codes and trustworthy progress. The adapter must not silently modify source APKs or apply AI proposals without explicit approval.

## Reviewed proposals

The desktop accepts a portable Studio JSON proposal file, validates both versions with Blueprint and ModificationPlan, displays the change summary, and requires explicit approval before changing the editor. It does not call a remote AI service or imply that an AI backend is connected. Approved edits remain unsaved until the user saves a workspace revision.

## Current limitations

- External Android adapter is not implemented or registered. The Android adapter menu reports missing dependencies instead of running a simulated operation.
- The existing built-in Studio APK packaging/signing path uses FlowPackage and a compatible PKCS12 development keystore. It does not rebuild arbitrary APKs.
- Cancellation in the existing build pipeline is best-effort. The new adapter contract supports cooperative cancellation, but no external adapter is installed.
- APK inspection and resource browsing are read-only and are not a decompiler or Android UI import tool.
- Progress remains indeterminate for built-in operations that do not report progress.
- Portable project schema remains studio.flow/1; no new required fields are introduced.
- Java 17, JSON-java, apksig, ECJ, bundled runtime assets and signing credentials remain packaging dependencies.
- No builds, tests, CI checks or runtime validation were run, as requested.
