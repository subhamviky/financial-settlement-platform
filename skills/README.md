# Skills

Portable, read-only skills about financial rigor in settlement systems, in the [Agent Skills format](https://agentskills.io/specification)
(`name`, `description`, then instructions). They work on data a person supplies (a settlement, its entries, a request) and
need no access to a running service.

| Skill | Use it to | Output |
|---|---|---|
| [`check-ledger-integrity`](check-ledger-integrity/SKILL.md) | review a settlement, its postings and status, or a ledger change | an invariant checklist with evidence, gaps and a verdict |
| [`review-adjustment-request`](review-adjustment-request/SKILL.md) | review a proposed write-off or refund | eligible for approval, refuse, or more evidence needed |
| [`distinguish-duplicate-from-revision`](distinguish-duplicate-from-revision/SKILL.md) | tell a replay, a duplicate, a revision and a look-alike apart | a classification, the identity used, the control weight |

Related: [`explain-payment-variance`](https://github.com/subhamviky/payment-reconciliation-engine/tree/main/skills) (reconciliation), and the design skills in [`e2a-framework`](https://github.com/subhamviky/e2a-framework/tree/main/skills).

## What a skill is and is not here
- **Procedural knowledge** for an agent or a person: when to apply it, the steps, what to refuse, where authority lives.
- **Not a control.** Idempotency claims, the policy gate, balanced postings, adjustment limits and approval are enforced by the service and its tests. A skill cannot post, approve or reverse anything.
- These are reference practices for the synthetic reference application. They are not accounting or regulatory advice and make no compliance claim.
- No credentials, no service calls, no scripts.

## Evidence labels
Each skill states its evidence kind. All are currently **proposed skill behaviour (unvalidated)**; an initial activation check is recorded in [EVALUATION.md](EVALUATION.md); the quality of the advice has not been validated.

## Install on Claude Code
Claude Code reads skills from `.claude/skills/<name>/SKILL.md` or `~/.claude/skills/<name>/SKILL.md`, not from a repository-root `skills/` folder. Keep this folder as the single source and link it:

```bash
mkdir -p ~/.claude/skills
for d in skills/*/; do ln -sfn "$(pwd)/$d" ~/.claude/skills/"$(basename "$d")"; done
```

## Checks
`python tools/validate_skills.py` verifies structure only: metadata, required sections, resolving links and anchors, no secrets, no copied amounts. The `skills-ci` workflow runs it on changes to `skills/`. It does not show that an agent activates or follows a skill.

## Evaluation

Activation results from a first matrix run (n=1, one host and model) are in [EVALUATION.md](EVALUATION.md). Answer quality is still unvalidated.
