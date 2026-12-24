package io.permit.client.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonIOException;
import com.google.gson.JsonParseException;
import com.sun.jdi.VMDisconnectedException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.ConnectException;
import java.util.Set;

class RedactionTest {
    private static final String KEY = "canary-canary-canary";
    private static final Secret SECRET = Secret.of("apiKey", KEY);
    private static final Redactor REDACTOR = new Redactor(SECRET);

    @Test
    void secretDoesNotPrint() {
        assertEquals("[REDACTED]", SECRET.toString());
        assertEquals("key=[REDACTED]", "key=" + SECRET);
        assertEquals(KEY, SECRET.reveal());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "canary key",
                "canary\n",
                "canary\u00e9",
                "canary\u0000",
                "canary\u007f"
            })
    void refusesAKeyThatAHeaderCannotHoldWithoutQuotingIt(String value) {
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> Secret.of("apiKey", value));
        assertTrue(error.getMessage().startsWith("apiKey "), error.getMessage());
        assertFalse(error.toString().contains("canary"), error.toString());
    }

    @ParameterizedTest
    @CsvSource({
        "bad key canary-canary-canary!, bad key [REDACTED]!",
        "another permit_key_AbC-1_2 here, another [REDACTED] here",
        "Authorization: Bearer abc.def then, Authorization: [REDACTED] then",
        "authorization=abc then, authorization=[REDACTED] then",
        "Authorization: Basic dXNlcjpwYXNz then, Authorization: [REDACTED] then",
        "{\"authorization\": [\"Basic dXNlcjpwYXNz\"]}, {\"authorization\": [\"[REDACTED]\"]}",
        "{'authorization': 'Basic dXNlcjpwYXNz'}, {'authorization': '[REDACTED]'}",
        "Authorization: Token abc.def then, Authorization: [REDACTED] then",
        "Authorization: canary-canary-canary-more then, Authorization: [REDACTED] then",
        "authorization=Api-Key abc then, authorization=[REDACTED] then",
        "the bearer token is not valid, the bearer [REDACTED] is not valid",
        "the token is not valid, the token is not valid",
        "basic access was denied, basic access was denied",
        "invalid header value Bearer abc then, invalid header value Bearer [REDACTED] then",
        "user alice was not found, user alice was not found"
    })
    void replacesCredentials(String text, String expected) {
        assertEquals(expected, REDACTOR.clean(text));
        assertEquals(expected, REDACTOR.clean(expected));
    }

    @Test
    void doesNotReplaceAPlaceholderKeyInsideOtherText() {
        Redactor redactor = new Redactor(Secret.of("apiKey", "test"));
        assertEquals("the latest contest", redactor.clean("the latest contest"));
    }

    @Test
    void replacesAKeyOfTheShortestLength() {
        Redactor redactor = new Redactor(Secret.of("apiKey", "8letters"));
        assertEquals("a [REDACTED] b", redactor.clean("a 8letters b"));
    }

    @Test
    void replacesASecretWithALineBreak() {
        Redactor redactor = REDACTOR.with(Set.of("pass\nword"));
        assertEquals("a [REDACTED] b", redactor.clean("a pass\nword b"));
        assertEquals("a [REDACTED] b", redactor.clean("a pass\\nword b"));
    }

    @Test
    void keepsSpacesWhenASecretIsAControlCharacter() {
        assertEquals("a b", REDACTOR.with(Set.of("\u0000")).clean("a b"));
    }

    @Test
    void keepsTextOnOneLine() {
        assertEquals("a b c", REDACTOR.clean("a\r\nb\u2028c\n"));
    }

    @Test
    void cutsLongTextAfterReplacingCredentials() {
        String cut = REDACTOR.clean("x".repeat(1010) + KEY + "y".repeat(100));
        assertEquals(1024, cut.length());
        assertFalse(cut.contains("canary"), cut);
        String emoji = REDACTOR.clean("x".repeat(1020) + "\ud83d\ude00".repeat(5));
        assertEquals("x".repeat(1020) + "...", emoji);
        String before = REDACTOR.clean("x".repeat(1020) + "\ud83d\ude00" + "y".repeat(10));
        assertEquals("x".repeat(1020) + "...", before);
    }

    @Test
    void keepsTextOfTheLongestLength() {
        assertEquals("x".repeat(1024), REDACTOR.clean("x".repeat(1024)));
    }

    @Test
    void keepsOnlyCausesThatHoldNoCredential() {
        assertTrue(REDACTOR.isSafeCause(new ConnectException("Connection refused")));
        assertTrue(REDACTOR.isSafeCause(new IOException(new ConnectException())));
        assertTrue(REDACTOR.isSafeCause(new VMDisconnectedException()));
        assertFalse(REDACTOR.isSafeCause(new IOException("Bearer " + KEY)));
        assertFalse(REDACTOR.isSafeCause(new IOException("x", new IOException(KEY))));
        IOException suppressing = new IOException("x");
        suppressing.addSuppressed(new IOException(KEY));
        assertFalse(REDACTOR.isSafeCause(suppressing));
        assertFalse(REDACTOR.isSafeCause(new IOException(new JsonIOException("not a JDK type"))));
        assertFalse(REDACTOR.isSafeCause(new JsonParseException("not a JDK type")));
    }

    @Test
    void acceptsACauseThatRefersToItself() {
        IOException first = new IOException("first");
        IOException second = new IOException("second", first);
        first.initCause(second);
        assertTrue(REDACTOR.isSafeCause(first));
    }
}
