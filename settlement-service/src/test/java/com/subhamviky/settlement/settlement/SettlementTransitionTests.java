package com.subhamviky.settlement.settlement;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Invariant I-6: only legal state transitions. Every pair of states is checked against the state machine in the requirements. */
class SettlementTransitionTests {

    private static final Map<SettlementStatus, Set<SettlementStatus>> LEGAL = Map.of(
            SettlementStatus.RECEIVED, Set.of(SettlementStatus.LEDGER_POSTED, SettlementStatus.REJECTED),
            SettlementStatus.LEDGER_POSTED, Set.of(SettlementStatus.COMPLETED, SettlementStatus.COMPENSATING),
            SettlementStatus.COMPENSATING, Set.of(SettlementStatus.COMPENSATED));

    @Test
    void everyPairOfStatesIsLegalOnlyIfTheStateMachineListsIt() {
        for (SettlementStatus from : SettlementStatus.values()) {
            for (SettlementStatus to : SettlementStatus.values()) {
                boolean expected = LEGAL.getOrDefault(from, Set.of()).contains(to);
                assertThat(from.canMoveTo(to)).as("%s -> %s", from, to).isEqualTo(expected);
            }
        }
    }

    @Test
    void anIllegalTransitionIsRefusedAndLeavesTheStatusUnchanged() {
        Settlement s = new Settlement();               // a new aggregate has no status; give it the start state through a legal path
        setStatus(s, SettlementStatus.COMPLETED);
        assertThatThrownBy(() -> s.moveTo(SettlementStatus.LEDGER_POSTED))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("illegal transition");
        assertThat(s.getStatus()).isEqualTo(SettlementStatus.COMPLETED);
    }

    @Test
    void aLegalTransitionIsAppliedAndTerminalStatesHaveNoExit() {
        Settlement s = new Settlement();
        setStatus(s, SettlementStatus.LEDGER_POSTED);
        s.moveTo(SettlementStatus.COMPLETED);
        assertThat(s.getStatus()).isEqualTo(SettlementStatus.COMPLETED);
        for (SettlementStatus any : SettlementStatus.values()) {
            assertThat(SettlementStatus.COMPLETED.canMoveTo(any)).isFalse();
            assertThat(SettlementStatus.COMPENSATED.canMoveTo(any)).isFalse();
            assertThat(SettlementStatus.REJECTED.canMoveTo(any)).isFalse();
        }
    }

    private static void setStatus(Settlement s, SettlementStatus status) {
        try {
            var f = Settlement.class.getDeclaredField("status");
            f.setAccessible(true);
            f.set(s, status);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
