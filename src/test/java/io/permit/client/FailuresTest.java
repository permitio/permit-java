package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.Endpoint;
import io.permit.client.internal.Query;
import io.permit.client.internal.Route;
import io.permit.client.internal.Secret;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

class FailuresTest {
    private static final String KEY = "canary-canary-canary";
    private static final Secret SECRET = Secret.of("apiKey", KEY);
    private static final Route ROUTE = new Route("get_user", "GET", "/v2/users/{user_id}");
    private static final InstantSource CLOCK =
            InstantSource.fixed(Instant.parse("2026-12-22T10:00:00Z"));
    private static final Failures API =
            new Failures(Endpoint.api("apiUrl", "https://api.permit.io/base", SECRET), CLOCK);
    private static final Failures PDP =
            new Failures(Endpoint.pdp("pdpUrl", "http://localhost:7766", SECRET), CLOCK);
    private static final Failures CLOUD_PDP =
            new Failures(Endpoint.pdp("pdpUrl", "https://cloudpdp.api.permit.io", SECRET), CLOCK);

    private static PermitApiException reply(int status, String body) {
        return API.errorReply(ROUTE, status, body, null, null);
    }

    @ParameterizedTest
    @CsvSource({
        "302, PermitApiException",
        "400, PermitApiException",
        "401, UnauthorizedException",
        "403, ForbiddenException",
        "404, NotFoundException",
        "408, PermitApiException",
        "409, ConflictException",
        "422, ValidationException",
        "429, RateLimitedException",
        "500, ServerException",
        "503, ServerException",
        "599, ServerException",
        "600, PermitApiException"
    })
    void picksTheTypeFromTheStatus(int status, String type) {
        PermitApiException error = reply(status, "");
        assertEquals(type, error.getClass().getSimpleName());
        assertEquals(status, error.status());
        assertEquals("get_user", error.operation());
        assertEquals("get_user: status " + status, error.getMessage());
        assertNull(error.code());
        assertNull(error.detail());
        assertNull(error.requestId());
    }

    @Test
    void readsTheApiErrorBody() {
        PermitApiException error =
                reply(
                        404,
                        """
                        {"id": "req-1", "title": "The title", "error_code": "NOT_FOUND",
                         "message": "No user 'nobody'", "support_link": null,
                         "additional_info": {"deep": [1]}}
                        """);
        assertEquals("NOT_FOUND", error.code());
        assertEquals("No user 'nobody'", error.detail());
        assertEquals("req-1", error.requestId());
        assertEquals(
                "get_user: status 404 NOT_FOUND: No user 'nobody' (request req-1)",
                error.getMessage());
    }

    /** The API gives the reasons for a refused condition set only here. */
    @Test
    void givesTheReportsOfARefusedConditionSet() throws Exception {
        PermitApiException error =
                reply(
                        422,
                        """
                        {"id": "req-1", "title": "t", "error_code": "INVALID_INPUT",
                         "message": "the conditions do not type-check",
                         "additional_info": {"reports": [
                           {"code": "UNDECLARED_REFERENCE", "message": "no such attribute",
                            "reference": "subject.agee", "surface": null,
                            "source_span": {"start": 0, "end": 12}}]}}
                        """);
        Map<String, Object> report = new HashMap<>();
        report.put("code", "UNDECLARED_REFERENCE");
        report.put("message", "no such attribute");
        report.put("reference", "subject.agee");
        report.put("surface", null);
        report.put("source_span", Map.of("start", 0L, "end", 12L));
        Map<String, Object> expected = Map.of("reports", List.of(report));
        assertInstanceOf(ValidationException.class, error);
        assertEquals(expected, error.additionalInfo());
        assertEquals(
                "get_user: status 422 INVALID_INPUT: the conditions do not type-check"
                        + " subject.agee: no such attribute (request req-1)",
                error.getMessage());
        assertFalse(error.toString().contains("UNDECLARED"), error.toString());
        PermitApiException copy = (PermitApiException) roundTrip(error);
        assertEquals(expected, copy.additionalInfo());
    }

