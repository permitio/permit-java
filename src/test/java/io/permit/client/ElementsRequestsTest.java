package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.AccessRequestCreateDetails;
import io.permit.client.model.AccessRequestReview;
import io.permit.client.model.AccessRequestReviewDeny;
import io.permit.client.model.AccessRequestUserCreate;
import io.permit.client.model.OperationApprovalCreateDetails;
import io.permit.client.model.OperationApprovalReview;
import io.permit.client.model.OperationApprovalUserCreate;
import io.permit.client.model.RequestStatus;
import io.permit.client.model.Secret;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

/** The calls that Permit Elements makes as a logged-in user. */
@Timeout(60)
class ElementsRequestsTest {
    private static final String ACCESS =
            """
            {"id": "r1", "status": "pending", "access_request_details":
             {"tenant": "t", "role": "admin", "resource": "doc"}, "organization_id": "o",
             "project_id": "p", "environment_id": "e", "type": "access_request",
             "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"}
            """;
    private static final String APPROVAL =
            """
            {"id": "o1", "status": "pending", "access_request_details":
             {"tenant": "t", "resource": "doc", "resource_instance": "1"},
             "requesting_user_id": "u", "organization_id": "o", "project_id": "p",
             "environment_id": "e", "type": "operation_approval",
             "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"}
            """;
    private static final String ACCESS_PATH = "/v2/elements/p/e/config/c%20c/access_requests";
    private static final String APPROVAL_PATH = "/v2/elements/p/e/config/c%20c/operation_approval";
    private static final Secret TOKEN = Secret.of("user-token-0123456789");

