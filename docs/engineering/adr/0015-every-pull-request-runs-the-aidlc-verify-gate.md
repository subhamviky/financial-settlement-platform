# ADR 0015: Every pull request runs the `aidlc-verify` gate; coding agents get standing context

- **Status:** Proposed (in review; the A2C version it needs is merged but not yet released)
- **Date:** 2026-12-22
- **Deciders:** repository owner

## Context

AI-DLC generated the scaffold of `settlement-service` and `audit-ai-service`, and the domain logic was completed afterwards. Later changes can come from a person, from `aidlc-change`, or from a managed coding agent (Claude Code, OpenAI Codex, the GitHub Copilot coding agent, Gemini CLI). Only `aidlc-change` ran A2C's checks; a change made any other way was checked by the test suite alone, which does not notice a regenerated record, a new dependency or a conformance regression the tests do not cover.

## Options considered

A) Rely on the test suite and review. B) Require every change to go through `aidlc-change`. C) Run the same checks on every pull request in CI, whoever wrote it, and give coding agents generated standing context (`AGENTS.md`, `CLAUDE.md`, Copilot instructions) so they know the rules before they start.

## Decision

C, as in the payment reconciliation engine. `.github/workflows/aidlc-verify.yml` runs `aidlc-verify` on every pull request. A change to `.a2c/` records or dependency declarations needs the `aidlc:regeneration` label; a change to infrastructure needs `aidlc:allow-infra`. Only maintainers apply them. The standing context comes from `aidlc-build --upgrade` and is recorded in the A2C manifest.

## Consequences

- The gate and `settlement-ci` are both required; neither replaces the other.
- Standing context is guidance; the gate is what enforces.
- Generated files that duplicate or test what the project already covers or deleted were left out at upgrade time; the manifest still lists them, so a later upgrade treats them as deleted by the project.
- The workflow is pinned to an A2C commit until A2C releases the gate; then re-pin to the tag.
