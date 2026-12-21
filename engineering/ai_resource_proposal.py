"""Turn validated named-resource edits into reviewable, approval-gated proposals."""
from pathlib import Path
import xml.etree.ElementTree as ET

from engineering.ai_security import read_source, redact
from engineering.ai_proposals import save_proposal
from engineering.project import Project, ResourcePlan, xml


def from_plan(root, plan_data, store):
    project = Project(Path(root))
    if not isinstance(plan_data, dict):
        raise ValueError("Expected resource plan")
    # Metadata such as UI targets is descriptive and never authoritative.
    permitted = {key: plan_data[key] for key in ("tool", "project", "revision", "changes")}
    plan = ResourcePlan.parse(permitted)
    project.validate(plan)
    by_file = {}
    for change in plan.changes:
        by_file.setdefault(change.file, []).append(change)
    replacements = []
    for name, changes in by_file.items():
        before, checksum = read_source(project.root, name)
        if redact(before) != before:
            raise ValueError("Sensitive resource file cannot be proposed")
        root_element = xml(project.root / name)
        matched = set()
        for element in root_element:
            for change in changes:
                if element.tag == change.kind and element.get("name") == change.name:
                    element.text = change.after
                    matched.add(change.key)
        if matched != {change.key for change in changes}:
            raise ValueError("Resource targets changed")
        after = ET.tostring(root_element, encoding="unicode")
        if len(after.encode("utf-8")) > 48 * 1024:
            raise ValueError("Replacement exceeds allowed size")
        if before.lstrip().startswith("<?xml"):
            after = '<?xml version="1.0" encoding="utf-8"?>\n' + after
        replacements.append({"path": name, "before_sha256": checksum,
                             "after": after, "reason": "Approved resource value edits"})
    response = {"summary": "Named Android resource changes", "findings": [], "changes": replacements}
    return save_proposal(project.root, response, list(by_file), store)
