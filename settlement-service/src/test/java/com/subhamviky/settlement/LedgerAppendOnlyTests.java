package com.subhamviky.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.subhamviky.settlement.ledger.LedgerEntry;
import com.subhamviky.settlement.ledger.LedgerEntryRepository;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Invariant I-3: ledger entries are never updated or deleted; a reversal is a new entry. This checks the service's
 * behaviour (compensation and replay leave the existing rows as they were) and that the entity offers no mutator.
 * It does not prove that the database refuses an UPDATE or DELETE; there is no such guard (see specs/invariants.toml).
 */
@SpringBootTest
@AutoConfigureMockMvc
class LedgerAppendOnlyTests {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private LedgerEntryRepository entries;

    private MvcResult submit(String key) throws Exception {
        String body = """
                {"payerAccount":"ACC-1000","payeeAccount":"ACC-2000","amount":300000.00,"currency":"EUR"}""";
        return mvc.perform(post("/api/v1/settlements").header("X-Tenant-Id", "acme").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private static String shape(LedgerEntry e) {
        return e.getAccountId() + "|" + e.getDirection() + "|" + e.getAmount().toPlainString() + "|" + e.getPostingType();
    }

    @Test
    void aCompensationAddsReversalEntriesAndLeavesTheOriginalPostingsAsTheyWere() throws Exception {
        String key = UUID.randomUUID().toString();
        MvcResult r = submit(key);
        UUID id = UUID.fromString(json.readTree(r.getResponse().getContentAsString()).get("settlementId").asText());
        List<LedgerEntry> list = entries.findBySettlementIdOrderByIdAsc(id);
        assertThat(list).hasSize(4);
        assertThat(list.subList(0, 2)).allMatch(e -> e.getPostingType() == LedgerEntry.PostingType.POSTING);
        assertThat(list.subList(2, 4)).allMatch(e -> e.getPostingType() == LedgerEntry.PostingType.REVERSAL);
        // the reversal mirrors the posting: same accounts and amount, opposite direction, as new rows
        assertThat(list.get(2).getAccountId()).isEqualTo(list.get(1).getAccountId());
        assertThat(list.get(2).getDirection()).isNotEqualTo(list.get(1).getDirection());
        assertThat(list.get(2).getAmount()).isEqualByComparingTo(list.get(1).getAmount());

        List<String> before = list.stream().map(LedgerAppendOnlyTests::shape).toList();
        submit(key);                                       // a replay of the same request
        List<String> after = entries.findBySettlementIdOrderByIdAsc(id).stream().map(LedgerAppendOnlyTests::shape).toList();
        assertThat(after).isEqualTo(before);
    }

    @Test
    void aLedgerEntryOffersNoWayToChangeItsFields() {
        assertThat(Arrays.stream(LedgerEntry.class.getDeclaredMethods()).map(Method::getName))
                .noneMatch(n -> n.startsWith("set") || n.startsWith("update"));
    }
}
