"""The state of one SettlementAuditAgent run: what goes in, and what its hooks fill in."""
from typing import Any, Dict, List, TypedDict


class AuditState(TypedDict, total=False):
    tenant_id: str
    settlement: Dict[str, Any]           # the settlement of the event, as JSON
    rule_hits: List[Dict[str, Any]]      # the rules that flagged it, as JSON
    policies: List[Dict[str, Any]]       # the retrieved policy clauses
    groundedness: float                  # filled by the hooks
    response: Any
    errors: List[str]
