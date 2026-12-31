# Agent guide: financial-settlement-platform

For coding agents and new contributors. This file is a map. It links to the authoritative documents and does not repeat them.

## What this repository is
The deterministic system of record of the order-to-cash landscape: `settlement-service` (Java, moves money exactly once, balanced ledger, events) and `audit-ai-service` (Python, an E2A agent that explains risky settlements but never decides or moves money). It is an architecture reference implementation with no production claims.

## Where the truth lives
| Question | Authoritative document |
|---|---|
| What must the system do? (use cases UC, business rules BR, acceptance criteria AC) | [docs/requirements/REQUIREMENTS.md](docs/requirements/REQUIREMENTS.md) |
| What must always hold? (invariants I-1 to I-9) and how is the system built? | [docs/design/SETTLEMENT_PLATFORM_DESIGN.md](docs/design/SETTLEMENT_PLATFORM_DESIGN.md), section 4.2 for the invariants |
| Why was it built this way? | [docs/engineering/adr/](docs/engineering/adr/) |
| Security, data classification, operations | [docs/engineering/security/](docs/engineering/security/), [docs/engineering/operations/](docs/engineering/operations/) |
| Event and tool interfaces | [contracts/](contracts/) |
| Which requirement or invariant is enforced where, and verified by which test? | [specs/](specs/README.md) |
| Framework rules (lifecycle, idempotency, governed actions) | The E2A [engineering constitution](https://github.com/subhamviky/e2a-framework/blob/main/docs/constitution.md) (principles C-1 to C-9, each tied to its enforcement), the [calibration principle](https://github.com/subhamviky/e2a-framework/blob/main/reference/calibration-principle.md) and the framework design documents. Applications inherit these principles and may add their own; they may not weaken them. |

If two documents disagree, say so in your change and fix the documentation; do not pick silently. The requirements file is a v1 baseline, and the design document describes the current system.

## How code is written here
Full standard: [coding standard](https://github.com/subhamviky/e2a-framework/blob/main/docs/coding-standard.md). Names for each service: [settlement-service](settlement-service/coding_convention.toml), [audit-ai-service](audit-ai-service/coding_convention.toml).

State
- Pass request data through parameters: `ctx` (read-only) and a typed state. Never store it on `self`.
- `self` holds only what belongs to the class for its whole life: clients, stores, limits, settings, locks.
- Return one result. If a method handles several items, return `data`, `failed_keys` and `messages`.
- At most five parameters besides `self` and `ctx`. Above that, use a typed state or a frozen dataclass.
- Never rename an E2A hook parameter, a state field, or a stored or public name.

Names
- keys: `order_keys` | table: `order_list` | table by key: `orders_by_key`
- structure: `order_state` or `order` | changed by the method: `order_draft` | context: `ctx`
- output: `result.data`, `result.failed_keys`, `result.messages`
- local: `total_amount` | class-wide: `self._limits` | constant: `MAX_ITEMS`
- No single letters or generic names such as `data`, `raw` or `item` for parameters.
- Java uses the same names in camelCase: `orderKeys`, `orderList`, `ordersByKey`, `orderDraft`, `totalAmount`, `limits`, `MAX_ITEMS`. Java is checked in review, not by a tool.

Working order
1. Read the requirement or invariant. If behaviour changes, change that text first and get it agreed.
2. Write the code and the test, and link them in [`specs/`](specs/README.md).
3. Update the README, design documents and changelog.
4. Run the verify commands below.

Existing code: apply this to what you add or change. Do not rename other code on the way.

## Rules for changes
1. **Spec first.** Read the use case, rule and invariants your change touches. If behaviour changes, change the requirement or design document in the same change, before or with the code.
2. **Never weaken an invariant.** I-1 to I-9 are not tuned per feature. A change that needs an exception needs a new ADR and a changed invariant, reviewed by a person.
3. **A model never moves money.** The policy gate and the ledger are deterministic. The audit agent explains and flags; a flag needs confirmation from the settlement service (I-9).
4. **Reuse the framework.** Idempotency claims, consumers, release gates and identity come from E2A. Do not re-implement them here.
5. **Every acceptance criterion has a test.** Add or update the test, then update [specs/traceability.toml](specs/traceability.toml) and [specs/invariants.toml](specs/invariants.toml).
6. **No secrets, project IDs, account IDs or personal data** in code, docs, tests or logs.
7. **Do not copy policy limits into new documents.** Refer to the requirement that states them.

## Verify before you finish
```bash
python tools/validate_specs.py                              # links between specs, code and tests
python -m unittest discover -s tools -p "test_validate_specs.py"
python tools/validate_skills.py                             # if you touched skills/
(cd settlement-service && mvn -B verify)                    # Java tests
(cd audit-ai-service && poetry install && poetry run pytest -q && poetry run python -m e2a.conformance --strict src)
```
Run only what your change touches, but `validate_specs.py` is cheap and should always pass.

## Known gaps
`python tools/validate_specs.py` prints the invariants and requirements that have no test, with the reason. Close a gap with a test, or leave the stated reason; do not delete the entry.
