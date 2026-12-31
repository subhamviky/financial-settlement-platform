"""Lock on what stored state depends on: row keys, record field names, the claim on an event and its
fingerprint, and the agent's state fields. State written before a change must still be read after it, so
these values are written out here. A test that needs a new value here means behaviour changed."""
import pytest
from e2a import ClaimStatus
from e2a.messaging import body_fingerprint

EVENT = {
    "event_id": "6f1c2a9e-0d1b-4a57-9f5e-1b2c3d4e5f60", "event_type": "settlement.completed", "schema_version": "1",
    "occurred_at": "2026-11-10T09:00:00+00:00", "tenant_id": "acme",
    "correlation_id": "7a2d3b0f-1e2c-4b68-8a6f-2c3d4e5f6071",
    "settlement": {"settlement_id": "3933386b-5140-5cc4-99fa-bbca411d4067", "payer_account": "ACC-1000",
                   "payee_account": "ACC-2000", "amount": "250000.00", "currency": "EUR", "status": "COMPLETED",
                   "reason": None},
}
FINGERPRINT = "3972e1c4d88d97e1d0bee2cb6c4e12a46e9d1cba585263db11f6c6423b9c0a14"
FINDING_FIELDS = {"event_id", "settlement_id", "event_type", "verdict", "risk_band", "rule_hits", "explanation",
                  "cited_policies", "groundedness", "degraded"}


def _claim(service, fingerprint):
    return service.store.claim(EVENT["event_id"], None, tenant_id="acme", owner="test", fingerprint=fingerprint,
                               lease_seconds=60)


def test_row_keys_record_fields_and_the_claim(service, source, monkeypatch):
    written, states = {}, []
    put, run = service.rows.put_if_version, service.agent.run

    def put_if_version(key, value, version, *args, **kwargs):
        written[key] = value
        return put(key, value, version, *args, **kwargs)

    def agent_run(state, *args, **kwargs):
        states.append((set(state), kwargs))
        return run(state, *args, **kwargs)

    monkeypatch.setattr(service.rows, "put_if_version", put_if_version)
    monkeypatch.setattr(service.agent, "run", agent_run)
    source.publish(EVENT)
    assert service.poll_once() == 1

    finding_key, cursor_key = f"finding:{EVENT['event_id']}", "cursor:acme"
    assert set(written) == {finding_key, cursor_key, "findings:acme:page:0"}
    assert set(written[finding_key]) == FINDING_FIELDS
    assert written[finding_key]["verdict"] == "FLAGGED"
    assert written[cursor_key] == {"position": 1}
    assert states == [({"tenant_id", "settlement", "rule_hits", "policies"},
                       {"tenant_id": "acme", "idempotency_key": EVENT["event_id"]})]
    assert body_fingerprint(EVENT) == FINGERPRINT
    claim = _claim(service, FINGERPRINT)
    assert claim.status == ClaimStatus.REPLAY
    assert set(claim.result) == {"physical_success", "finding"} and set(claim.result["finding"]) == FINDING_FIELDS


def test_state_stored_by_an_earlier_version_is_read_and_not_audited_again(service, source, monkeypatch):
    """A finding and a finished claim written out as an earlier version stored them: the event delivered
    again is a duplicate, and the finding is listed unchanged."""
    finding = {"event_id": EVENT["event_id"], "settlement_id": EVENT["settlement"]["settlement_id"],
               "event_type": "settlement.completed", "verdict": "CLEARED", "risk_band": "LOW", "rule_hits": [],
               "explanation": None, "cited_policies": [], "groundedness": None, "degraded": False}
    service.rows.put_if_version(f"finding:{EVENT['event_id']}", finding, None)
    service._record(service.finding(EVENT["event_id"]), "acme")
    _claim(service, FINGERPRINT)
    service.store.complete(EVENT["event_id"], {"physical_success": True, "finding": finding}, None,
                           tenant_id="acme", owner="test")
    monkeypatch.setattr(service.agent, "run", lambda *args, **kwargs: pytest.fail("audited again"))

    assert service.process_raw(EVENT) is None
    assert [f.model_dump(mode="json") for f in service.list_findings()] == [finding]
