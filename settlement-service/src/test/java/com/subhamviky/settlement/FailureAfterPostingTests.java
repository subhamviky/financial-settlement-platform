package com.subhamviky.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.subhamviky.e2a.cqrs.CommandContext;
import com.subhamviky.settlement.ledger.AccountRepository;
import com.subhamviky.settlement.outbox.OutboxRepository;
import com.subhamviky.settlement.outbox.OutboxWriter;
import com.subhamviky.settlement.settlement.Settlement;
import com.subhamviky.settlement.settlement.StuckSettlementRecovery;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * AC-23: T1 has moved the money, then T2 fails (here its outbox insert, once; a lost database
 * connection is the same). The key must not become free: a retry would debit the payer twice.
 */
@SpringBootTest
@AutoConfigureMockMvc
class FailureAfterPostingTests {

    static final BigDecimal AMOUNT = new BigDecimal("333.33");

    @TestConfiguration
    static class FailingCompletion {
        @Bean
        @Primary
        OutboxWriter failingOnce(OutboxRepository outbox, ObjectMapper json) {
            return new OutboxWriter(outbox, json) {
                private boolean failed;
                @Override
                public void write(String eventType, Settlement s, CommandContext ctx) {
                    if (SETTLEMENT_COMPLETED.equals(eventType) && s.getAmount().compareTo(AMOUNT) == 0 && !failed) {
                        failed = true;
                        throw new IllegalStateException("simulated failure in T2");
                    }
                    super.write(eventType, s, ctx);
                }
            };
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private AccountRepository accounts;
    @Autowired private StuckSettlementRecovery recovery;

    private MvcResult submit(String key) throws Exception {
        String body = """
                {"payerAccount":"ACC-1000","payeeAccount":"ACC-2000","amount":%s,"currency":"EUR"}""".formatted(AMOUNT);
        return mvc.perform(post("/api/v1/settlements").header("X-Tenant-Id", "acme").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private BigDecimal payerBalance() {
        return accounts.findById("ACC-1000").orElseThrow().getBalance();
    }

    @Test
    void ac23_aFailureAfterThePostingNeverMovesTheMoneyTwice() throws Exception {
        String key = UUID.randomUUID().toString();
        BigDecimal before = payerBalance();
        assertThatThrownBy(() -> submit(key)).hasRootCauseMessage("simulated failure in T2");

        MvcResult retry = submit(key);
        assertThat(payerBalance()).isEqualByComparingTo(before.subtract(AMOUNT));       // debited once
        assertThat(retry.getResponse().getStatus()).isEqualTo(409);
        assertThat(retry.getResponse().getContentAsString()).contains("not known");

        recovery.recover(Instant.now().plusSeconds(1));

        MvcResult replay = submit(key);
        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getResponse().getContentAsString()).contains("COMPLETED");
        assertThat(payerBalance()).isEqualByComparingTo(before.subtract(AMOUNT));
    }
}
