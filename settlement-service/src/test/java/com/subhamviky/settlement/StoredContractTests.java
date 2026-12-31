package com.subhamviky.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.subhamviky.settlement.outbox.OutboxEvent;
import com.subhamviky.settlement.outbox.OutboxRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Lock on what stored data depends on: table and column names, the idempotency record and its request
 * fingerprint, and the event payload. Records written before a change must still be read after it, so these
 * values are written out here. A test that needs a new value here means behaviour changed.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StoredContractTests {

    private static final String BODY =
            "{\"payerAccount\":\"ACC-1000\",\"payeeAccount\":\"ACC-2000\",\"amount\":12.34,\"currency\":\"EUR\"}";
    private static final String FINGERPRINT = "f1a212913e5bf9f5aa5f70df8e735b04f7d4a49c73c2772002b05e10a2f2e3c1";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private OutboxRepository outbox;
    @Autowired private JdbcTemplate jdbc;

    private MvcResult submit(String key) throws Exception {
        return mvc.perform(post("/api/v1/settlements").header("X-Tenant-Id", "acme").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andReturn();
    }

    private Map<String, Object> idempotencyRecord(String key) {
        return jdbc.queryForMap("select * from idempotency_record where tenant_id = 'acme' and idempotency_key = ?", key);
    }

    @Test
    void tableAndColumnNames() {
        Map<String, List<String>> columnsByTable = jdbc.queryForList(
                        "select table_name, column_name from information_schema.columns "
                                + "where table_schema = 'public' and table_name <> 'flyway_schema_history'")
                .stream().collect(Collectors.groupingBy(row -> (String) row.get("table_name"),
                        Collectors.mapping(row -> (String) row.get("column_name"), Collectors.toList())));

        assertThat(columnsByTable.keySet()).containsExactlyInAnyOrder(
                "account", "settlement", "ledger_entry", "outbox_event", "idempotency_record", "ledger_adjustment");
        assertThat(columnsByTable.get("account"))
                .containsExactlyInAnyOrder("id", "tenant_id", "currency", "balance", "version");
        assertThat(columnsByTable.get("settlement")).containsExactlyInAnyOrder("id", "tenant_id", "payer_account",
                "payee_account", "amount", "currency", "status", "failure_reason", "version", "created_at",
                "updated_at", "idempotency_key");
        assertThat(columnsByTable.get("ledger_entry")).containsExactlyInAnyOrder("id", "settlement_id", "account_id",
                "direction", "amount", "posting_type", "created_at");
        assertThat(columnsByTable.get("outbox_event")).containsExactlyInAnyOrder("id", "event_id", "tenant_id",
                "aggregate_id", "event_type", "payload", "created_at", "published_at");
        assertThat(columnsByTable.get("idempotency_record")).containsExactlyInAnyOrder("tenant_id", "idempotency_key",
                "fingerprint", "status", "http_status", "response_body", "created_at", "updated_at");
        assertThat(columnsByTable.get("ledger_adjustment")).containsExactlyInAnyOrder("id", "tenant_id",
                "settlement_id", "adjustment_type", "amount", "debit_account", "credit_account", "reason",
                "reference", "created_at");
    }

    @Test
    void theIdempotencyRecordAndTheCompletedEventPayload() throws Exception {
        String key = "lock-" + UUID.randomUUID();
        String response = submit(key).getResponse().getContentAsString();
        String settlementId = json.readTree(response).get("settlementId").asText();

        Map<String, Object> record = idempotencyRecord(key);
        assertThat(record.get("status")).isEqualTo("SUCCEEDED");
        assertThat(record.get("http_status")).isEqualTo(201);
        assertThat(record.get("fingerprint")).isEqualTo(FINGERPRINT);
        assertThat(json.readTree((String) record.get("response_body"))).isEqualTo(json.readTree(response));
        assertThat(json.readTree(response).fieldNames()).toIterable().containsExactlyInAnyOrder(
                "settlementId", "payerAccount", "payeeAccount", "amount", "currency", "status", "reason");
        assertThat(jdbc.queryForObject("select idempotency_key from settlement where id = ?", String.class,
                UUID.fromString(settlementId))).isEqualTo(key);

        OutboxEvent completed = outbox.findByAggregateIdOrderByIdAsc(UUID.fromString(settlementId)).stream()
                .filter(e -> e.getEventType().equals("settlement.completed")).findFirst().orElseThrow();
        ObjectNode payload = (ObjectNode) json.readTree(completed.getPayload());
        assertThat(payload.get("event_id").asText()).isEqualTo(completed.getEventId().toString());
        assertThat(payload.get("correlation_id").asText()).isNotBlank();
        OffsetDateTime.parse(payload.get("occurred_at").asText());
        payload.put("event_id", "E").put("correlation_id", "C").put("occurred_at", "T");
        JsonNode expected = json.readTree("""
                {"event_id":"E","event_type":"settlement.completed","schema_version":"1","occurred_at":"T",
                 "tenant_id":"acme","correlation_id":"C",
                 "settlement":{"settlement_id":"%s","payer_account":"ACC-1000","payee_account":"ACC-2000",
                               "amount":"12.34","currency":"EUR","status":"COMPLETED","reason":null}}"""
                .formatted(settlementId));
        assertThat((JsonNode) payload).isEqualTo(expected);
    }

    @Test
    void aRecordStoredByAnEarlierVersionIsReplayed() throws Exception {
        String key = "earlier-" + UUID.randomUUID();
        String stored = "{\"settlementId\":\"3933386b-5140-5cc4-99fa-bbca411d4067\",\"payerAccount\":\"ACC-1000\","
                + "\"payeeAccount\":\"ACC-2000\",\"amount\":12.34,\"currency\":\"EUR\",\"status\":\"COMPLETED\","
                + "\"reason\":null}";
        jdbc.update("insert into idempotency_record (tenant_id, idempotency_key, fingerprint, status, http_status, "
                + "response_body, created_at, updated_at) values ('acme', ?, ?, 'SUCCEEDED', 201, ?, "
                + "current_timestamp, current_timestamp)", key, FINGERPRINT, stored);

        MvcResult replay = submit(key);

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(json.readTree(replay.getResponse().getContentAsString())).isEqualTo(json.readTree(stored));
        assertThat(jdbc.queryForObject("select count(*) from settlement where idempotency_key = ?", Integer.class, key))
                .isZero();
    }
}
