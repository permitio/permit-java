package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;
import io.permit.client.model.ElementsLogin;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;

@Timeout(60)
class ElementsServiceTest {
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
    void logsAUserIn() {
        server.then(
                reply(
                        200,
                        """
                        {"redirect_url": "https://embed/login?token=secret-redirect",
                         "token": "secret-token", "element_bearer_token": "secret-bearer",
                         "error": null, "error_code": null, "extra": null}
                        """));

        ElementsLogin login = permit.elements().loginAs("a b", "acme");

        assertEquals("https://embed/login?token=secret-redirect", login.redirectUrl().reveal());
        assertNotNull(login.token());
        assertEquals("secret-token", login.token().reveal());
        assertFalse(login.toString().contains("secret-"), login.toString());
        StubServer.Request request = server.requests().get(0);
        assertEquals("POST /v2/auth/elements_login_as HTTP/1.1", request.line());
        assertEquals("{\"tenant_id\":\"acme\",\"user_id\":\"a b\"}", request.body());
    }

    @Test
    @SuppressWarnings("NullAway") // A caller without null checks can pass null.
    void refusesALoginWithoutAUserOrATenant() {
        assertThrows(NullPointerException.class, () -> permit.elements().loginAs(null, "acme"));
        assertThrows(NullPointerException.class, () -> permit.elements().loginAs("a b", null));
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void returnsTheErrorOfARefusedLogin() {
        server.then(
                reply(
                        200,
                        """
                        {"redirect_url": "https://embed/error", "error": "no such user",
                         "error_code": 404, "token": null, "element_bearer_token": null}
                        """));

        ElementsLogin login = permit.elements().loginAs("nobody", "acme");

        assertEquals("no such user", login.error());
        assertNull(login.token());
    }
}