    @Test
    void additionalInfoCannotBeChanged() {
        PermitApiException error = reply(400, "{\"additional_info\": {\"a\": [{}]}}");
        Map<?, ?> info = assertInstanceOf(Map.class, error.additionalInfo());
        List<?> items = assertInstanceOf(List.class, info.get("a"));
        assertThrows(UnsupportedOperationException.class, info::clear);
        assertThrows(UnsupportedOperationException.class, () -> items.remove(0));
    }

    @Test
    void readsAdditionalInfoOfAnyType() {
        assertEquals("text", reply(400, "{\"additional_info\": \"text\"}").additionalInfo());
        assertEquals(
                List.of(1L, true), reply(400, "{\"additional_info\": [1, true]}").additionalInfo());
        assertNull(reply(400, "{\"additional_info\": null}").additionalInfo());
        assertNull(reply(400, "{\"message\": \"m\"}").additionalInfo());
        assertNull(reply(400, "").additionalInfo());
    }

    @Test
    void keepsTheRestOfAnErrorWhoseAdditionalInfoCannotBeRead() {
        for (String info :
                List.of(
                        "{\"a\": 1, \"a\": 2}",
                        "\"\\ud800\"",
                        "1" + "0".repeat(1000),
                        "[".repeat(230) + "]".repeat(230))) {
            PermitApiException error =
                    reply(400, "{\"additional_info\": " + info + ", \"message\": \"m\"}");
            assertNull(error.additionalInfo());
            assertEquals("m", error.detail());
        }
    }

    @Test
    void aBodyThatIsCutOffGivesNoAdditionalInfo() {
        String body = "{\"message\": \"m\", \"additional_info\": {\"a\": [\"canary\", \"b\"]}}";
        for (int end = 0; end < body.length(); end++) {
            assertNull(reply(400, body.substring(0, end)).additionalInfo());
        }
    }

    @Test
    void additionalInfoLeavesOutTheCredentialsOfTheCall() {
        String body =
                "{\"additional_info\": {\"pw7\": \"is pw7\", \"n\": 1234567, \"m\": 5,"
                        + " \"Authorization\": \"opaque\", \"b\": \"Bearer opaque\"}}";
        PermitApiException error =
                API.without(Set.of("pw7", "1234567")).errorReply(ROUTE, 400, body, null, null);
        assertEquals(
                Map.of(
                        "[REDACTED]", "is [REDACTED]",
                        "n", "[REDACTED]",
                        "m", 5L,
                        "Authorization", "[REDACTED]",
                        "b", "Bearer [REDACTED]"),
                error.additionalInfo());
    }

