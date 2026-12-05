---
name: distinguish-duplicate-from-revision
description: Decide whether a repeated charge, payment or request is an exact replay, a true duplicate, a legitimate revision or a distinct item that only looks alike. Use when the same identity appears again with the same or a different amount, or when choosing what an idempotency key should be made from. Produces a classification, the identity used, the evidence and the control weight the risk justifies. Advisory only.
---

# Distinguish a duplicate from a revision

## When to use
- The same charge, invoice or payment shows up twice, perhaps with a different amount.
- Designing or reviewing what an idempotency key or a duplicate rule is built from.
- Deciding whether a flow needs business-layer controls or only simple deduplication.

## When not to use
- Checking postings and balances: use `check-ledger-integrity`.
- Matching bank lines to settlements: use `explain-payment-variance`.
- Designing retries and recovery: use `design-replay-safe-execution` (E2A).

## Procedure
1. **Name the business identity.** Which fields make two records "the same thing" in the business sense (for a charge: what it is for, at which level, against which agreement)? Say it before looking at amounts.
2. **Ask the three calibration questions.** Can the amount legitimately change after the process starts (input mutability)? Can two records with the same type and amount mean different things (output ambiguity)? What does a wrong posting cost (audit exposure)? The answers set how much control is justified.
3. **Choose the key accordingly.** If amounts can legitimately change, the key must come from the business identity, not a hash of the payload; otherwise a revision looks like a new request, or a duplicate hides a real change. If they cannot, a standard request-level key is enough.
4. **Keep two identities apart.** The *business identity* says what the thing is and stays stable across revisions. The *operation identity* (an idempotency key, or a revision number or version from the authoritative source) says which change this is. A legitimate revision keeps the business identity and carries its own controlled operation identity or version. If it reused the original operation key it would be answered with the stored result and the change would be lost; if it had no operation identity, a replay of the revision could not be told from a second revision.
5. **Classify the repeat:**
   - *Exact replay:* same key, same payload. Return the stored result; nothing new happens.
   - *Duplicate:* same business identity, same effect, arriving by a different route or key. Suppress it and record that it was suppressed.
   - *Revision:* same business identity, a new operation identity or version, and a changed amount from an authoritative source. Route it as a valid update with its own audit trail, never as a second charge. The same revision replayed is an exact replay of that operation.
   - *Same key, different payload:* a typed conflict. Do not execute it and do not silently ignore it.
   - *Look-alike:* same amount and type but a different business meaning. Treat as distinct.
6. **Name the evidence for each call:** the source of the revision, its sequence or version, who changed it, and when. A revision with no authoritative source is a hold, not an update.
7. **When you cannot tell, hold it** for reconciliation or a dispute workflow. Do not guess in either direction.
8. **Match the control to the risk.** Low exposure: infrastructure or request-level deduplication. High exposure: business-layer identity, an append-only ledger, a first-class dispute path. Over-engineering is a design failure as much as under-engineering.

## Boundaries
- This skill classifies and advises. It does not suppress, post or update anything. Keys, constraints and ledger rules are enforced in code and tested there.
- Do not claim exactly-once delivery. Delivery repeats; the effect is what is made once.
- Do not copy thresholds or amounts into the answer.

## References
- [The calibration principle](https://github.com/subhamviky/e2a-framework/blob/main/reference/calibration-principle.md)
- [Financial integrity, correct by design](https://github.com/subhamviky/e2a-framework/blob/main/README.md#11-financial-integrity--correct-by-design)
- [Invariants](../../docs/design/SETTLEMENT_PLATFORM_DESIGN.md#42-invariants)
- [Replay-safe execution (E2A skill)](https://github.com/subhamviky/e2a-framework/blob/main/skills/design-replay-safe-execution/SKILL.md)

## Evidence
Proposed skill behavior (unvalidated). The reasoning is documented in the calibration principle and applied in the idempotency and duplicate handling of the reference applications; an initial activation check on one host and model has been run (see [the evaluation](../EVALUATION.md)), but the quality of the advice has not been validated.

Example prompts that should activate it: "A carrier invoice arrived twice with different totals. Duplicate or revision?"; "What should this idempotency key be made from?" Prompts that should not: "Reverse this posting."; "Draft a customer email."
