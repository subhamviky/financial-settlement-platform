---
name: check-ledger-integrity
description: Review a settlement request, its outcome or a proposed ledger change against the invariants of a double-entry settlement system. Use when someone supplies a settlement, its postings and status, or a change to ledger or settlement code, and wants to know whether the books can be trusted. Produces an invariant checklist with evidence seen, evidence missing and a verdict for each invariant. Read-only advice.
---

# Check ledger integrity

## When to use
- A person pastes a settlement, its ledger entries, its status and events, and asks "is this right?"
- Reviewing a change to settlement, ledger, outbox or recovery code.
- Explaining why a settlement ended rejected, completed or compensated.

## When not to use
- Reviewing a write-off or refund request: use `review-adjustment-request`.
- Deciding whether a repeated request is a duplicate or a revision: use `distinguish-duplicate-from-revision`.
- Matching bank lines to settlements: use `explain-payment-variance` (in the reconciliation repository).

## Procedure
1. **Establish the facts you were given:** tenant, request key, accounts, currency, amount, status, entries, events. Mark anything missing; do not fill it in.
2. **Request identity.** There should be one stable key per tenant and request. A repeat of a finished request returns the stored outcome. The same key with a different payload is a conflict, not a second effect.
3. **Amount precision.** Money is decimal with a fixed scale, carried as strings in events. Flag floats, silent rounding, or any step where the sum can change.
4. **Balance.** For each settlement, total debits equal total credits. Ledger entries are append-only: a correction is a new entry (a reversal), never an update or a delete.
5. **State.** Only legal transitions occur. Tell the outcomes apart: rejected (nothing posted), completed, compensated (reversal entries posted, balances restored, ledger balanced), and posted-but-unfinished (in flight, to be completed or compensated by recovery, not left).
6. **Policy gate.** No money moves unless the policy decision approved it.
7. **Events.** A state change and its event are written together; a consumer must tolerate the same event twice.
8. **Write the checklist:** one row per invariant, with the evidence you saw, the evidence missing, and a verdict of holds, violated or cannot tell. "Cannot tell" is a valid and common answer.

## Boundaries
- Read-only. This skill does not post, reverse, replay or approve anything, and it does not recompute balances as if it were the ledger.
- A verdict from pasted data is only as good as the data. The ledger service, its transactions and constraints, and its tests are what enforce the invariants.
- Do not copy limits or sample amounts into the answer; name the policy or configuration that owns them.

## References
- [Design principles and invariants](../../docs/design/SETTLEMENT_PLATFORM_DESIGN.md#42-invariants)
- [Consistency, concurrency and failures](../../docs/design/SETTLEMENT_PLATFORM_DESIGN.md#10-consistency-concurrency-and-failures)
- [Data design](../../docs/design/SETTLEMENT_PLATFORM_DESIGN.md#6-data-design)
- [Replay-safe execution (E2A skill)](https://github.com/subhamviky/e2a-framework/blob/main/skills/design-replay-safe-execution/SKILL.md)
- [The calibration principle](https://github.com/subhamviky/e2a-framework/blob/main/reference/calibration-principle.md)

## Evidence
Proposed skill behavior (unvalidated). The invariants and their enforcement are documented in the design and covered by the service's tests and CI; an initial activation check on one host and model has been run (see [the evaluation](../EVALUATION.md)), but the quality of the advice has not been validated.

Example prompts that should activate it: "Here are the entries for this settlement; do they balance and is the status legal?"; "Does this ledger change keep entries append-only?" Prompts that should not: "Approve this write-off."; "Which cloud should this run on?"
