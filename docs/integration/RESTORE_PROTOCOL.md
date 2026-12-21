# Restore publication protocol

A restored project must not become visible to the app while files are being copied. Native adapters should create a unique, private staging directory and write an `.appmechanic-incomplete` marker before publishing files. After file-hash and native-schema validation, remove the marker. Discovery APIs must ignore all directories containing the marker.

`recovery_inventory` reports interrupted directories without deleting user data. Recovery and quarantine require explicit operator selection; stale directories are not auto-reused. This is a building block, not a complete transaction manager. Current `secure_archive.restore_new` does not yet use markers and should not be exposed to end users without the native adapter's readiness gate.

Never delete an existing destination or historical snapshot to make room for recovery. Keep an immutable verified backup before migration.
