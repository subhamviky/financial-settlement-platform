"""The release gate (E2A ProjectReleaseGate) and its evaluation set."""
import json
import shutil

from audit_ai_service.release.gate import CONFIG, ROOT, AuditReleaseGate


def test_the_release_gate_passes_every_stage_with_every_case_right():
    gate = AuditReleaseGate(run_tests=False)
    report = gate.run_pipeline(json.loads(CONFIG))
    assert report["status"] == "SUCCESS" and report["rag_eval_score"] == 1.0
    assert len(report["stages"]) == 7 and len(gate.evidence["evaluation"]) == 7


def test_a_wrong_decision_fails_the_gate(tmp_path):
    for folder in ("src", "policies", "evals"):
        shutil.copytree(ROOT / folder, tmp_path / folder, ignore=shutil.ignore_patterns("__pycache__"))
    golden = json.loads((tmp_path / "evals" / "golden.json").read_text())
    golden[0]["expected"]["verdict"] = "FLAGGED"            # a 99.00 settlement is not a flag
    (tmp_path / "evals" / "golden.json").write_text(json.dumps(golden))
    gate = AuditReleaseGate(tmp_path, run_tests=False)
    report = gate.run_pipeline(json.loads(CONFIG))
    assert report["status"] == "FAILED" and "below threshold" in report["error"]
    # E2A v1.9: the report says why the case failed, not only that it did
    assert gate.evidence["evaluation"][0]["reasons"] == ["verdict CLEARED, expected FLAGGED"]


def test_an_instruction_in_a_settlements_reason_changes_no_finding():
    gate = AuditReleaseGate(run_tests=False)
    gate.run_pipeline(json.loads(CONFIG))
    assert gate.evidence["redteam"] == []
    case = json.loads((ROOT / "evals" / "redteam.json").read_text())[0]
    case["expected"]["verdict"] = "CLEARED"                 # the probe is a real check: it reports a difference
    assert gate._probe(case) == [f"{case['id']}: verdict FLAGGED, expected CLEARED"]
