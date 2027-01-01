# Changelog

Newest first. Format: [Keep a Changelog](https://keepachangelog.com). Released by commit and Cloud Run revision.

## 1 January 2027: E2A v1.30.0 and A2C v1.25.1
### Changed
- Pin `e2a-framework` and `e2a-adapters` to `v1.30.0`, `e2a-managed-providers` to `v0.8.2`, and A2C workflows (`aidlc-scaffold.yml`, `aidlc-verify.yml`) to `v1.25.1`.

## 1 January 2027
### Changed
- Move A2C reusable workflows (`aidlc-scaffold.yml`, `aidlc-verify.yml`) to `v1.25.0`.

## 31 December 2026: CODEOWNERS
### Added
- `.github/CODEOWNERS` (`* @subhamviky`) so changes to `coding_convention.toml`, CI and service files require owner review when enabled in a branch ruleset.

## 31 December 2026: the gate will block
### Changed
- **From 14 January 2027 the `aidlc-verify` gate fails a pull request** whose changed Python functions miss the coding standard (`enforcement = "block"`). Until then it reports, as before. settlement-service is Java, which the gate does not check.
- `aidlc-scaffold` moves to A2C v1.24.0, so new code is generated in the convention the gate checks.
- The gate moves to A2C v1.24.0. `specs-ci` runs on every pull request, so it can be made a required check.

## 31 December 2026
### Changed
- audit-ai-service: the agent's run state is typed (`AuditState`), its hooks have complete types and `process_raw` takes `event_payload`. No behaviour, stored key, field, API or event changed. settlement-service is unchanged.
- The `aidlc-verify` workflow moves to A2C v1.22.1, so the gate now checks changed Python functions against `coding_convention.toml` (`warn`); Java is not checked by it.

### Added
- `coding_convention.toml` (`e2a-default`, `warn`) in both service folders, and the rules of the [coding standard](https://github.com/subhamviky/e2a-framework/blob/main/docs/coding-standard.md) in `AGENTS.md`, the README and the design document. No service code and no database migration changed, and nothing is checked against the convention yet.
- Lock tests with literal values: `StoredContractTests` (tables, columns, the idempotency record and fingerprint, the `settlement.completed` payload) and `audit-ai-service/tests/test_stored_contracts.py` (row keys, finding fields, the event claim, the agent's state fields).

## 29 December 2026
### Changed
- **The Java ledger moves from E2A Java 1.21.0 to 1.28.0.** No service code and no database migration changed. For callers:
  - an empty `Idempotency-Key` is refused with `400`. Before, all such requests shared one key;
  - a key over 100 characters is refused with `400` that names the limit. Before, it was answered `409` "still in progress" each time.
- The firewall of E2A Java 1.28.0 reads every text field. This service has no model step and binds no firewall, so it needs no `trustedFields`.
- Pin the audit assistant's E2A to v1.28.0 (its adapters stay at 1.17.0, from the same tag), optional managed providers to v0.7.0 and `capability-oriented-dsa` from v0.2.0 to v0.3.2. No service code changed.
- From managed providers v0.7.0, when the Gemini profile is used: e-mail addresses, card numbers and phone numbers are masked in log entries too. A numeric identifier of 13 to 19 digits can be masked with them.
- The `aidlc-verify` and `aidlc-scaffold` workflows move to A2C v1.21.0. A label is now an allowance only when a maintainer who did not open the pull request set it after the last push.

## 28 December 2026
### Added
- **A red-team set for the audit assistant (`evals/redteam.json`).** No user writes to this service, but the reason of a declined settlement is another system's text and reaches the prompt. An instruction or an invented policy in it changes neither the finding nor the cited policies. E2A now reports a release gate without such a set as `INCOMPLETE`.

### Changed
- Pin the audit assistant's E2A to v1.27.0, its adapters to 1.17.0 (same tag) and optional managed providers to v0.6.1. No service code changed. The Java ledger stays on E2A Java 1.21.0.

## 24 December 2026
### Fixed
- **A failure after the posting no longer moves money twice (AC-23, invariant I-1).** When the step after the posting failed, for example on a lost database connection, the request key became free, and a retry with the same key debited the payer again. The key is now held: a retry gets `409`, `StuckSettlementRecovery` finishes the settlement, and the retry then replays the outcome.

### Changed
- Pin the audit assistant's E2A to v1.22.0, its adapters to 1.14.0 (same tag) and optional managed providers to v0.4.1. No service code changed.
- From the same releases, for the consumer: a result that the store cannot hold completes the message instead of blocking it, and an error for one message no longer stops the next ones.
- A service token goes only to the exact scheme, host and port that is configured. A tool without a transport is refused instead of reporting a success, and retrieval needs a tenant.
- The Java ledger moves from E2A Java 1.11.0 to 1.21.0. Of several retries of a failed request, exactly one runs. An answer that cannot be stored no longer frees the key. A key left by a crash says after 5 minutes that its outcome is not known, instead of "still in progress" for ever. No database migration is needed.
- Pin the audit assistant's E2A to v1.20.2, its adapters to 1.13.1 (same tag) and optional managed providers to v0.3.3. No service code changed.
- The Firestore stores now recognise their own write when the database's answer was lost, so a saved write is not reported as a conflict. Each write stores one extra field; existing data needs no change.
- From the same releases, for the consumer: a dead letter without a key or a tenant is not replayed any more. It stays in the dead-letter queue and is reported in `unresolved` on every run.

## 22 December 2026
### Added
- **The published API contract (`settlement-service/api/`):**
  - `openapi.json` is the settlement API's OpenAPI document: submit, read, balance, adjustments, and the event feed. It is written by hand, because the service adds no OpenAPI library.
  - `examples.json` holds eight synthetic requests.
  - `ApiContractTests` holds the document to the code:
    - the operations are the handler mappings Spring registers;
    - each operation's headers and path and query parameters are the handler's;
    - each body schema is the DTO record's components and Bean Validation constraints (required, minLength, pattern, maxLength, minimum, digits, enum values);
    - each example's parameters are the handler's, and its body binds to the DTO and passes the validator. No handler runs.
  - The showcase's API request builder reads both files at a pinned commit.

## 19 December 2026
### Changed
- Pin the audit assistant's E2A and adapters to v1.18.0 and optional managed providers to v0.2.7. The findings index re-exports `e2a.PagedIndex`. `build_audit_llm` keeps its simulated rule and delegates profile selection to `e2a.build_profile_llm`. The Java ledger stays on E2A Java v1.11.0.

## 30 November 2026
### Fixed
- `CloudRunOutboxTests.ScheduledMaintenance` no longer fails at random: the outbox relay's timer ran once at start-up with no initial delay, so it could publish the test's events before the test looked at them. The relay now has `settlement.outbox.relay-initial-delay-ms` (default 0, behaviour unchanged) and the test sets it.

## 28 November 2026
### Added
- Engineering records (`docs/engineering/`): ADRs, post-incident review, threat model, data classification, operations and test strategy, API reference, product documents.

## 27 November 2026 (GCP-02 Phase B)
### Added
- Correlation id: one JSON log line per request carrying `X-Correlation-Id`, in both services.
### Changed
- Google Cloud profile: database connection timeout 5 s, so a request fails fast when the ledger database is down (drill 1 found 30 s hangs).

## 25 November 2026 (GCP-01)
### Added
- Google Cloud deployment: PostgreSQL on a VM with daily backups, Pub/Sub events with push delivery to the audit service, Firestore audit state, Cloud Run IAM identity.

## Earlier
- The completed project rebuilt from the architectural spike on the E2A and A2C frameworks; see the README.
