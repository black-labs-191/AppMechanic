package com.blacklabstech.appmechanic.ai.contract

/**
 * Android host boundary: the app must provide a trusted, authenticated IPC service.
 * It must never launch arbitrary shell commands or expose API keys to untrusted apps.
 */
interface AiHostChannel {
    suspend fun exchange(request: Map<String, Any?>): Map<String, Any?>
}

class AndroidAiHost(private val channel: AiHostChannel) {
    suspend fun dispatch(request: AiRequest): BridgeResult<Map<String, Any?>> {
        val payload: Map<String, Any?> = when (request) {
            is AiRequest.Catalog -> mapOf("action" to "catalog", "source" to request.source)
            is AiRequest.VisualSuggest -> mapOf("action" to "visual_suggest", "source" to request.source, "instruction" to request.instruction)
            is AiRequest.VisualPropose -> mapOf("action" to "visual_propose", "source" to request.source, "instruction" to request.instruction)
            is AiRequest.SourcePropose -> mapOf("action" to "source_propose", "source" to request.source, "files" to request.files, "instruction" to request.instruction, "disclosure_approved" to request.disclosureApproved)
            is AiRequest.ProposalReview -> mapOf("action" to "proposal_review", "proposal_id" to request.proposalId)
            is AiRequest.ProposalCancel -> mapOf("action" to "proposal_cancel", "proposal_id" to request.proposalId)
            is AiRequest.ProposalApply -> mapOf("action" to "proposal_apply", "proposal_id" to request.proposalId,
                "destination" to request.destination, "approved" to request.approved, "review_fingerprint" to request.reviewFingerprint)
            is AiRequest.ProposalRollback -> mapOf("action" to "proposal_rollback", "proposal_id" to request.proposalId, "approved" to request.approved)
            is AiRequest.WorkflowCreate -> mapOf("action" to "workflow_create", "source" to request.source,
                "disclosure_approved" to request.disclosureApproved, "steps" to request.steps.map { mapOf("id" to it.id, "files" to it.files, "instruction" to it.instruction, "depends_on" to it.dependsOn) })
            is AiRequest.WorkflowResume -> mapOf("action" to "workflow_resume", "run_id" to request.runId)
            is AiRequest.WorkflowStatus -> mapOf("action" to "workflow_status", "run_id" to request.runId)
            is AiRequest.WorkflowCancel -> mapOf("action" to "workflow_cancel", "run_id" to request.runId)
            AiRequest.RecoveryStatus -> mapOf("action" to "recovery_status")
        }
        return try {
            val result = channel.exchange(payload)
            if (result["ok"] == true) {
                @Suppress("UNCHECKED_CAST")
                BridgeResult.Success(result["data"] as? Map<String, Any?> ?: mapOf("value" to result["data"]))
            } else {
                val error = result["error"] as? Map<*, *>
                BridgeResult.Failure(BridgeError(error?.get("code") as? String ?: "host_error",
                    error?.get("message") as? String ?: "AI operation rejected",
                    error?.get("retryable") == true))
            }
        } catch (_: Exception) {
            BridgeResult.Failure(BridgeError("host_transport_error", "AI host unavailable", true))
        }
    }
}
