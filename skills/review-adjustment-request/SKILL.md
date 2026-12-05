---
name: review-adjustment-request
description: Review a proposed write-off or refund on a completed settlement and recommend whether it can go to a second person for approval. Use when someone supplies a settlement, its earlier adjustments and a proposed adjustment. Produces a recommendation of eligible for approval, refuse with reasons, or more evidence needed. Never approves or posts.
---

# Review an adjustment request

## When to use
- A write-off or refund is proposed against a settlement and someone asks whether it is acceptable.
- Reviewing the approval path for adjustments, including who may approve.
- Explaining why an adjustment was refused.

## When not to use
- Checking the settlement and its postings as a whole: use `check-ledger-integrity`.
- Deciding whether a repeated request is a duplicate: use `distinguish-duplicate-from-revision`.
- Approving, rejecting or posting. This skill only recommends.

## Procedure
1. **Confirm the settlement is completed.** An adjustment applies to a finished settlement, not to a rejected, pending or compensated one.
2. **Name the type.** A write-off and a refund are different: different accounts, different limits, different meaning. Do not treat them as interchangeable.
3. **Read the earlier adjustments** on the same settlement. Limits apply to the total, so work out what capacity is left, not whether this one adjustment is small.
4. **Compare with the configured limit,** read from the policy. Do not state or assume a figure; if the policy is not given, say the limit is unknown.
5. **Check the evidence for the reason:** what the difference is, which records show it, and what is inferred. A reason with no evidence needs more evidence.
6. **Check the people.** The proposer must not be the approver, and the approver must hold the approving role. Approval is a recorded decision, not a sentence in a message.
7. **Check replay safety:** one stable key per request, so a retry cannot post twice, and a read-back of the result afterwards.
8. **Recommend one of three:** eligible for approval (state what the approver will see), refuse (state which rule), or more evidence needed (state what).

## Boundaries
- Never approve, reject, post or retry. The policy check, the approval workflow and the settlement service decide, inside a locked transaction.
- A limit check here is advice; the authoritative check is the one in the service, which can disagree with stale information.
- Do not invent a limit, a role or a policy.

## References
- [Invariants, including adjustment limits](../../docs/design/SETTLEMENT_PLATFORM_DESIGN.md#42-invariants)
- [A ledger adjustment](../../docs/design/SETTLEMENT_PLATFORM_DESIGN.md#92-a-ledger-adjustment)
- [Consistency, concurrency and failures](../../docs/design/SETTLEMENT_PLATFORM_DESIGN.md#10-consistency-concurrency-and-failures)
- [Governed agent design (E2A skill)](https://github.com/subhamviky/e2a-framework/blob/main/skills/design-governed-agent/SKILL.md)

## Evidence
Proposed skill behavior (unvalidated). The limits, locking and approval path are documented and tested in the services; an initial activation check on one host and model has been run (see [the evaluation](../EVALUATION.md)), but the quality of the advice has not been validated.

Example prompts that should activate it: "Can this write-off go for approval?"; "Why was this refund refused?" Prompts that should not: "Post the adjustment now."; "Summarize this contract."
