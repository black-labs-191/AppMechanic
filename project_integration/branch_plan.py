"""Read-only branch integration contract and dependency planning."""
from dataclasses import dataclass

@dataclass(frozen=True)
class IntegrationUnit:
    branch: str
    owns: tuple[str, ...]
    requires: tuple[str, ...]

UNITS = (
    IntegrationUnit("feat/android-engine", ("engineering/apk_engine/",), ()),
    IntegrationUnit("feat/visual-editor", ("assets/", "docs/visual-editor.md"), ("feat/android-engine",)),
    IntegrationUnit("feat/windows-desktop", ("desktop/",), ("feat/android-engine",)),
    IntegrationUnit("feat/ai-automation", ("engineering/ai_*.py",), ("feat/android-engine",)),
    IntegrationUnit("feat/project-integration", ("project_integration/", "docs/integration/"), ("feat/android-engine", "feat/visual-editor", "feat/windows-desktop", "feat/ai-automation")),
)

def merge_order(units=UNITS):
    """Deterministic topological recommendation; never performs a merge."""
    by_name = {unit.branch: unit for unit in units}
    if len(by_name) != len(units):
        raise ValueError("Duplicate integration branch")
    remaining = set(by_name)
    ordered = []
    while remaining:
        ready = sorted(name for name in remaining if all(dep in ordered for dep in by_name[name].requires))
        if not ready:
            raise ValueError("Cyclic or unknown branch dependencies")
        ordered.extend(ready)
        remaining.difference_update(ready)
    return ordered

def overlap_report(branch_paths):
    """Report exact same-file overlaps; caller supplies reviewed changed-file paths."""
    result = []
    names = sorted(branch_paths)
    for i, first in enumerate(names):
        for second in names[i+1:]:
            overlap = sorted(set(branch_paths[first]) & set(branch_paths[second]))
            if overlap:
                result.append({"branches": [first, second], "files": overlap})
    return result