    /** K stands for the API key, and S for a secret of the call. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"K\"",
                "\"xKx\"",
                "{\"K\": 1, \"S\": {\"xSx\": [{\"K S\": null}]}}",
                "[[[[\"K\", [\"S\"]]]]]",
                "{\"a\": \"Bearer K\", \"b\": \"Basic S\", \"c\": \"Token S\", \"d\": \"Digest"
                        + " K\"}",
                "{\"body\": \"{\\\"token\\\": \\\"S\\\", \\\"key\\\": \\\"K\\\"}\"}",
                "{\"url\": \"https://user:S@example.com/K?t=S#K\"}",
                "\"K\\nS\\u2028K\\u0000S\"",
                "{\"Authorization\": {\"a\": [\"K\"]}, \"K\\n\": \"\\tS\"}",
            })
    void additionalInfoHoldsNoSecretInAnyPlace(String info) throws Exception {
        String secret = "s3";
        String body = "{\"additional_info\": " + info.replace("K", KEY).replace("S", secret) + "}";
        PermitApiException error =
                API.without(Set.of(secret)).errorReply(ROUTE, 400, body, null, null);
        assertNotNull(error.additionalInfo());
        assertNull(error.getCause());
        assertNoKey(error);
        assertFalse(everythingIn(error).contains(secret), () -> everythingIn(error));
        String serialized = new String(bytes(error), StandardCharsets.ISO_8859_1);
        assertFalse(serialized.contains(secret), serialized);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1234567000",
                "-1234567000",
                "1234567000.0",
                "1234567000.50",
                "1.234567E9",
                "1.234567e+9",
                "0.1234567e10",
                "91234567000",
                "12345670001234567000123",
                "1234567000e500",
            })
    void additionalInfoHidesASecretInANumber(String number) {
        PermitApiException error =
                API.without(Set.of("1234567000"))
                        .errorReply(
                                ROUTE, 400, "{\"additional_info\": [" + number + "]}", null, null);
        List<?> info = assertInstanceOf(List.class, error.additionalInfo());
        String shown = String.valueOf(info.get(0));
        assertTrue(shown.contains("[REDACTED]"), shown);
        assertFalse(shown.contains("1234567"), shown);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Authorization: opaque-1",
                "Authorization: Bearer opaque-1",
                "Authorization: Basic opaque-1",
                "Authorization: Token opaque-1",
                "Authorization: ApiKey opaque-1",
                "authorization=token opaque-1",
                "{'Authorization': 'Token opaque-1'}",
                "bearer opaque-1",
            })
    void hidesTheCredentialAfterItsScheme(String text) {
        String body = "{\"message\": \"" + text + "\", \"additional_info\": [\"" + text + "\"]}";
        PermitApiException error = reply(400, body);
        assertFalse(everythingIn(error).contains("opaque"), everythingIn(error));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Authorization",
                "authorization ",
                "HTTP_AUTHORIZATION",
                "Proxy-Authorization",
                "Authorization:",
                "'Authorization'",
                "Authorization\\u0000",
            })
    void additionalInfoHidesTheValueOfAnAuthorizationField(String name) {
        PermitApiException error =
                reply(400, "{\"additional_info\": {\"" + name + "\": \"opaque-1\", \"b\": 1}}");
        assertFalse(everythingIn(error).contains("opaque"), everythingIn(error));
        assertEquals(1L, assertInstanceOf(Map.class, error.additionalInfo()).get("b"));
    }

    /** A server can wrap a long text at a space. The line break becomes a space again. */
    @ParameterizedTest
    @ValueSource(strings = {"my\\npass word", "my pass\\r\\nword", "my\\tpass\\u2028word"})
    void hidesASecretThatIsWholeOnlyOnOneLine(String text) {
        String body =
                "{\"message\": \"is " + text + "\", \"additional_info\": [\"is " + text + "\"]}";
        PermitApiException error =
                API.without(Set.of("my pass word")).errorReply(ROUTE, 400, body, null, null);
        assertFalse(everythingIn(error).contains("my pass word"), everythingIn(error));
    }

    @Test
    void survivesAnyAdditionalInfo() {
        List<String> infos = new ArrayList<>();
        for (int depth = 215; depth <= 260; depth++) {
            infos.add("[".repeat(depth) + "]".repeat(depth));
            infos.add("{\"a\":".repeat(depth) + "1" + "}".repeat(depth));
        }
        infos.addAll(
                List.of(
                        "1e2147483647",
                        "1e-2147483647",
                        "1e2147483648",
                        "1e99999999999",
                        "-0.0",
                        "0e999999999",
                        "9".repeat(1000),
                        "1." + "9".repeat(998),
                        "1, \"additional_info\": 2",
                        "1, \"a\\ud800\": 2",
                        "{\"\": \"\", \" \": \" \"}"));
        for (String info : infos) {
            PermitApiException error = reply(400, "{\"additional_info\": " + info + "}");
            assertEquals(400, error.status());
            assertNotNull(String.valueOf(error.additionalInfo()));
        }
    }

