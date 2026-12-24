package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Timeout(60)
class LocalRoleAssignmentsTest {
    private static final String IN_TENANT =
            "{\"user\":\"john\",\"role\":\"editor\",\"tenant\":\"acme\"}";
    private static final LocalRoleAssignmentListOptions ALL =
            LocalRoleAssignmentListOptions.builder().build();

    private StubServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
        permit =
                Permit.builder()
                        .environment(name -> null)
                        .apiKey("canary-canary-canary")
                        .pdpUrl(server.url())
                        .build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void listsWithEveryFilter() {
        server.then(
                reply(
                        200,
                        "["
                                + IN_TENANT
                                + ",{\"user\":\"ann\",\"role\":\"viewer\",\"tenant\":\"acme\","
                                + "\"resource_instance\":\"document:budget\"}]"));
        Page<LocalRoleAssignment> page =
                permit.getLocalRoleAssignments(
                        LocalRoleAssignmentListOptions.builder()
                                .user("a&b c")
                                .role("editor")
                                .tenant("acme")
                                .resource("document")
                                .resourceInstance("document:budget")
                                .page(ListOptions.builder().page(2).perPage(5).build())
                                .build());

        assertEquals(
                "GET /local/role_assignments?user=a%26b%20c&role=editor&tenant=acme"
                        + "&resource=document&resource_instance=document%3Abudget"
                        + "&page=2&per_page=5 HTTP/1.1",
                server.requests().get(0).line());
        assertEquals(2, page.items().size());
        LocalRoleAssignment first = page.items().get(0);
        assertEquals("john", first.user());
        assertEquals("editor", first.role());
        assertEquals("acme", first.tenant());
        assertNull(first.resourceInstance());
        assertEquals("document:budget", page.items().get(1).resourceInstance());
        assertNull(page.totalCount());
    }

    @Test
    void readsAllPages() {
        String full = "[" + (IN_TENANT + ",").repeat(99) + IN_TENANT + "]";
        server.then(reply(200, full), reply(200, "[" + IN_TENANT + "]"));
        List<LocalRoleAssignment> found = new ArrayList<>();
        for (LocalRoleAssignment assignment : permit.getAllLocalRoleAssignments(ALL)) {
            found.add(assignment);
        }
        assertEquals(101, found.size());
        assertEquals(
                "GET /local/role_assignments?page=2&per_page=100 HTTP/1.1",
                server.requests().get(1).line());
    }

    @Test
    void setsNoFilterWithoutOptions() {
        assertEquals(List.of(), permit.getLocalRoleAssignments().items());
        assertEquals(0, permit.getAllLocalRoleAssignments().stream().count());
        assertEquals(
                List.of(
                        "GET /local/role_assignments?page=1 HTTP/1.1",
                        "GET /local/role_assignments?page=1&per_page=100 HTTP/1.1"),
                server.requests().stream().map(StubServer.Request::line).toList());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "null",
                "[null]",
                "[{}]",
                "[{\"role\":\"r\",\"tenant\":\"t\"}]",
                "[{\"user\":\"u\",\"tenant\":\"t\"}]",
                "[{\"user\":\"u\",\"role\":\"r\"}]",
                "[{\"user\":null,\"role\":\"r\",\"tenant\":\"t\"}]",
            })
    void refusesOtherReplies(String body) {
        server.then(reply(200, body));
        assertThrows(UnexpectedResponseException.class, () -> permit.getLocalRoleAssignments(ALL));
    }

    @Test
    void saysThatOnlyTheContainerServesTheCall() {
        server.then(reply(404, ""));
        NotFoundException e =
                assertThrows(NotFoundException.class, () -> permit.getLocalRoleAssignments(ALL));
        assertTrue(e.getMessage().contains("Only the PDP container"), e.getMessage());
    }

    @Test
    void refusesBlankFilters() {
        LocalRoleAssignmentListOptions.Builder builder = LocalRoleAssignmentListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.user(" "));
        assertThrows(IllegalArgumentException.class, () -> builder.role(""));
        assertThrows(IllegalArgumentException.class, () -> builder.tenant(""));
        assertThrows(IllegalArgumentException.class, () -> builder.resource(""));
        assertThrows(IllegalArgumentException.class, () -> builder.resourceInstance(""));
    }
}