    private StubServer server;
    private Permit permit;
    private ElementsService elements;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(500, "{}"));
        permit =
                Permit.builder()
                        .apiKey("canary-canary-canary")
                        .apiUrl(server.url())
                        .scope("p", "e")
                        .build();
        elements = permit.elements();
    }

    @AfterEach
    void stop() throws IOException {
        permit.close();
        server.close();
    }

    @Test
    void listsAccessRequestsWithFilters() {
        server.then(reply(200, "{\"data\": [" + ACCESS + "]}"));
        ElementsAccessRequestListOptions options =
                ElementsAccessRequestListOptions.builder()
                        .status(RequestStatus.APPROVED)
                        .tenant("t t")
                        .role("admin")
                        .resource("doc")
                        .resourceInstance("1")
                        .page(ListOptions.builder().perPage(5).build())
                        .build();

        assertEquals(1, elements.listAccessRequests("c c", TOKEN, options).items().size());
        assertSent(
                "GET",
                ACCESS_PATH
                        + "?status=approved&tenant=t%20t&role=admin&resource=doc"
                        + "&resource_instance_id=1&page=1&per_page=5");
    }

    @Test
    void refusesABlankFilterOfAccessRequests() {
        ElementsAccessRequestListOptions.Builder options =
                ElementsAccessRequestListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> options.tenant(""));
        assertThrows(IllegalArgumentException.class, () -> options.role(""));
        assertThrows(IllegalArgumentException.class, () -> options.resource(""));
        assertThrows(IllegalArgumentException.class, () -> options.resourceInstance(""));
    }

    @Test
    void refusesABlankFilterOfOperationApprovals() {
        OperationApprovalListOptions.Builder options = OperationApprovalListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> options.resource(""));
        assertThrows(IllegalArgumentException.class, () -> options.resourceInstance(""));
    }

    @Test
    void listsAllAccessRequestsAsTheUser() {
        server.then(reply(200, "{\"data\": [" + ACCESS + "]}"), reply(200, "{\"data\": []}"));

        long count =
                elements
                        .allAccessRequests(
                                "c c", TOKEN, ElementsAccessRequestListOptions.builder().build())
                        .stream()
                        .count();

        assertEquals(1, count);
        assertSent("GET", ACCESS_PATH + "?page=1&per_page=100");
        assertEquals(
                "Bearer " + TOKEN.reveal(),
                server.requests().get(1).headers().get("authorization"));
    }

    @Test
    void getsAnAccessRequest() {
        server.then(reply(200, ACCESS));

        assertEquals("r1", elements.getAccessRequest("c c", TOKEN, "r r").id());
        assertSent("GET", ACCESS_PATH + "/r%20r");
    }

    @Test
    void createsAnAccessRequest() {
        server.then(reply(200, ACCESS));

        elements.createAccessRequest(
                "c c",
                TOKEN,
                AccessRequestUserCreate.builder(
                                AccessRequestCreateDetails.builder("t", "admin").build())
                        .build());

        assertSent("POST", ACCESS_PATH);
        assertEquals("{\"access_request_details\":{\"role\":\"admin\",\"tenant\":\"t\"}}", body());
    }

    @Test
    void approvesAnAccessRequest() {
        server.then(reply(200, ACCESS));

        elements.approveAccessRequest(
                "c c", TOKEN, "r r", AccessRequestReview.builder().reviewerComment("ok").build());

        assertSent("PUT", ACCESS_PATH + "/r%20r/approve");
        assertEquals("{\"reviewer_comment\":\"ok\"}", body());
    }

    @Test
    void refusesToApproveAnAccessRequestWithARole() {
        AccessRequestReview review = AccessRequestReview.builder().role("viewer").build();

        IllegalArgumentException refused =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> elements.approveAccessRequest("c c", TOKEN, "r r", review));

        assertTrue(refused.getMessage().contains("updateAccessRequestReviewer"));
        assertEquals(0, server.requests().size());
    }

    @Test
    void deniesAnAccessRequest() {
        server.then(reply(200, ACCESS));

        elements.denyAccessRequest(
                "c c",
                TOKEN,
                "r r",
                AccessRequestReviewDeny.builder().reviewerComment("no").build());

        assertSent("PUT", ACCESS_PATH + "/r%20r/deny");
        assertEquals("{\"reviewer_comment\":\"no\"}", body());
    }

    @Test
    void cancelsAnAccessRequest() {
        server.then(reply(200, ACCESS));

        elements.cancelAccessRequest("c c", TOKEN, "r r");

        assertSent("PUT", ACCESS_PATH + "/r%20r/cancel");
    }

    @Test
    void updatesTheReviewerOfAnAccessRequest() {
        server.then(reply(200, ACCESS));

        elements.updateAccessRequestReviewer(
                "c c",
                TOKEN,
                "r r",
                AccessRequestReview.builder().role("viewer").reviewerComment("no").build());

        assertSent("PATCH", ACCESS_PATH + "/r%20r/reviewer");
        assertEquals("{\"reviewer_comment\":\"no\",\"role\":\"viewer\"}", body());
    }

    @Test
    void listsOperationApprovalsWithFilters() {
        server.then(reply(200, "{\"data\": [" + APPROVAL + "]}"));
        OperationApprovalListOptions options =
                OperationApprovalListOptions.builder()
                        .status(RequestStatus.DENIED)
                        .resource("doc")
                        .resourceInstance("1")
                        .page(ListOptions.builder().page(3).build())
                        .build();

        assertEquals(1, elements.listOperationApprovals("c c", TOKEN, options).items().size());
        assertSent("GET", APPROVAL_PATH + "?status=denied&resource=doc&resource_instance=1&page=3");
    }

    @Test
    void getsAnOperationApproval() {
        server.then(reply(200, APPROVAL));

        assertEquals("o1", elements.getOperationApproval("c c", TOKEN, "o o").id());
        assertSent("GET", APPROVAL_PATH + "/o%20o");
    }

    @Test
    void createsAnOperationApproval() {
        server.then(reply(200, APPROVAL));

        elements.createOperationApproval(
                "c c",
                TOKEN,
                OperationApprovalUserCreate.builder(
                                OperationApprovalCreateDetails.builder("t", "doc").build())
                        .build());

        assertSent("POST", APPROVAL_PATH);
        assertEquals(
                "{\"access_request_details\":{\"resource\":\"doc\",\"tenant\":\"t\"}}", body());
    }

    @Test
    void approvesAnOperationApproval() {
        server.then(reply(200, APPROVAL));

        elements.approveOperationApproval(
                "c c",
                TOKEN,
                "o o",
                OperationApprovalReview.builder().reviewerComment("no").build());

        assertSent("PUT", APPROVAL_PATH + "/o%20o/approve");
        assertEquals("{\"reviewer_comment\":\"no\"}", body());
    }

    @Test
    void deniesAnOperationApproval() {
        server.then(reply(200, APPROVAL));

        elements.denyOperationApproval(
                "c c",
                TOKEN,
                "o o",
                OperationApprovalReview.builder().reviewerComment("no").build());

        assertSent("PUT", APPROVAL_PATH + "/o%20o/deny");
        assertEquals("{\"reviewer_comment\":\"no\"}", body());
    }

    @Test
    void cancelsAnOperationApproval() {
        server.then(reply(200, APPROVAL));

        elements.cancelOperationApproval("c c", TOKEN, "o o");

        assertSent("PUT", APPROVAL_PATH + "/o%20o/cancel");
    }

    @Test
    void updatesTheReviewerOfAnOperationApproval() {
        server.then(reply(200, APPROVAL));

        elements.updateOperationApprovalReviewer(
                "c c",
                TOKEN,
                "o o",
                OperationApprovalReview.builder().reviewerComment("no").build());

        assertSent("PATCH", APPROVAL_PATH + "/o%20o/reviewer");
        assertEquals("{\"reviewer_comment\":\"no\"}", body());
    }

    /** The API answers 403 to a second request, because the request is not pending then. */
    @Test
    void decidesOnceIfTheServerFails() {
        AccessRequestReview review = AccessRequestReview.builder().build();
        AccessRequestReviewDeny denial = AccessRequestReviewDeny.builder().build();
        OperationApprovalReview opinion = OperationApprovalReview.builder().build();
        List<Executable> calls =
                List.of(
                        () -> elements.approveAccessRequest("c", TOKEN, "r", review),
                        () -> elements.denyAccessRequest("c", TOKEN, "r", denial),
                        () -> elements.cancelAccessRequest("c", TOKEN, "r"),
                        () -> elements.approveOperationApproval("c", TOKEN, "o", opinion),
                        () -> elements.denyOperationApproval("c", TOKEN, "o", opinion),
                        () -> elements.cancelOperationApproval("c", TOKEN, "o"));
        for (Executable call : calls) {
            int before = server.requests().size();
            server.then(reply(503, "{}"), reply(403, "{}"));

            assertThrows(ServerException.class, call);

            assertEquals(before + 1, server.requests().size());
            assertThrows(ForbiddenException.class, call);
        }
    }

    @Test
    void refusesATokenThatAHeaderCannotHoldWithoutQuotingIt() {
        Secret broken = Secret.of("user-token\nsecond-line");

        IllegalArgumentException refused =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> elements.getAccessRequest("c", broken, "r"));

        assertFalse(refused.getMessage().contains("user-token"), refused.getMessage());
        assertEquals(0, server.requests().size());
    }

    @Test
    void hidesTheTokenOfTheUserThatTheServerSendsBack() {
        server.then(
                reply(403, "{\"message\": \"Bad token " + TOKEN.reveal() + "\"}"),
                reply(200, "<html>" + TOKEN.reveal() + "</html>"));

        for (int call = 0; call < 2; call++) {
            PermitException failure =
                    assertThrows(
                            PermitException.class,
                            () -> elements.getAccessRequest("c c", TOKEN, "r"));
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            assertFalse(trace.toString().contains(TOKEN.reveal()), trace.toString());
        }
    }

    /** Checks the first request, which holds the token of the user and not the API key. */
    private void assertSent(String method, String target) {
        StubServer.Request request = server.requests().get(0);
        assertEquals(method + " " + target + " HTTP/1.1", request.line());
        assertEquals("Bearer " + TOKEN.reveal(), request.headers().get("authorization"));
    }

    private String body() {
        return server.requests().get(0).body();
    }
}
