# Portable project management

Python API (not yet wired to app UI):

```python
from project_integration import export_project, verify_project, import_project
from project_integration.history import append_revision, read_history

export_project('my-project', 'backup.amp', project_id='project-123', revision=1)
metadata = verify_project('backup.amp')
import_project('backup.amp', 'restored-project')  # must not exist
append_revision('my-project/history.jsonl', 0, {'operation': 'snapshot'})
```

Do not put signing keys, tokens, private certificates, or credentials in the export directory. The history ledger requires a single-writer external lock and is not tamper-proof against an attacker who can rewrite the entire ledger. No tests, builds, or CI checks were executed in this branch session.
