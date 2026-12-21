package com.blacklabs.appmechanic;

import java.util.*;
import org.json.*;

/** Human-reviewable modification plan; edits are never applied automatically. */
final class ModificationPlan {
    private ModificationPlan(){}
    static String summarize(String original,String proposed) throws Exception {
        JSONObject before=Blueprint.read(original);
        JSONObject after=Blueprint.read(proposed);
        if(!before.getString("id").equals(after.getString("id")))
            throw new IllegalArgumentException("Project ID cannot change in a modification plan.");
        StringBuilder report=new StringBuilder();
        report.append("APP MECHANIC — REVIEW MODIFICATION PLAN\n\n");
        report.append("Project: ").append(before.getString("name")).append("\n");
        report.append("Format: studio.flow/1\n");
        report.append("Scope: Studio project UI and navigation only.\n");
        report.append("No APK bytecode or external application is modified.\n\n");
        report.append(StudioDiff.compare(original,proposed));
        report.append("\nReview the proposed JSON before applying. Existing changes remain undoable.\n");
        return report.toString();
    }
}