    /** Each body is as long as an error reply can be. */
    @Test
    void readsAHostileBodyInAShortTime() throws Exception {
        List<String> parts =
                List.of(
                        "[],",
                        "{},",
                        "[".repeat(200) + "]".repeat(200) + ",",
                        "1.5e9,",
                        "1.5e999999999,",
                        "9".repeat(999) + ",",
                        "\"bearer" + " ".repeat(500_000) + "\",",
                        "\"authorization" + " ".repeat(500_000) + "x\",",
                        "\"authorization:" + " ".repeat(500_000) + "\",",
                        "\"authorization:" + "'".repeat(500_000) + ",\",",
                        "\"authorization: token" + " ".repeat(500_000) + ",\",",
                        "\"" + "bearer ".repeat(70_000) + "\",",
                        "\"" + "authorization: ".repeat(30_000) + "\",",
                        "{\"authorization" + " ".repeat(500_000) + "x\": 1},",
                        "{\"" + "authorization ".repeat(35_000) + "x\": 1},",
                        "\"" + "s3".repeat(250_000) + "\",",
                        "\"" + "\\n".repeat(250_000) + "\",");
        Failures failures = API.without(Set.of("s3", "s"));
        for (String part : parts) {
            String items = part.repeat((1 << 20) / part.length());
            String body = "{\"additional_info\": [" + items + "0]}";
            PermitApiException error =
                    assertTimeout(
                            Duration.ofSeconds(10),
                            () -> failures.errorReply(ROUTE, 400, body, null, null),
                            () -> part.substring(0, 5));
            assertNotNull(error.additionalInfo());
            assertTrue(bytes(error).length < 2_000_000, () -> part.substring(0, 5));
        }
    }

    @Test
    void cutsAdditionalInfoThatIsTooDeep() {
        String kept = "[".repeat(50) + "1" + "]".repeat(50);
        String info = "{\"additional_info\": %s}";
        assertEquals(kept, String.valueOf(reply(400, info.formatted(kept)).additionalInfo()));
        for (String inner : List.of("[" + kept + "]", kept.replace("1", "{}"))) {
            assertEquals(
                    "[".repeat(50) + "..." + "]".repeat(50),
                    String.valueOf(reply(400, info.formatted(inner)).additionalInfo()));
        }
        String siblings = "[" + "[".repeat(49) + "1" + "]".repeat(49) + ", [2]]";
        assertEquals(
                siblings, String.valueOf(reply(400, info.formatted(siblings)).additionalInfo()));
    }

    /** An application can log or send an exception on a thread with a small stack. */
    @Test
    void theDeepestAdditionalInfoFitsASmallStack() throws Exception {
        String nested = "{\"a\":[".repeat(109) + "1" + "]}".repeat(109);
        PermitApiException error = reply(400, "{\"additional_info\": " + nested + "}");
        assertNotNull(error.additionalInfo());
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        Runnable use =
                () -> {
                    try {
                        reply(400, "{\"additional_info\": " + nested + "}");
                        PermitApiException copy = (PermitApiException) roundTrip(error);
                        assertEquals(error.additionalInfo(), copy.additionalInfo());
                    } catch (Exception e) {
                        failures.add(e);
                    }
                };
        Thread thread = new Thread(null, use, "small", 512 << 10);
        thread.setUncaughtExceptionHandler((failed, e) -> failures.add(e));
        thread.start();
        thread.join();
        assertEquals(List.of(), failures);
    }

    @Test
    void limitsAdditionalInfo() throws Exception {
        String report = "{\"code\": \"A\", \"message\": \"" + "x".repeat(200) + "\"}";
        String body =
                "{\"additional_info\": {\"reports\": ["
                        + String.join(",", Collections.nCopies(3000, report))
                        + "], \"later\": 1}}";
        // A 422 lists the reports in errors() too, which would add to the size.
        PermitApiException error = reply(400, body);
        Map<?, ?> info = assertInstanceOf(Map.class, error.additionalInfo());
        assertEquals(Set.of("reports"), info.keySet());
        List<?> reports = assertInstanceOf(List.class, info.get("reports"));
        assertTrue(reports.size() > 200 && reports.size() < 400, "" + reports.size());
        // Each report that is there is complete.
        assertEquals(
                Set.of(Map.of("code", "A", "message", "x".repeat(200))), new HashSet<>(reports));
        assertTrue(bytes(error).length < 200_000);
    }

    @Test
    void limitsAdditionalInfoWithLongNames() {
        String members =
                IntStream.range(0, 1000)
                        .mapToObj(i -> "\"" + "x".repeat(500) + i + "\": 1")
                        .collect(Collectors.joining(","));
        PermitApiException error = reply(400, "{\"additional_info\": {" + members + "}}");
        Map<?, ?> info = assertInstanceOf(Map.class, error.additionalInfo());
        assertTrue(info.size() > 100 && info.size() < 200, "" + info.size());
    }

