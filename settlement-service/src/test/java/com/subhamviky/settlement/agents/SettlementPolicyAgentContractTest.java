package com.subhamviky.settlement.agents;

import com.subhamviky.e2a.E2AConfig;
import com.subhamviky.e2a.agent.BaseAgent;
import com.subhamviky.e2a.core.RequestContext;
import com.subhamviky.e2a.llm.SimulatedLlmService;
import com.subhamviky.e2a.test.AgentContract;
import com.subhamviky.e2a.tool.ToolService;

import java.util.Map;

/** The E2A agent guarantees for SettlementPolicyAgent (e2a-test AgentContract), with fake tools. */
class SettlementPolicyAgentContractTest extends AgentContract {

    @Override
    protected BaseAgent agent() {
        return new SettlementPolicyAgent();
    }

    @Override
    protected Map<String, Object> validState() {
        return Map.of("text", "a request SettlementPolicyAgent handles");      // TODO: a realistic request
    }

    @Override
    protected E2AConfig config() {
        return E2AConfig.empty().withLlm(new SimulatedLlmService("{}"));
    }
}
