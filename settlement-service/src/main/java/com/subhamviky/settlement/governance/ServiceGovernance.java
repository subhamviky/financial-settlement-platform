package com.subhamviky.settlement.governance;

import com.subhamviky.e2a.governance.Governance;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The service's governance: ordered stages and each agent's tools (e2a-java). */
public final class ServiceGovernance {

    private ServiceGovernance() {
    }

    public static Governance build() {
        return new Governance(List.of(
),
            Map.of(
                "SettlementPolicyAgent", Set.of()));
    }
}