    @Test
    void limitsAdditionalInfoOfManySmallValues() {
        String body =
                "{\"additional_info\": ["
                        + String.join(",", Collections.nCopies(200_000, "[]"))
                        + "]}";
        List<?> info = assertInstanceOf(List.class, reply(400, body).additionalInfo());
        assertTrue(info.size() < 40_000, "" + info.size());
    }

    @Test
    void saysThatAnUnknownPathGivesTheSameReply() {
        String hint =
                "If the object exists, check the API URL: the API answers an unknown path like this"
                        + " too";
        PermitApiException error = reply(404, "{\"detail\": \"Not Found\"}");
        assertInstanceOf(NotFoundException.class, error);
        assertEquals("get_user: status 404: Not Found. " + hint, error.getMessage());
        assertEquals("Not Found", error.detail());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "<html>Not Found</html>",
                "{\"detail\": \"Task not found\"}",
                "{\"error_code\": \"NOT_FOUND\", \"message\": \"Not Found\"}",
                "{\"id\": \"req-1\", \"message\": \"Not Found\"}"
            })
    void doesNotDoubtTheApiUrlForAnother404(String body) {
        assertFalse(reply(404, body).getMessage().contains("API URL"));
    }

    @Test
    void doesNotDoubtTheApiUrlForAnotherStatusOrThePdp() {
        String body = "{\"detail\": \"Not Found\"}";
        assertFalse(reply(400, body).getMessage().contains("API URL"));
        assertFalse(PDP.errorReply(ROUTE, 404, body, null, null).getMessage().contains("API URL"));
    }

    @Test
    void readsOtherErrorBodies() {
        assertEquals("Not Found", reply(404, "{\"detail\": \"Not Found\"}").detail());
        assertEquals("The title", reply(500, "{\"title\": \"The title\"}").detail());
        PermitApiException error = API.errorReply(ROUTE, 502, "{\"id\": 7}", "header-id", null);
        assertEquals("header-id", error.requestId());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"detail\": {\"error\": \"built-in\", \"token\": \"sent-by-the-caller\"}}",
                "{\"detail\": {\"token\": \"sent-by-the-caller\", \"errors\": \"built-in\"}}"
            })
    void readsTheErrorInsideADetailObject(String body) {
        PermitApiException error = reply(403, body);
        assertEquals("built-in", error.detail());
        assertFalse(everythingIn(error).contains("sent-by-the-caller"));
    }

    @Test
    void readsTheNamedErrorsInsideADetailObject() {
        PermitApiException error =
                reply(
                        400,
                        """
                        {"detail": {"errors": {
                          "error-0": {"message": "Field required", "type": "missing",
                                      "location": ["conditions", "allOf", 0, "user.age"]},
                          "error-1": {"message": "bad Bearer canary-canary-canary",
                                      "type": "value_error", "location": ["conditions"],
                                      "input": "typed-by-the-caller"},
                          "error-2": null}}}
                        """);
        assertEquals(
                "conditions.allOf.0.user.age: Field required; conditions: bad Bearer [REDACTED]",
                error.detail());
        assertFalse(everythingIn(error).contains("typed-by-the-caller"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "<html>canary</html>",
                "canary",
                "null",
                "[\"canary\"]",
                "\"canary\"",
                "{\"message\": \"canary\"",
                "{message: 'canary'}",
                "{\"message\": {\"a\": \"canary\"}}",
                "{\"detail\": [null, 1, \"canary\", {\"loc\": \"canary\"}]}"
            })
    void doesNotShowABodyThatIsNotAnApiError(String body) {
        PermitApiException error = reply(500, body);
        assertNull(error.detail());
        assertEquals("get_user: status 500", error.getMessage());
    }

    @Test
    void survivesABodyWithDeepNesting() {
        String nested = "{\"x\": " + "[".repeat(100_000) + "]".repeat(100_000) + "}";
        assertNull(reply(500, nested).detail());
    }

    @Test
    void listsTheFieldsThatFailedValidation() {
        ValidationException error =
                assertInstanceOf(
                        ValidationException.class,
                        reply(
                                422,
                                """
                                {"detail": [
                                  {"loc": ["body", 0, "email"], "msg": "invalid",
                                   "type": "value_error", "input": "typed-by-the-caller"},
                                  {"msg": "too long"}]}
                                """));
        assertEquals("body.0.email: invalid; too long", error.detail());
        assertEquals(2, error.errors().size());
        ValidationException.FieldError first = error.errors().get(0);
        assertEquals("body.0.email", first.location());
        assertEquals("invalid", first.message());
        assertEquals("value_error", first.type());
        assertNull(error.errors().get(1).type());
        assertFalse(everythingIn(error).contains("typed-by-the-caller"));
    }

    @Test
    void listsTheReportsOfConditionsThatDoNotTypeCheck() {
        ValidationException error =
                assertInstanceOf(
                        ValidationException.class,
                        reply(
                                422,
                                """
                                {"message": "Fix each report.", "additional_info": {"reports": [
                                  {"code": "CEL_TYPE_ERROR", "message": "no matching overload",
                                   "reference": "subject.name", "surface": null,
                                   "source_span": {"start": 0, "end": 12}},
                                  {"code": "MIGRATION_UNPARSEABLE", "message": "bad parent",
                                   "reference": null}]}}
                                """));
        assertEquals(
                "Fix each report. subject.name: no matching overload; bad parent", error.detail());
        assertEquals(2, error.errors().size());
        assertEquals("subject.name", error.errors().get(0).location());
        assertEquals("CEL_TYPE_ERROR", error.errors().get(0).type());
        assertEquals("", error.errors().get(1).location());
    }

    @Test
    void limitsTheFieldsInTheMessage() {
        String field = "{\"loc\": [\"body\"], \"msg\": \"bad\"}";
        ValidationException error =
                (ValidationException)
                        reply(
                                422,
                                "{\"detail\": ["
                                        + String.join(",", Collections.nCopies(12, field))
                                        + "]}");
        assertEquals(12, error.errors().size());
        assertTrue(error.getMessage().endsWith("; and 2 more"), error.getMessage());
    }

    @Test
    void namesEveryFieldWhenTheyJustFit() {
        String field = "{\"loc\": [\"body\"], \"msg\": \"bad\"}";
        String body = "{\"detail\": [" + String.join(",", Collections.nCopies(10, field)) + "]}";
        String message = reply(422, body).getMessage();
        assertFalse(message.contains("more"), message);
    }

    @ParameterizedTest
    @CsvSource({
        "7, PT7S",
        "0, PT0S",
        "'Tue, 22 Dec 2026 10:01:00 GMT', PT1M",
        "'Tue, 22 Dec 2026 09:00:00 GMT', PT0S",
        "-1,",
        "1.5,",
        "soon,",
        "99999999999999999999,",
        "'',"
    })
    void readsRetryAfter(String header, Duration expected) {
        RateLimitedException error =
                (RateLimitedException) API.errorReply(ROUTE, 429, "", null, header);
        assertEquals(expected, error.retryAfter());
    }

    @Test
    void namesAnUnreachablePdpAndWhatToCheck() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        Endpoint endpoint = Endpoint.pdp("pdpUrl", "http://localhost:" + port, SECRET);
        HttpRequest request = endpoint.request(ROUTE, new Query(), "alice").GET().build();
        Throwable failure =
                HttpClient.newHttpClient()
                        .sendAsync(request, HttpResponse.BodyHandlers.ofString())
                        .handle((response, error) -> error)
                        .join();

        PermitConnectionException error = new Failures(endpoint, CLOCK).noReply(ROUTE, failure);

        String message = error.getMessage();
        assertTrue(
                message.startsWith(
                        "get_user: no reply from the PDP at http://localhost:"
                                + port
                                + " (ConnectException"),
                message);
        assertTrue(
                message.contains("Check that the PDP is running, and that the PDP URL is right"),
                message);
        assertTrue(message.contains("Inside a container"), message);
        assertFalse(message.contains("alice"), message);
        assertInstanceOf(ConnectException.class, error.getCause());
        assertNoKey(error);
    }

    @Test
    void namesAnUnreachableApi() {
        IOException failure = new IOException("Connection reset");
        PermitConnectionException error = API.noReply(ROUTE, new CompletionException(failure));
        assertEquals(
                "get_user: no reply from the Permit API at https://api.permit.io (IOException:"
                    + " Connection reset). Check the API URL, and that this machine can reach it",
                error.getMessage());
        assertSame(failure, error.getCause());
    }

    @Test
    void namesAnExecutorThatRefusesTheTask() {
        RejectedExecutionException failure = new RejectedExecutionException("Terminated");
        PermitConnectionException error = PDP.noReply(ROUTE, new CompletionException(failure));
        assertEquals(
                "get_user: no reply from the PDP at http://localhost:7766"
                    + " (RejectedExecutionException: Terminated). The executor of the HttpClient"
                    + " refused the task. Check that it is not shut down or full",
                error.getMessage());
        assertSame(failure, error.getCause());
    }

    @Test
    void timeoutIsAConnectionFailure() {
        PermitConnectionException error = PDP.timeout(ROUTE, Duration.ofMillis(1500));
        assertInstanceOf(PermitTimeoutException.class, error);
        assertTrue(
                error.getMessage()
                        .startsWith(
                                "get_user: no complete reply from the PDP at"
                                        + " http://localhost:7766 within 1500 ms. Check that"),
                error.getMessage());
    }

    @Test
    void saysThatThePdpMayUseAnotherKey() {
        String hint = "Check that the PDP runs with the same API key as this client";
        assertTrue(PDP.errorReply(ROUTE, 401, "", null, null).getMessage().endsWith(hint));
        assertTrue(PDP.errorReply(ROUTE, 403, "", null, null).getMessage().endsWith(hint));
        assertFalse(PDP.errorReply(ROUTE, 404, "", null, null).getMessage().contains(hint));
        assertFalse(reply(401, "").getMessage().contains(hint));
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void saysOnlyToCheckTheKeyForTheCloudPdp(int status) {
        String message = CLOUD_PDP.errorReply(ROUTE, status, "", null, null).getMessage();
        assertTrue(message.endsWith(". Check the API key"), message);
    }

    @Test
    void doesNotAskToCheckThatTheCloudPdpRuns() {
        PermitConnectionException noReply =
                CLOUD_PDP.noReply(ROUTE, new IOException("Connection reset"));
        assertEquals(
                "get_user: no reply from the PDP at https://cloudpdp.api.permit.io (IOException:"
                        + " Connection reset). Check that this machine can reach it",
                noReply.getMessage());
        assertEquals(
                "get_user: no complete reply from the PDP at https://cloudpdp.api.permit.io within"
                        + " 1500 ms. Check that this machine can reach it",
                CLOUD_PDP.timeout(ROUTE, Duration.ofMillis(1500)).getMessage());
    }

    @Test
    void asksToCheckAContainerUnderAnyOtherHost() {
        Failures container = new Failures(Endpoint.pdp("pdpUrl", "http://pdp:7000", SECRET), CLOCK);
        String refused = container.errorReply(ROUTE, 401, "", null, null).getMessage();
        assertTrue(
                refused.endsWith("Check that the PDP runs with the same API key as this client"),
                refused);
        String late = container.timeout(ROUTE, Duration.ofMillis(1500)).getMessage();
        assertTrue(
                late.endsWith("Check that the PDP is running, and that the PDP URL is right"),
                late);
    }

    /** One of each exception, made from input that holds the API key wherever a server can. */
    static Stream<PermitException> exceptionsFromHostileInput() {
        String fields = "{\"loc\": [\"K\"], \"msg\": \"K\", \"type\": \"K\", \"input\": \"K\"}";
        String details =
                "{\"id\": \"K\", \"title\": \"K\", \"error_code\": \"K\", \"message\": \"K\","
                        + " \"additional_info\": {\"K\": [\"K\", {\"a\": \"K\"}]}}";
        String validation = "{\"K\": \"K\", \"detail\": [" + fields + "]}";
        String named =
                "{\"detail\": {\"token\": \"K\", \"errors\": {\"error-K\": {\"message\": \"K\","
                        + " \"type\": \"K\", \"location\": [\"K\"]}}}}";
        Stream<PermitException> replies =
                Stream.of(302, 400, 401, 403, 404, 409, 422, 429, 500)
                        .flatMap(status ->
                                Stream.of(details, validation, named, "K")
                                        .map(body -> body.replace("K", "x " + KEY))
                                        .map(body ->
                                                PDP.errorReply(ROUTE, status, body, KEY, KEY)));
        IOException nested = new IOException("failed", new IOException("Bearer " + KEY));
        IOException suppressing = new IOException("failed");
        suppressing.addSuppressed(new IOException(KEY));
        Stream<PermitException> others =
                Stream.of(
                        PDP.noReply(ROUTE, new IOException("invalid header value: Bearer " + KEY)),
                        PDP.noReply(ROUTE, nested),
                        PDP.noReply(ROUTE, new CompletionException(suppressing)),
                        PDP.noReply(ROUTE, new ConnectException()),
                        PDP.timeout(ROUTE, Duration.ofSeconds(1)),
                        PDP.unexpectedReply(ROUTE, 200, KEY, "the decision is missing"));
        return Stream.concat(replies, others);
    }

    @ParameterizedTest
    @MethodSource("exceptionsFromHostileInput")
    void neverHoldsTheApiKey(PermitException error) throws Exception {
        assertNoKey(error);
        PermitException copy = roundTrip(error);
        assertSame(error.getClass(), copy.getClass());
        assertEquals(error.toString(), copy.toString());
        assertEquals(error.operation(), copy.operation());
    }

    @Test
    void serializationKeepsTheDetails() throws Exception {
        String body =
                "{\"id\": \"req-1\", \"error_code\": \"X\", \"detail\": [{\"loc\": [\"a\"],"
                        + " \"msg\": \"b\"}]}";
        ValidationException validation = (ValidationException) roundTrip(reply(422, body));
        assertEquals("req-1", validation.requestId());
        assertEquals("X", validation.code());
        assertEquals("a: b", validation.errors().get(0).toString());
        PermitException limited = roundTrip(API.errorReply(ROUTE, 429, "", null, "3"));
        assertEquals(Duration.ofSeconds(3), ((RateLimitedException) limited).retryAfter());
        UnexpectedResponseException unexpected =
                (UnexpectedResponseException)
                        roundTrip(PDP.unexpectedReply(ROUTE, 200, "req-2", "no decision"));
        assertEquals(200, unexpected.status());
        assertEquals("req-2", unexpected.requestId());
    }

    private static void assertNoKey(PermitException error) throws IOException {
        assertFalse(everythingIn(error).contains(KEY), () -> everythingIn(error));
        assertFalse(new String(bytes(error), StandardCharsets.ISO_8859_1).contains(KEY));
    }

    /** The stack trace prints the message of each cause and suppressed exception. */
    private static String everythingIn(PermitException error) {
        StringWriter text = new StringWriter();
        error.printStackTrace(new PrintWriter(text, true));
        List<Object> parts = new ArrayList<>(List.of(text, error.getMessage()));
        if (error instanceof PermitApiException api) {
            parts.add(api.code() + " " + api.detail() + " " + api.requestId());
            parts.add(String.valueOf(api.additionalInfo()));
        }
        if (error instanceof ValidationException validation) {
            for (ValidationException.FieldError field : validation.errors()) {
                parts.add(field.location() + " " + field.message() + " " + field.type());
            }
        }
        return parts.toString();
    }

    private static byte[] bytes(PermitException error) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ObjectOutputStream objects = new ObjectOutputStream(out)) {
            objects.writeObject(error);
        }
        return out.toByteArray();
    }

    private static PermitException roundTrip(PermitException error) throws Exception {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes(error)))) {
            return (PermitException) in.readObject();
        }
    }
}
