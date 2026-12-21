# Integration lock and adapter boundaries

`ProjectLock` creates a per-workspace exclusive directory with an owner token. It prevents concurrent cooperating writers; it is **not** an OS-enforced mandatory lock and does not automatically reclaim stale locks. Never remove another process's lock without manual recovery.

`transfer_plan` evaluates capabilities of the Android private vault, Windows Blueprint, and Android source tree. Descriptors are negotiation metadata, not conversion implementations. A transfer with missing or unsupported capabilities is rejected rather than dropping files.

The native Windows ZIP (`project.json`) and portable v1 ZIP (`manifest.json`, `files/`) remain separate formats. AI proposal approval and Android APK signing remain native responsibilities. No merge or native branch modifications occurred.
