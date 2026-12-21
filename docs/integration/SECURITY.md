# Secure archive intake v1

`project_integration.secure_archive.inspect_archive` verifies the v1 manifest and checks ZIP member types, compression methods, expansion ratio, archive size and symlink metadata. `restore_new` re-hashes extracted bytes and refuses to overwrite an existing destination.

**Limit:** The exclusive destination creation prevents overwrites, but publishing multiple files is not atomic and a crash can leave a partial new directory. Use a staging marker or native transaction directory before presenting it to users. The original `import_project` remains for backward compatibility and should not be exposed as the hardened UI import entry point.

This is defensive code without execution validation, as requested.
