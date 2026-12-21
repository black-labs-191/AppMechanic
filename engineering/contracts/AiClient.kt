package com.blacklabstech.appmechanic.ai.contract

/**
 * Shared contract for an authenticated local bridge implemented by the host app.
 * The Python AI backend does not itself expose Android IPC.
 */
sealed interface AiRequest {
    data class Catalog(val source: String) : AiRequest
    data class VisualSuggest(val source: String, val instruction: String) : AiRequest
    data class VisualPropose(val source: String, val instruction: String) : AiRequest
    data class SourcePropose(val source: String, val files: List<String>, val instruction: String, val disclosureApproved: Boolean) : AiRequest
    data class ProposalReview(val proposalId: String) : AiRequest
    data class ProposalCancel(val proposalId: String) : AiRequest
    data class ProposalApply(
        val proposalId: String, val destination: String,
        val approved: Boolean, val reviewFingerprint: String
    ) : AiRequest
    data class ProposalRollback(val proposalId: String, val approved: Boolean) : AiRequest
    data class WorkflowCreate(val source: String, val steps: List<WorkflowStep>, val disclosureApproved: Boolean) : AiRequest
    data class WorkflowResume(val runId: String) : AiRequest
    data class WorkflowStatus(val runId: String) : AiRequest
    data class WorkflowCancel(val runId: String) : AiRequest
    data object RecoveryStatus : AiRequest
}
data class WorkflowStep(val id: String, val files: List<String>, val instruction: String, val dependsOn: List<String>)
data class SourceChange(val path: String, val beforeSha256: String, val after: String, val reason: String)
data class ProposalDiff(val path: String, val reason: String, val diff: String)
data class ProposalReview(
    val id: String, val status: String, val project: String, val revision: String,
    val summary: String, val changes: List<SourceChange>,
    val diffs: List<ProposalDiff>, val reviewFingerprint: String
)
data class BridgeError(val code: String, val message: String, val retryable: Boolean)
sealed interface BridgeResult<out T> {
    data class Success<T>(val data: T) : BridgeResult<T>
    data class Failure(val error: BridgeError) : BridgeResult<Nothing>
}
interface TrustedAiClient {
    suspend fun request(request: AiRequest): BridgeResult<Any>
}
