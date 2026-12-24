package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.AccessRequestCreateDetails;
import io.permit.client.model.AccessRequestRead;
import io.permit.client.model.AccessRequestReview;
import io.permit.client.model.AccessRequestReviewDeny;
import io.permit.client.model.AccessRequestUserCreate;
import io.permit.client.model.RequestStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.util.List;

@Timeout(60)
class AccessRequestsServiceTest {
    private static final String REQUEST =
            """
            {"id": "r1", "status": "pending", "access_request_details":
             {"tenant": "t", "role": "admin", "resource": "doc"}, "organization_id": "o",
             "project_id": "p", "environment_id": "e", "type": "access_request",
             "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"}
            """;
    private static final String LIST = "{\"data\": [" + REQUEST + "], \"total_count\": 1}";
    private static final String PATH =
            "/v2/facts/p/e/access_requests/c%20c/user/u%20u/tenant/t%20t";

    private StubServer server;
    private Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(500, "{}"));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .build();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void listsAPageWithFilters() {
        server.then(reply(200, LIST));
        AccessRequestListOptions options =
                AccessRequestListOptions.builder()
                        .status(RequestStatus.PENDING)
                        .role("admin")
                        .resource("doc")
                        .resourceInstance("a b")
                        .page(ListOptions.builder().page(2).perPage(5).build())
                        .build();

        Page<?> page = permit.accessRequests().list("c c", "u u", "t t", options);

        assertEquals(1, page.items().size());
        assertLine(
                "GET",
                "?status=pending&role=admin&resource=doc&resource_instance_id=a%20b"
                        + "&page=2&per_page=5");
    }

    @Test
    void refusesABlankFilter() {
        AccessRequestListOptions.Builder options = AccessRequestListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> options.role(""));
        assertThrows(IllegalArgumentException.class, () -> options.resource(""));
        assertThrows(IllegalArgumentException.class, () -> options.resourceInstance(""));
    }

    @Test
    void listsAll() {
        server.then(reply(200, LIST), reply(200, "{\"data\": []}"));

        long count =
                permit
                        .accessRequests()
                        .all("c c", "u u", "t t", AccessRequestListOptions.builder().build())
                        .stream()
                        .count();

        assertEquals(1, count);
        assertLine("GET", "?page=1&per_page=100");
    }

    @Test
    void getsOne() {
        server.then(reply(200, REQUEST));

        AccessRequestRead request = permit.accessRequests().get("c c", "u u", "t t", "r r");

        assertEquals("r1", request.id());
        assertLine("GET", "/r%20r");
    }

    @Test
    void createsOne() {
        server.then(reply(200, REQUEST));

        permit.accessRequests()
                .create(
                        "c c",
                        "u u",
                        "t t",
                        AccessRequestUserCreate.builder(
                                        AccessRequestCreateDetails.builder("t t", "admin").build())
                                .reason("why")
                                .build());

        assertLine("POST", "");
        assertEquals(
                "{\"access_request_details\":{\"role\":\"admin\",\"tenant\":\"t t\"},"
                        + "\"reason\":\"why\"}",
                body());
    }

    @Test
    void approvesOne() {
        server.then(reply(200, REQUEST));

        permit.accessRequests()
                .approve(
                        "c c",
                        "u u",
                        "t t",
                        "r r",
                        AccessRequestReview.builder().reviewerComment("ok").build());

        assertLine("PUT", "/r%20r/approve");
        assertEquals("{\"reviewer_comment\":\"ok\"}", body());
    }

    @Test
    void refusesToApproveWithARole() {
        AccessRequestReview review = AccessRequestReview.builder().role("viewer").build();

        IllegalArgumentException refused =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> permit.accessRequests().approve("c c", "u u", "t t", "r r", review));

        assertTrue(refused.getMessage().contains("updateAccessRequestReviewer"));
        assertEquals(0, server.requests().size());
    }

    @Test
    void deniesOne() {
        server.then(reply(200, REQUEST));

        permit.accessRequests()
                .deny("c c", "u u", "t t", "r r", AccessRequestReviewDeny.builder().build());

        assertLine("PUT", "/r%20r/deny");
        assertEquals("{}", body());
    }

    @Test
    void cancelsOne() {
        server.then(reply(200, REQUEST));

        permit.accessRequests().cancel("c c", "u u", "t t", "r r");

        assertLine("PUT", "/r%20r/cancel");
    }

    @Test
    void updatesTheReviewer() {
        server.then(reply(200, REQUEST));

        permit.accessRequests()
                .updateReviewer("c c", "u u", "t t", "r r", AccessRequestReview.builder().build());

        assertLine("PATCH", "/r%20r/reviewer");
        assertEquals("{}", body());
    }

    /** The API answers 403 to a second request, because the access request is not pending then. */
    @Test
    void decidesOnceIfTheServerFails() {
        AccessRequestsService requests = permit.accessRequests();
        AccessRequestReview review = AccessRequestReview.builder().build();
        AccessRequestReviewDeny denial = AccessRequestReviewDeny.builder().build();
        List<Executable> calls =
                List.of(
                        () -> requests.approve("c", "u", "t", "r", review),
                        () -> requests.deny("c", "u", "t", "r", denial),
                        () -> requests.cancel("c", "u", "t", "r"));
        for (Executable call : calls) {
            int before = server.requests().size();
            server.then(reply(503, "{}"), reply(403, "{}"));

            assertThrows(ServerException.class, call);

            assertEquals(before + 1, server.requests().size());
            assertThrows(ForbiddenException.class, call);
        }
    }

    private void assertLine(String method, String rest) {
        assertEquals(method + " " + PATH + rest + " HTTP/1.1", server.requests().get(0).line());
    }

    private String body() {
        return server.requests().get(0).body();
    }
}
