# Schema and migration policy

Portable v1 is a strict archive envelope, not a claim of native Android/Windows format equivalence. `negotiate` rejects unknown formats, future versions and missing required capabilities. `migration_plan` explicitly refuses unregistered migrations rather than silently modifying project data. Importers must preserve an original archive and restore into a new destination. `inspect_backups` verifies every candidate and `recovery_plan` ranks intact backups by declared revision; revision numbers are untrusted until bound to a trusted ledger or external record. This is not an automatic restore.

Native adapters must declare source type, file inventory, capability flags and provenance. Credentials, private signing material and access tokens are prohibited from export staging. This prohibition is currently a contract and requires enforcement in each native adapter.
