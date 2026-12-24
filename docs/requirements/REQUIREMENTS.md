# Settlement — Requirements

**Repository:** `financial-settlement-platform` · **Status:** v1 baseline (framework-consumption build)

> **Authority.** This document is the requirements baseline: use cases (UC), business rules (BR) and acceptance criteria (AC) keep their IDs. The invariants (I-n) are defined in the [design document](../design/SETTLEMENT_PLATFORM_DESIGN.md#42-invariants). The links from these IDs to code and tests are in [`specs/`](../../specs/README.md) and checked by `tools/validate_specs.py`. Where this baseline and the design document differ (for example the cloud target), the design document describes the current system; the difference is a documentation fix, not a licence to ignore either.

| | |
|---|---|
| **Purpose** | The deterministic system of record of the Order-to-Cash landscape: it moves money between ledger accounts exactly once, never leaves the ledger unbalanced, and announces every outcome as an event. A Python audit service explains risky settlements with an E2A agent, but never decides or moves money. |
| **Services** | `settlement-service` (Java 21, Spring Boot 3.5, CQRS) and `audit-ai-service` (Python 3.12, FastAPI, E2A agent + RAG) |
| **Cloud target** | Azure, as Terraform only (Container Apps, Service Bus, Key Vault, PostgreSQL Flexible Server), tested against mock providers |
| **Changes from the original spike** | Three Java services (orchestrator, ledger, audit) become one Java service with explicit CQRS paths and an in-process orchestrated saga, plus a separate Python audit service. Kafka is replaced by a transactional outbox with a pull feed (a broker adapter is a later step). The AI audit moves from Spring AI to Python, as agreed: Java for deterministic, Python for AI. |

---

## 1. Context

```text
                       POST /api/v1/settlements  (Idempotency-Key, X-Tenant-Id)
   client / O2C agent ─────────────────────────────────────────────┐
                                                                   ▼
┌───────────────────────────── settlement-service (Java) ──────────────────────────────┐
│  SettlementController ─► SettlementOrchestrator (E2A BaseOrchestrator, idempotency)  │
│        │ command                                   │ query                           │
│        ▼                                           ▼                                 │
│  SubmitSettlementCommandService           SettlementQueryService / AccountQuery…    │
│   (E2A BaseCommandService.mutate)          (E2A BaseQueryService.fetch)             │
│        │ 1. SettlementPolicyAgent (G2C-generated E2A agent, deterministic gate)      │
│        │ 2. SettlementSaga: T1 ledger post ─► clearing ─► T2 complete | T3 compensate│
│        ▼                                                                             │
│  PostgreSQL (H2 locally): settlement · account · ledger_entry · outbox_event ·       │
│                           idempotency_record                                         │
│        │ outbox relay (log publisher; Service Bus adapter later)                     │
│        └─► GET /api/v1/events?afterSequence=  (ordered pull feed)                    │
└───────────────────────────────────────────┬──────────────────────────────────────────┘
                                            │ events (contract v1) + confirmation reads
┌───────────────────────────── audit-ai-service (Python) ──────────────────────────────┐
│  poll feed ─► de-duplicate (E2A claim) ─► risk rules (DSA) ─► confirm with the       │
│  system of record ─► retrieve policies (E2A BaseRAGPipeline) ─► explain               │
│  (SettlementAuditAgent: E2A BaseAgent + SimulatedLLMService) ─► findings API          │
└──────────────────────────────────────────────────────────────────────────────────────┘
```

*Probabilistic intelligence explains; deterministic controls decide, execute and confirm.*

---

## 2. Use cases

| ID | Use case | Actor | Outcome |
|---|---|---|---|
| UC-1 | Submit a settlement | Client, O2C agent (later) | Money moves from payer to payee exactly once, or the settlement is rejected or compensated with a reason |
| UC-2 | Retry a submission | Client | The original result is returned; nothing is executed again |
| UC-3 | Read a settlement and an account balance | Client, audit service | Current, tenant-scoped state |
| UC-4 | Consume settlement events | Audit service, reconciliation engine (later) | Ordered events after a known position |
| UC-5 | Audit settlement outcomes | Audit service | Every completed or compensated settlement gets a verdict: CLEARED, FLAGGED or UNCONFIRMED |
| UC-6 | Review findings | Compliance, operations | Findings with explanation, cited policies and groundedness score |

---

## 3. Business rules

| ID | Rule |
|---|---|
| BR-1 | A settlement moves an amount (two decimals, > 0) between two different accounts of the same tenant and currency. |
| BR-2 | **Policy gate, before any money moves:** amounts above the policy limit (1,000,000.00) and any blocked account are rejected. The gate fails closed: any outcome other than an explicit approval is a rejection. |
| BR-3 | The payer must have sufficient funds; otherwise the settlement is rejected and nothing is posted. |
| BR-4 | **Double entry:** every posting writes one debit and one credit of the same amount. For every settlement, total debits equal total credits. Ledger entries are never updated or deleted. |
| BR-5 | **Clearing:** after posting, the clearing step must confirm. The simulated clearing house declines amounts above 250,000.00. |
| BR-6 | **Compensation:** a declined or unavailable clearing reverses the posting with new reversal entries. Balances return to their previous values and the ledger stays balanced. |
| BR-7 | Every state change and its event are committed in the same transaction (transactional outbox). |
| BR-8 | Risk bands (inclusive upper limits): LOW ≤ 10,000; MEDIUM ≤ 100,000; HIGH ≤ 250,000; CRITICAL above. HIGH and CRITICAL hit rule *large-amount* (POL-AML-01). |
| BR-9 | More than five completed settlements from the same payer within one hour hit rule *velocity* (POL-AML-02). |
| BR-10 | A compensated settlement hits rule *clearing-decline* (POL-OPS-03). |
| BR-11 | A settlement is FLAGGED only if a rule hit **and** the settlement-service confirms the same status and amount. Otherwise it is UNCONFIRMED, which means not flagged and left for reconciliation. |
| BR-12 | The agent explains a flag, citing only retrieved policy clauses. If its answer is not grounded (score < 0.5) it falls back to a rule-only explanation, marked `degraded`. |

### Settlement state machine

```text
RECEIVED ──► LEDGER_POSTED ──► COMPLETED
   │               │
   │               └──► COMPENSATING ──► COMPENSATED
   └──► REJECTED
```

Any other transition is refused by the aggregate (`IllegalStateException`).

---

## 4. Interfaces

### 4.1 settlement-service HTTP API

| Method and path | Headers | Responses |
|---|---|---|
| `POST /api/v1/settlements` — body `{"payerAccount","payeeAccount","amount","currency"}` | `X-Tenant-Id`, `Idempotency-Key` (required), `X-Correlation-Id` (optional) | `201` COMPLETED or COMPENSATED · `422` REJECTED (policy or funds) · `400` invalid input or missing header · `409` same key with different content, still in progress, or its outcome not known yet · `Idempotent-Replayed: true` on a replay |
| `GET /api/v1/settlements/{id}` | `X-Tenant-Id` | `200` settlement view · `404` |
| `GET /api/v1/accounts/{id}/balance` | `X-Tenant-Id` | `200` `{accountId, balance, currency}` · `404` |
| `GET /api/v1/events?afterSequence=&limit=` | `X-Tenant-Id` | `200` `{events: [{sequence, event}], next_after_sequence}`, ascending, tenant-scoped |
| `GET /actuator/health` | — | `200` |

### 4.2 Event contract

`contracts/events/settlement-event.v1.schema.json` (JSON Schema 2020-12):
- **Envelope:** `event_id`, `event_type` (`ledger.posted`, `settlement.completed`, `settlement.compensated`, `settlement.rejected`), `schema_version` `"1"`, `occurred_at`, `tenant_id`, `correlation_id`.
- **`settlement` object:** id, accounts, amount (a **string** with two decimals, so no floating-point rounding), currency, status and reason.

Additive changes keep version 1; anything else is a new schema version. Consumers de-duplicate on `event_id`. CI validates the events the Java tests really produce against this schema.

### 4.3 audit-ai-service HTTP API

| Method and path | Purpose |
|---|---|
| `POST /audits/poll` | Read the feed after the current position and audit new events; returns `{processed, position}` |
| `GET /audits?anomaly=true\|false` | Findings, optionally only flagged (or only not flagged) |
| `GET /audits/{settlementId}` | Findings for one settlement (`404` if none) |
| `GET /health` | Liveness |

---

## 5. Data (settlement-service, Flyway V1)

| Table | Key columns | Notes |
|---|---|---|
| `account` | `id`, `tenant_id`, `currency`, `balance`, `version` | `version` = optimistic locking. Demo accounts for tenant `acme`: ACC-1000 (1,000,000), ACC-2000 (50,000), ACC-3000 (0), ACC-BLOCKED (10,000) |
| `settlement` | `id` (UUID), `status`, `failure_reason`, `version` | Aggregate root |
| `ledger_entry` | `settlement_id`, `account_id`, `direction`, `amount`, `posting_type` | Append-only; `posting_type` POSTING or REVERSAL |
| `outbox_event` | `id` (sequence), `event_id`, `event_type`, `payload`, `published_at` | Written in the business transaction |
| `idempotency_record` | (`tenant_id`, `idempotency_key`) primary key, `fingerprint`, `status`, stored response | The INSERT of this row is the atomic claim |

---

## 6. Non-functional requirements

| NFR | Requirement | Mechanism |
|---|---|---|
| Idempotency | A request is executed at most once per (tenant, key); a retry gets the stored response | Atomic INSERT claim, request fingerprint, stored response (E2A claim states) |
| Consistency | No partial money movement; the ledger is always balanced | Local transactions per saga step, compensation, `@Version` optimistic locking |
| Reliable events | No state change without its event, no event without its state change | Transactional outbox and relay; at-least-once with consumer de-duplication |
| Tenancy | Every read and write is scoped to `X-Tenant-Id` | Repository queries by tenant; feed filtered by tenant |
| Resilience | A failing clearing call is retried with backoff, then compensated | A2C-generated `NfrSupport` (circuit breaker, retry with jittered backoff) |
| Observability | Health endpoint; structured logs; errors counted per action | Actuator; A2C-generated `Observability` |
| Latency | p95 of a submission < 2.5 s | `BaseCommandService` logs SLO breaches |
| AI quality | An explanation cites only retrieved policies; groundedness is measured | `PolicyRAGPipeline._evaluate_answer`; fallback below 0.5 |
| Cost | Every model call's tokens and cost are recorded | E2A `SimulatedLLMService` usage accounting |
| Security | No secrets in code; database password supplied at deploy time | Terraform variable without default; Key Vault; secret scan in AI-DLC Phase C |

---

## 7. How the framework family is consumed

| Framework | Used for | Where |
|---|---|---|
| **AI-DLC** (`ai_dlc_pipeline.py`) | Builds both services: one request file, one governed pipeline run each | `aidlc/requests/*.json` → `aidlc-scaffold` workflow |
| **P0** | Maven and Poetry projects, Dockerfiles, Makefiles, first tests, dev containers | Phase A of each build |
| **G2C** | `E2ABase.java` placed in the Maven tree and the `SettlementPolicyAgent` skeleton (Java); `SettlementAuditAgent` skeleton on the **installed** E2A (Python) | Phase A; hooks then implemented by hand |
| **A2C** | Spec, Azure Terraform + tests, delivery workflow, NFR modules (`NfrSupport`, `Observability`) | Phase B; `NfrSupport` is used by the saga |
| **E2A runtime** | `BaseAgent`, `BaseRAGPipeline`, `SimulatedLLMService`, `InMemoryIdempotencyStore` (Python) | audit-ai-service |
| **E2A CQRS profile** | `BaseOrchestrator.execute`, `BaseCommandService.mutate`, `BaseQueryService.fetch`, claim states. Ported to Java under the same names | `settlement-service/.../cqrs` |
| **DSA** | Governed `LOWER_BOUND` for risk bands; it refuses unsorted input instead of answering wrongly | `risk_rules.py` |

---

## 8. Acceptance criteria

Every criterion is an automated test that CI runs.

| ID | Criterion | Test |
|---|---|---|
| AC-1 | A valid settlement completes; payer and payee balances change by exactly the amount; 2 entries, balanced; events `ledger.posted`, `settlement.completed` | `SettlementFlowTests.ac1_…` |
| AC-2 | A retry with the same key returns the same settlement with `Idempotent-Replayed: true` and does not post again | `ac2_…` |
| AC-3 | The same key with different content returns `409` | `ac3_…` |
| AC-4 | Over-limit or blocked-account requests are `422` REJECTED before any posting; event `settlement.rejected` | `ac4_…` |
| AC-5 | Insufficient funds are `422` REJECTED with no postings | `ac5_…` |
| AC-6 | A clearing decline is COMPENSATED: balances unchanged, 4 entries (2 reversals), balanced; events `ledger.posted`, `settlement.compensated` | `ac6_…` |
| AC-7 | The feed returns contract envelopes in ascending sequence, scoped to the tenant | `ac7_…`, plus the CI `contracts` job validating the real events |
| AC-8 | Missing headers or invalid input are `400`; unknown settlements are `404` | `ac8_…` |
| AC-9 | Small settlements are CLEARED | `test_small_settlement_is_cleared` |
| AC-10 | A HIGH-band settlement is FLAGGED, explained citing POL-AML-01, groundedness 1.0 | `test_large_settlement_is_flagged_…` |
| AC-11 | Without confirmation from the system of record the verdict is UNCONFIRMED, never FLAGGED | `test_flag_requires_confirmation_…` |
| AC-12 | A redelivered event is not audited twice | `test_each_event_is_processed_once_…` |
| AC-13 | Only `settlement.completed` and `settlement.compensated` are audited; the feed position advances | `test_only_settlement_outcomes_…` |
| AC-14 | With an unusable model answer, the explanation falls back to the rules and is marked degraded | `test_without_a_usable_answer_…` |
| AC-15 | Risk bands, velocity window and clearing rule behave as BR-8 to BR-10; DSA refuses unsorted bands | `test_risk_rules.py` |
| AC-16 | Audit API endpoints and the events used by the tests satisfy the contract | `test_api_and_contract.py` |
| AC-17 | Azure Terraform for both services passes `fmt`, `validate` and `terraform test` with mock providers (PostgreSQL 16, 7-day backups, dead-lettering) | CI `terraform` job |

---

### 8.1 Added after v1 (write-offs, refunds, failures after the posting)

| ID | Criterion | Test |
|---|---|---|
| AC-18 | A write-off moves the difference to the write-off account and the ledger stays balanced | `ac18_aWriteOffMovesTheDifferenceToTheWriteOffAccount` |
| AC-19 | The same key replays an adjustment and does not post twice | `ac19_theSameKeyReplaysAndDoesNotPostTwice` |
| AC-20 | Write-offs of one settlement stay within the limit | `ac20_writeOffsOfOneSettlementStayWithinTheLimit` |
| AC-21 | A refund returns money to the payer, up to the settled amount | `ac21_aRefundReturnsMoneyToThePayerUpToTheSettledAmount` |
| AC-22 | Only completed settlements of the tenant can be adjusted | `ac22_onlyCompletedSettlementsOfTheTenantCanBeAdjusted` |
| AC-23 | When a step fails after the posting, a retry with the same key gets `409` and moves no money; after recovery it replays the outcome | `ac23_aFailureAfterThePostingNeverMovesTheMoneyTwice` |

---

## 9. Out of scope for v1 (backlog)

| Item | Why later |
|---|---|
| Azure Service Bus `EventPublisher` adapter | Needs a live namespace to be meaningful; the port and the Terraform exist |
| Wiring `DB_URL` and the password secret into the Container App | Part of a real deployment; no deployment in this programme |
| Cross-service saga (separate ledger service) | v1 keeps the saga in one service with compensation; cross-service consistency is the reconciliation engine's job |
| G2C Java CQRS templates and a G2C contract generator (JSON Schema → classes) | v1 ports the CQRS base by hand and validates the contract in tests; promote both into G2C once Reconciliation and O2C confirm the shape |
| Durable audit findings (database) | In-memory per process in v1 |
| A real LLM provider | Binding change in `audit-ai-service/main.py` once access exists |
