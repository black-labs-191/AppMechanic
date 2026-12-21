# Windows Desktop Integration — Round 4

## Supported workflow

1. Create a portable Studio project or open/import an existing one.
2. Use the Visual designer tab to edit screens and component properties; the Studio JSON tab is the same document.
3. Inspect an APK offline. APK inspection is read-only and is **not** an import of APK layouts into a Studio project.
4. Preview the Studio document. Use Plan modifications to review a validated JSON change and explicitly approve it.
5. Save the project to the local workspace to create a revision boundary; compare or restore saved revisions via History.
6. Export a saved project as a portable ZIP containing project.json. Build and sign a Studio APK with an existing single-key PKCS12 development keystore.

## Dependencies and blockers

- Java 17, Swing, JSON-java 20250517, apksig, ECJ, and bundled runtime template.axml/classes.dex are needed by desktop/build.sh and the existing packaging implementation.
- Build/sign targets Studio projects through FlowPackage; it does not patch arbitrary third-party APKs. Importing an APK for inspection cannot populate editable Studio screens.
- PKCS12 signing requires an existing compatible private key and password; keystore creation and alias selection are not provided by the desktop UI.
- Background cancellation is best-effort: cancellation interrupts the worker but the existing FlowPackage/build pipeline has no cooperative cancellation contract. A partially produced output must be inspected before retrying.
- The progress bar is indeterminate because the underlying packaging and ZIP inventory interfaces expose no progress callbacks.
- Studio schema remains studio.flow/1; the desktop changes do not add schema fields.
- No tests, builds, CI checks or runtime verification were performed in this round at the user's request.
