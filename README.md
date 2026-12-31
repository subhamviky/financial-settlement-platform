# Cloud-Native Financial Settlement Platform

**Related concrete-agent implementation reference:** [Business case, use cases, HLD/LLD, security, tests and evidence limits](https://github.com/subhamviky/e2a-managed-providers/blob/main/docs/design/CONCRETE_AGENTS_DESIGN.md). The settlement platform remains authoritative for finance state, idempotency and ledger posting; the concrete-agent reference illustrates read-only investigation and proposals, not autonomous settlement execution.

**Reading paths by role:** [applied AI architect or specialist solutions architect, forward deployed or applied AI engineer, or agentic AI platform architect, including charges, settlement and payment platforms](https://github.com/subhamviky/enterprise-agentic-showcase/blob/main/docs/PORTFOLIO_ARCHITECTURE_AND_NAVIGATION.md#start-here-choose-a-reading-path) — one shared professional foundation, three routes through the repositories.

**See it in action:** [follow one order from payment to a closed reconciliation exception](https://subhamviky.github.io/enterprise-agentic-showcase/payments-reconciliation/) (a recorded run on Google Cloud, synthetic data).

> The system of record of the Order-to-Cash landscape: money moves between ledger accounts
> exactly once, the ledger is always balanced, and every outcome is announced as an event.
> An AI audit service explains risky settlements, but never decides or moves money.

<!-- e2a-docs-link -->

**Framework documentation:** this project is built on E2A. [Enterprise-to-Agentic (E2A) Framework](https://subhamviky.github.io/e2a-docs/) · [E2A CQRS](https://subhamviky.github.io/e2a-docs/cqrs/) · [E2A Core](https://subhamviky.github.io/e2a-docs/core/)

<!-- /e2a-docs-link -->

<!-- design-docs-link -->

**Design documents:** [this repository's design documents, Markdown and PDF](#design-documents) · [every design document across the portfolio](https://github.com/subhamviky/subhamviky/blob/main/DESIGN_DOCUMENTS.md)

<!-- /design-docs-link -->

## From spike to frameworks to project

This repository went through three stages. Each one is kept, so the path can be followed.

| Stage | Where | What happened |
|---|---|---|
| **1. Architectural spike** | branch [`spike/v1-original`](https://github.com/subhamviky/financial-settlement-platform/tree/spike/v1-original) (tag `spike-v1`), earlier [`pre-g2c-baseline`](https://github.com/subhamviky/financial-settlement-platform/tree/pre-g2c-baseline) | Hands-on test of whether ledger-grade patterns (saga, idempotency, double entry, events) carry over to cloud-native Java services. They did, but every service re-implemented the same controls by hand. |
| **2. Frameworks** | [E2A](https://github.com/subhamviky/e2a-framework) ([challenges handled](https://github.com/subhamviky/e2a-framework#challenges-handled-at-a-glance)) · [A2C · G2C · P0](https://github.com/subhamviky/a2c-framework) ([challenges handled](https://github.com/subhamviky/a2c-framework#challenges-handled-at-a-glance)) · [Capability-Oriented DSA](https://github.com/subhamviky/capability-oriented-dsa) | The recurring controls became framework contracts: E2A's Deterministic CQRS profile and agent lifecycle, generation and scaffolding (G2C, P0, A2C), and the governed build pipeline (AI-DLC). |
| **3. Completed project** | **`main`** (this branch) | The spike rebuilt by **consuming** those frameworks: both services scaffolded by the AI-DLC pipeline from one request file each, domain code written on the framework contracts. |

### What changed between the spike and `main`

| In the spike | In `main` | Framework that made the difference |
|---|---|---|
| Three Java services (orchestrator, ledger, audit) | One Java service with explicit command, query and saga paths, plus a Python audit service | E2A Deterministic CQRS profile (`BaseOrchestrator`, `BaseCommandService`, `BaseQueryService`), from e2a-java |
| Kafka for events | Transactional outbox and a pull feed with a versioned JSON-Schema contract, checked in CI against the events the tests really produce | E2A event path; contract-first |
| Idempotency built per service | Atomic claim per (tenant, key); a replay returns the stored result, a reused key with other content is `409` | E2A claim states |
| AI audit with Spring AI inside the Java code | Python E2A agent with policy retrieval; the rules decide, the agent explains, the system of record confirms | E2A `BaseAgent`, `BaseRAGPipeline`; DSA `LOWER_BOUND` for risk bands |
| Services and infrastructure written by hand | Generated from request files: Maven/Poetry projects, base classes, agent skeletons, Azure Terraform, NFR modules | AI-DLC pipeline (P0 + G2C + A2C) |

## Google Cloud — hub design note GCP-01

The platform runs on Google Cloud next to Azure. Configuration picks the cloud; the code is the same:

| | Azure (`*/infra`) | Google Cloud (`*/infra/gcp`) |
|---|---|---|
| Ledger (PostgreSQL) | Azure Database for PostgreSQL | PostgreSQL in a container on an e2-micro VM: no external IP, password from Secret Manager at boot, daily `pg_dump` to Cloud Storage |
| settlement-service | Container Apps | Cloud Run (scale to zero), Direct VPC egress to the ledger VM |
| Outbox relay | background timer | after each mutating request (`RelayAfterRequestFilter`), plus Cloud Scheduler every 10 minutes → `POST /internal/jobs/maintenance` (relay and stale-claim recovery) |
| Settlement events | Service Bus queue | Pub/Sub topic `settlement-events` (`PubSubEventPublisher`) |
| audit-ai-service state | Cosmos DB | Firestore (`AUDIT_STATE_BACKEND=firestore`, collection `audit`) |
| audit-ai-service events | Service Bus consumer | Pub/Sub push → `POST /pubsub/settlement-events` (`PubSubPushDelivery`, E2A v1.10.0), dead letters to `audit-settlement-events-dlq` |
| Who may call | Container Apps authentication (Entra ID) | Cloud Run IAM (`roles/run.invoker`; neither service is public) verifies the caller's Google ID token, and the services read it (`E2A_IDENTITY_SOURCE=gcp_cloud_run`, E2A v1.11.0): the deployment grants each caller its tenants and roles (`identity_subject_roles`); audit-ai reads the event feed with its own ID token |
| audit-ai model | E2A's simulated model | simulated, or Gemini through the Gemini Developer API (`E2A_PROVIDER_PROFILE=gemini_api`; the image built with `--build-arg POETRY_EXTRAS=gemini`) |

Cloud Run gives a service CPU only while it handles a request, so nothing in it runs on a timer. That is why the relay runs after each request and on the scheduled call. settlement-service runs with `SPRING_PROFILES_ACTIVE=prod,gcp`. The values in [`deploy/gcp/binding.vars`](deploy/gcp/binding.vars) are placeholders (a deployment's real values are kept outside the repository). **Verified in the cloud on 25 November 2026:** both services ran in a real Google Cloud project (the ledger on the VM, events through Pub/Sub); an order was paid through the ledger, its event reached audit-ai and a large settlement was flagged, and a write-off posted once to a balanced ledger. The first deployment found and fixed a password-newline mismatch and a ledger-VM start-up parse (see the design document, Section 5.8). CI tests the Pub/Sub publisher on the Pub/Sub emulator, runs audit-ai-service's tests again on the Firestore emulator, and plans both `infra/gcp` stacks against a mock provider.

## The project

| Service | Stack | Role |
|---|---|---|
| `settlement-service` | Java 21, Spring Boot 3.5, PostgreSQL (H2 locally) | CQRS command and query paths, double-entry ledger, saga with compensation, transactional outbox, event feed, ledger adjustments (write-offs and refunds) |
| `audit-ai-service` | Python 3.12, FastAPI, E2A, DSA | Audits settlement outcomes: deterministic risk rules, confirmation against the system of record, policy-grounded explanations |

Infrastructure: Azure, as Terraform only (Container Apps, Service Bus, Key Vault, PostgreSQL Flexible Server), tested against mock providers.

**Its place in the landscape:** [order-to-cash-agentic-ai](https://github.com/subhamviky/order-to-cash-agentic-ai) submits settlements here; [payment-reconciliation-engine](https://github.com/subhamviky/payment-reconciliation-engine) reads the event feed, matches the bank statement against it, and posts accepted write-offs and refunds back to the ledger.

## Shared framework capabilities

The Python audit assistant pins [E2A v1.28.0](https://github.com/subhamviky/e2a-framework/tree/v1.28.0) and optional managed providers v0.7.0. Its [`services/paged_index.py`](audit-ai-service/src/audit_ai_service/services/paged_index.py) is a compatibility re-export of `e2a.PagedIndex`; existing finding keys, page documents and CAS behavior are preserved. [`build_audit_llm`](audit-ai-service/src/audit_ai_service/services/llm.py) delegates profile selection to `e2a.build_profile_llm`, retaining audit-specific simulation rules and lazy provider binding. The Java ledger uses E2A Java 1.28.0; its authoritative financial and transactional contracts do not change.

[Current framework compatibility guide](https://github.com/subhamviky/e2a-framework/blob/main/docs/adaptive-compatibility.md).

## Design

The full HLD and LLD of both services, with diagrams and a PDF copy, is in [`docs/design/`](docs/design/SETTLEMENT_PLATFORM_DESIGN.md).

## Evidence

Verified in CI (`settlement-ci`) on every push: the Java and Python test suites, the event contract against real events, and Terraform `fmt`/`validate`/`test`. The three projects also run together in the `landscape-demo` workflow of order-to-cash-agentic-ai. This is an architecture reference implementation: it has not been deployed or load-tested, and it makes no production claims.

## Specifications and agent guide

[`AGENTS.md`](AGENTS.md) tells a coding agent or a new contributor which documents are authoritative, the rules for changes and the checks to run. The requirements are in [`docs/requirements/`](docs/requirements/REQUIREMENTS.md), the invariants in the [design document](docs/design/SETTLEMENT_PLATFORM_DESIGN.md#42-invariants), and [`specs/`](specs/README.md) links each of them to the code and tests. `tools/validate_specs.py` runs in CI (`specs-ci`) and fails when a link breaks; it lists the invariants that have no test yet.

## How code is written here

Work is spec first: a change of behaviour starts with its requirement or invariant and its test. Methods take request data as parameters (`ctx` and typed state), never from the object's fields, and names follow one convention, set per service in `coding_convention.toml` ([settlement-service](settlement-service/coding_convention.toml), [audit-ai-service](audit-ai-service/coding_convention.toml); `e2a-default`, `block` from 14 January 2027). The [coding standard](https://github.com/subhamviky/e2a-framework/blob/main/docs/coding-standard.md) applies to new and changed code; existing code is not renamed on the way. The pull request gate checks changed Python functions against it: until 14 January 2027 it warns, and from then it fails the pull request. Java is checked in review.

## Skills

Three advisory, read-only [skills](skills/README.md) turn the financial controls this project implements into reusable procedures: [`check-ledger-integrity`](skills/check-ledger-integrity/SKILL.md), [`review-adjustment-request`](skills/review-adjustment-request/SKILL.md) and [`distinguish-duplicate-from-revision`](skills/distinguish-duplicate-from-revision/SKILL.md). They are proposed: an initial activation check has been run, but the quality of their advice is not validated; the controls themselves stay in the service and its tests.

## Branches and tags

| Branch / tag | Purpose |
|---|---|
| `main` | The completed project, built on the framework family. |
| `spike/v1-original` · tag `spike-v1` | The architectural spike, frozen. `spike-v1` is the untouched snapshot. |
| `pre-g2c-baseline` | An earlier step of the spike (Spring Boot skeletons). Frozen. |
| `aidlc/settlement-service`, `aidlc/audit-ai-service` | The scaffolds exactly as the AI-DLC pipeline generated them. |

**Changes after the build:** `settlement-service` and `audit-ai-service` carry standing context for coding agents (`AGENTS.md`, `CLAUDE.md` and Copilot instructions, generated by A2C), and every pull request runs the A2C [`aidlc-verify`](.github/workflows/aidlc-verify.yml) gate, whoever wrote the change: a person, `aidlc-change` or a managed coding agent ([design, Section 13.1](docs/design/SETTLEMENT_PLATFORM_DESIGN.md#131-changes-after-the-build-the-aidlc-verify-gate)). The `aidlc-verify` workflow is pinned to A2C v1.24.0.

**What building it fed back:** A2C v1.2.0 proved `aidlc-build --upgrade` on the settlement service; A2C v1.7.0 made retries safe by default, so the settlement client declares its call idempotent. See [the services the AI-DLC pipeline scaffolded and what each changed](https://github.com/subhamviky/a2c-framework#used-to-build-the-finance-portfolio-and-what-each-build-changed).

<!-- design-docs:begin -->
## Design documents

Each design document is Markdown here, with a PDF copy to view or download where one exists.

| Document | Read | PDF |
|---|---|---|
| Settlement platform design (HLD and LLD) | [Markdown](docs/design/SETTLEMENT_PLATFORM_DESIGN.md) | [View](docs/design/Settlement_Platform_Design_Document.pdf) · [Download](https://github.com/subhamviky/financial-settlement-platform/raw/main/docs/design/Settlement_Platform_Design_Document.pdf) |
| **Records:** Engineering records (ADRs, security, operations) | [Folder](docs/engineering/) | [View](docs/engineering/Settlement_Platform_Engineering_Records.pdf) · [Download](https://github.com/subhamviky/financial-settlement-platform/raw/main/docs/engineering/Settlement_Platform_Engineering_Records.pdf) |

Every design document across the portfolio, in one table: [design document index](https://github.com/subhamviky/subhamviky/blob/main/DESIGN_DOCUMENTS.md).
<!-- design-docs:end -->
