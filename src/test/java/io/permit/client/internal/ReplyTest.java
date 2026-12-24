package io.permit.client.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

class ReplyTest {
    private static Reply replyWith(int status) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes("body-text".getBytes(StandardCharsets.UTF_8));
        return new Reply(status, new LimitedBody(bytes, false), null, null);
    }

    @Test
    void isASuccessFrom200To299() {
        assertFalse(replyWith(199).isSuccess());
        assertTrue(replyWith(200).isSuccess());
        assertTrue(replyWith(299).isSuccess());
        assertFalse(replyWith(300).isSuccess());
    }

    @Test
    void printsTheStatusAndNotTheBody() {
        assertEquals("status 200, 9 bytes", replyWith(200).toString());
    }

    /** Reads a decision as the enforcement code must: exactly one real boolean named allow. */
    private static boolean allow(JsonInput in) {
        Boolean allow = null;
        in.beginObject("Decision");
        while (in.hasNext()) {
            if (in.nextName().equals("allow")) {
                allow = in.bool();
            } else {
                in.skip();
            }
        }
        boolean decision = in.required("allow", allow);
        in.endObject();
        return decision;
    }

    private static boolean decide(byte[] body) {
        var bytes = new ByteArrayOutputStream();
        bytes.writeBytes(body);
        return new Reply(200, new LimitedBody(bytes, false), null, null).read(ReplyTest::allow);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "{\"allow\":true}|true",
                "{\"allow\":false}|false",
                " {\"debug\":{\"allow\":true},\"allow\":false} |false"
            })
    void readsBoolean(String body, boolean expected) {
        assertEquals(expected, decide(body.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                " ",
                "{}",
                "null",
                "true",
                "[]",
                "[{\"allow\":true}]",
                "{\"allow\":null}",
                "{\"allow\":\"true\"}",
                "{\"allow\":1}",
                "{\"allow\":True}",
                "{\"allow\":TRUE}",
                "{\"Allow\":true}",
                "{\"allow\":true,\"allow\":true}",
                "{\"allow\":false,\"allow\":true}",
                "{\"allow\":false,\"\\u0061llow\":true}",
                "{\"x\":1,\"allow\":true,\"x\":2}",
                "{\"allow\":true",
                "{\"allow\":true}}",
                "{\"allow\":true} {}",
                "{\"allow\":true} x",
                "{allow:true}",
                "{'allow':true}",
                "{\"allow\"=true}",
                "{\"allow\":true;}",
                "{\"allow\":true,}",
                "/* c */{\"allow\":true}",
                ")]}'\n{\"allow\":true}",
                "<html>secret-canary</html>"
            })
    void refusesAnythingElse(String body) {
        JsonFormatException failure =
                assertThrows(
                        JsonFormatException.class,
                        () -> decide(body.getBytes(StandardCharsets.UTF_8)));
        assertFalse(failure.getMessage().contains("canary"));
    }

    @Test
    void refusesInvalidUtf8() {
        byte[] body = "{\"allow\":true,\"x\":\"?\"}".getBytes(StandardCharsets.UTF_8);
        body[body.length - 3] = (byte) 0xff;
        assertEquals(
                "the body is not valid UTF-8",
                assertThrows(JsonFormatException.class, () -> decide(body)).getMessage());
        assertThrows(
                JsonFormatException.class,
                () -> decide("{\"allow\":true}".getBytes(StandardCharsets.UTF_16)));
    }

    @Test
    void refusesDeepNesting() {
        String body = "{\"x\":" + "[".repeat(100_000) + "]".repeat(100_000) + "}";
        assertThrows(
                JsonFormatException.class, () -> decide(body.getBytes(StandardCharsets.UTF_8)));
    }
}
