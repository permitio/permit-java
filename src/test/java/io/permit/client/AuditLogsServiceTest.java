package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;
import io.permit.client.model.AuditLogDetailedRead;
import io.permit.client.model.AuditLogQueryType;
import io.permit.client.model.AuditLogRead;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

@Timeout(60)
class AuditLogsServiceTest {
    private static final String LOG =
            """
            {"id": "l1", "org_id": "o", "project_id": "p", "env_id": "e", "pdp_config_id": "c1",
             "timestamp": "2026-01-01T00:00:00Z", "created_at": "2026-01-01T00:00:01Z",
             "decision": false, "user_key": "alice", "action": "read", "resource_type": "document",
             "tenant": "default", "raw_data": {"decision_id": "d1"}, "objects": {}}
            """;

    private StubServer server;
    private Permit permit;
    private AuditLogsService auditLogs;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, LOG));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .build();
        auditLogs = permit.auditLogs();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    private static String page(String items) {
        return "{\"data\": ["
                + items
                + "], \"total_count\": 20000, \"page_count\": 100, \"pagination_count\": 10000}";
    }

    private String lineFor(AuditLogListOptions options) {
        server.then(reply(200, page("")));
        auditLogs.list(options);
        return server.requests().get(server.requests().size() - 1).line();
    }

    @Test
    void listsWithoutFilters() {
        server.then(reply(200, page(LOG)));
        Page<AuditLogRead> page = auditLogs.list(AuditLogListOptions.builder().build());
        assertEquals(20000, page.totalCount());
        AuditLogRead log = page.items().get(0);
        assertEquals("l1", log.id());
        assertEquals(false, log.decision());
        assertEquals("alice", log.userKey());
        assertEquals(
                "GET /v2/pdps/p/e/audit_logs?page=1 HTTP/1.1", server.requests().get(0).line());
    }

    @Test
    void listsWithEveryFilter() {
        AuditLogListOptions options =
                AuditLogListOptions.builder()
                        .page(ListOptions.builder().page(2).perPage(5).build())
                        .pdpId("c1")
                        .users(List.of("a b", "bob@example.com"))
                        .decision(false)
                        .resources(List.of("document", "folder"))
                        .tenant("t&1")
                        .action("read")
                        .between(
                                Instant.ofEpochSecond(1767225600),
                                Instant.ofEpochSecond(1767225660))
                        .queryType(AuditLogQueryType.GET_USER_PERMISSIONS)
                        .build();
        assertEquals(
                "GET /v2/pdps/p/e/audit_logs?pdp_id=c1&users=a%20b&users=bob%40example.com"
                        + "&decision=false&resources=document&resources=folder&tenant=t%261"
                        + "&action=read&timestamp_from=1767225600&timestamp_to=1767225660"
                        + "&query=get_user_permissions&page=2&per_page=5 HTTP/1.1",
                lineFor(options));
    }

    @Test
    void sendsRangeThatStartsAtTheEpoch() {
        AuditLogListOptions options =
                AuditLogListOptions.builder()
                        .between(Instant.EPOCH, Instant.ofEpochSecond(1767225600))
                        .build();
        assertEquals(
                "GET /v2/pdps/p/e/audit_logs?timestamp_from=1&timestamp_to=1767225600&page=1"
                        + " HTTP/1.1",
                lineFor(options));
    }

    @Test
    void sendsRangeThatHoldsEveryLogOfTheStartedSeconds() {
        AuditLogListOptions options =
                AuditLogListOptions.builder()
                        .between(
                                Instant.parse("2026-01-01T00:00:00.900Z"),
                                Instant.parse("2026-01-01T00:01:00.000000001Z"))
                        .build();
        assertEquals(
                "GET /v2/pdps/p/e/audit_logs?timestamp_from=1767225600&timestamp_to=1767225661"
                        + "&page=1 HTTP/1.1",
                lineFor(options));
    }

    /** The API ignores a start without an end, and an end without a start. */
    @Test
    void fillsInTheOtherEndOfARange() {
        Instant time = Instant.parse("2026-01-01T00:00:00.5Z");
        AuditLogListOptions from = AuditLogListOptions.builder().from(time).build();
        AuditLogListOptions to = AuditLogListOptions.builder().to(time).build();
        assertEquals(
                "GET /v2/pdps/p/e/audit_logs?timestamp_from=1767225600&timestamp_to=253402300799"
                        + "&page=1 HTTP/1.1",
                lineFor(from));
        assertEquals(
                "GET /v2/pdps/p/e/audit_logs?timestamp_from=1&timestamp_to=1767225601&page=1"
                        + " HTTP/1.1",
                lineFor(to));
        assertEquals(time, from.from());
        assertNull(from.to());
        assertNull(to.from());
        assertEquals(time, to.to());
    }

    @Test
    void takesBothEndsOfARangeInAnyOrder() {
        Instant start = Instant.ofEpochSecond(1767225600);
        Instant end = start.plusSeconds(60);
        String both = lineFor(AuditLogListOptions.builder().between(start, end).build());
        assertEquals(both, lineFor(AuditLogListOptions.builder().from(start).to(end).build()));
        assertEquals(both, lineFor(AuditLogListOptions.builder().to(end).from(start).build()));
    }

    @Test
    void refusesRangeThatEndsBeforeItStarts() {
        Instant start = Instant.ofEpochSecond(1767225600);
        Instant end = start.minusSeconds(1);
        AuditLogListOptions.Builder builder = AuditLogListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.between(start, end));
        assertNull(builder.build().from());
        assertThrows(IllegalArgumentException.class, () -> builder.from(start).to(end).build());
        assertEquals(start, builder.to(start).build().to());
    }

    @Test
    void readsAllUpToTheLimitOfTheApi() {
        server.then(reply(200, page(LOG)), reply(400, "{\"error_code\": \"MAX_RESULTS\"}"));
        AuditLogListOptions options = AuditLogListOptions.builder().action("read").build();
        Iterator<AuditLogRead> logs = auditLogs.all(options).iterator();
        assertEquals("l1", logs.next().id());
        assertEquals(400, assertThrows(PermitApiException.class, logs::hasNext).status());
        assertEquals(
                "GET /v2/pdps/p/e/audit_logs?action=read&page=1&per_page=100 HTTP/1.1",
                server.requests().get(0).line());
    }

    @Test
    void getsAuditLogWithDecisionLog() {
        AuditLogDetailedRead log = auditLogs.get("a b");
        assertEquals("l1", log.id());
        assertEquals(Map.of("decision_id", "d1"), log.rawData());
        assertEquals("GET /v2/pdps/p/e/audit_logs/a%20b HTTP/1.1", server.requests().get(0).line());
    }
}
