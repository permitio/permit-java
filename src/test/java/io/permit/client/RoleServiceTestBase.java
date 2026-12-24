package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.StubServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.List;

/** A client and a stub of the Permit API for the tests of roles and condition sets. */
@Timeout(60)
abstract class RoleServiceTestBase {
    /** The fields that every object of the API has. */
    static final String COMMON =
            """
            "id": "1", "organization_id": "o", "project_id": "p", "environment_id": "e",
            "created_at": "2026-01-01T00:00:00Z", "updated_at": "2026-01-01T00:00:00Z"\
            """;

    StubServer server;
    Permit permit;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer(reply(200, "[]"));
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

    /** Checks the only request that the server got. */
    void assertSent(String line, String body) {
        assertEquals(1, server.requests().size());
        assertRequest(0, line, body);
    }

    /** Checks that a call is sent again after status 503 and after a lost reply. */
    void assertSentAgain(String json, Runnable call) {
        server.then(reply(503, ""), StubServer.drop(), reply(200, json));
        call.run();
        List<StubServer.Request> requests = server.requests();
        assertEquals(3, requests.size());
        for (int i = 1; i < 3; i++) {
            assertRequest(
                    i, requests.get(0).line().replace(" HTTP/1.1", ""), requests.get(0).body());
        }
    }

    /** Checks that a call is sent once if the server may have acted on it. */
    void assertSentOnce(Runnable call) {
        server.then(reply(503, ""));
        assertThrows(ServerException.class, call::run);
        assertEquals(1, server.requests().size());
    }

    void assertRequest(int index, String line, String body) {
        StubServer.Request request = server.requests().get(index);
        assertEquals(line + " HTTP/1.1", request.line());
        assertEquals(body, request.body());
    }
}
