"""Review-only integration planning from independently collected branch diffs."""
from .branch_plan import merge_order

BRANCH_CHANGES = {
 "feat/android-engine": ("engineering/apk_engine/",),
 "feat/visual-editor": ("assets/designer.js","assets/projects.js","assets/workspace.css","docs/visual-editor.md"),
 "feat/windows-desktop": ("desktop/ApkResourceBrowser.java","desktop/Desktop.java","desktop/DesktopWorkspace.java","desktop/ModificationPlan.java","desktop/StudioDiff.java","desktop/StudioWorkbench.java","desktop/build.sh"),
 "feat/ai-automation": ("docs/AI_AUTOMATION.md","engineering/ai_automation.py","engineering/ai_bridge.py","engineering/ai_bridge_usage.md","engineering/ai_contract.json","engineering/ai_examples/","engineering/ai_proposals.py","engineering/ai_provider.py","engineering/ai_resource_proposal.py","engineering/ai_security.py","engineering/ai_transactions.py","engineering/ai_visual.py","engineering/ai_visual_intent.py","engineering/ai_workflow.py"),
}
BASE = "724cb42ac39e45452a3cbeec592ecd9b3115b3fb"
TARGET = "feat/appmechanic-integration"

def conflicts(changed_paths):
    """Only exact changed-file collisions; no prediction of Git's merge algorithm."""
    result=[]
    names=sorted(changed_paths)
    for i,a in enumerate(names):
        for b in names[i+1:]:
            same=sorted(set(changed_paths[a]) & set(changed_paths[b]))
            if same:
                result.append({"branches":[a,b],"paths":same})
    return result

def integration_manifest(heads, changed_paths):
    missing=set(BRANCH_CHANGES)-set(heads)
    if missing:
        raise ValueError("Missing reviewed branch heads: "+", ".join(sorted(missing)))
    return {"target":TARGET,"common_base":BASE,"heads":{k:heads[k] for k in sorted(BRANCH_CHANGES)},
            "order":[x for x in merge_order() if x in BRANCH_CHANGES or x=="feat/project-integration"],
            "changed_file_overlaps":conflicts(changed_paths),
            "merge_performed":False,"validation_performed":False}
