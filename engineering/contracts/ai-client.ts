/** AppMechanic trusted local IPC contract. No transport or authentication is supplied. */
export type Revision = string;
export type ProposalId = string;
export type RunId = string;
export type Change = { path: string; before_sha256: string; after: string; reason: string };
export type Diff = { path: string; reason: string; diff: string };
export type Proposal = {
  id: ProposalId; status: string; project: string; revision: Revision;
  source: string; selected: string[];
  response: { summary: string; findings: string[]; changes: Change[] };
  diffs: Diff[]; review_fingerprint: string;
};
export type ResourceChange = { file: string; kind: "string" | "color"; name: string; before: string; after: string };
export type ResourcePlan = { tool: "resources.build"; project: string; revision: Revision; changes: ResourceChange[] };
export type WorkflowStep = { id: string; files: string[]; instruction: string; depends_on: string[] };
export type ProjectPrecondition = { project?: string; revision?: Revision };
export type AIRequest =
  | ({ action: "catalog"; source: string } & ProjectPrecondition)
  | ({ action: "visual_suggest" | "visual_propose"; source: string; instruction: string } & ProjectPrecondition)
  | ({ action: "source_propose"; source: string; files: string[]; instruction: string; disclosure_approved: true } & ProjectPrecondition)
  | ({ action: "proposal_from_plan"; source: string; plan: ResourcePlan } & ProjectPrecondition)
  | ({ action: "proposal_review" | "proposal_cancel" | "proposal_rollback"; proposal_id: ProposalId; approved?: boolean } & ProjectPrecondition)
  | ({ action: "proposal_apply"; proposal_id: ProposalId; destination: string; approved: true; review_fingerprint: string } & ProjectPrecondition)
  | ({ action: "workflow_create"; source: string; steps: WorkflowStep[]; disclosure_approved: true } & ProjectPrecondition)
  | { action: "workflow_resume" | "workflow_status" | "workflow_cancel"; run_id: RunId }
  | { action: "recovery_status" };
export type AIResult<T = unknown> =
  | { ok: true; data: T }
  | { ok: false; error: { code: string; message: string; retryable: boolean } };
export interface TrustedAITransport {
  dispatch(request: AIRequest): Promise<AIResult>;
}
/** Never call proposal_apply until the user has inspected diffs and approved. */
export async function reviewThenApply(
  transport: TrustedAITransport, id: ProposalId, destination: string,
  confirm: (proposal: Proposal) => Promise<boolean>,
): Promise<AIResult> {
  const reviewed = await transport.dispatch({ action: "proposal_review", proposal_id: id });
  if (!reviewed.ok) return reviewed;
  const proposal = reviewed.data as Proposal;
  if (proposal.status !== "pending" || !proposal.review_fingerprint || !Array.isArray(proposal.diffs))
    return { ok: false, error: { code: "invalid_review", message: "Proposal is not reviewable", retryable: false } };
  if (!(await confirm(proposal)))
    return { ok: false, error: { code: "not_approved", message: "User declined proposal", retryable: false } };
  return transport.dispatch({ action: "proposal_apply", proposal_id: id, destination,
    approved: true, review_fingerprint: proposal.review_fingerprint,
    project: proposal.project, revision: proposal.revision });
}
