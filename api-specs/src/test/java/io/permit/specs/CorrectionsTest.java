package io.permit.specs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

class CorrectionsTest {
    private final JsonObject spec =
            Json.parse("{\"tags\":[\"a\",\"b\",\"b\"],\"paths\":{\"/v2/x\":{\"get\":1}}}");

    private List<String> apply(String change) {
        return applyAll(correction("api", change));
    }

    private List<String> applyAll(String corrections) {
        JsonObject document = Json.parse("{\"corrections\":[" + corrections + "]}");
        return Corrections.apply(document, Map.of("api", spec));
    }

    private static String correction(String specName, String change) {
        return "{\"id\":\"c\",\"spec\":\""
                + specName
                + "\",\"ticket\":\"PER-1\",\"reason\":\"r\",\"changes\":["
                + change
                + "]}";
    }

    @Test
    void replacesRemovesAndAdds() {
        assertEquals(
                List.of(),
                apply(
                        "{\"path\":\"/paths/~1v2~1x/get\",\"expect\":1,\"value\":2},"
                                + "{\"path\":\"/tags/2\",\"expect\":\"b\"},"
                                + "{\"path\":\"/paths/~1y\",\"value\":{}}"));
        assertEquals(
                Json.parse("{\"tags\":[\"a\",\"b\"],\"paths\":{\"/v2/x\":{\"get\":2},\"/y\":{}}}"),
                spec);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"path\":\"/paths/~1v2~1x/get\",\"expect\":7,\"value\":2}",
                "{\"path\":\"/paths/~1v2~1x/put\",\"expect\":1}",
                "{\"path\":\"/tags/3\",\"expect\":\"b\"}",
                "{\"path\":\"/paths/~1v2~1x\",\"value\":{}}"
            })
    void reportsAChangeThatUpstreamMadeAndLeavesTheSpecAlone(String change) {
        JsonObject before = spec.deepCopy();
        List<String> problems = apply(change);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("Correction c: is stale."), problems.get(0));
        assertEquals(before, spec);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"path\":\"/paths/~1v2~1x/get\"}",
                "{\"value\":1}",
                "{\"path\":\"/a\",\"value\":1,\"replace\":true}",
                "{\"path\":\"/missing/a\",\"value\":1}"
            })
    void reportsAMalformedChange(String change) {
        assertEquals(1, apply(change).size());
    }

    @ParameterizedTest
    @CsvSource({"\"PER-1\",\"none\"", "\"r\",\" \"", "\"changes\",\"change\"", "\"api\",\"apis\""})
    void needsATicketAReasonTheExactKeysAndAKnownSpec(String text, String replacement) {
        String valid = correction("api", "{\"path\":\"/new\",\"value\":1}");
        assertEquals(1, applyAll(valid.replace(text, replacement)).size());
    }

    @Test
    void reportsARepeatedId() {
        String first = correction("api", "{\"path\":\"/n1\",\"value\":1}");
        String second = correction("api", "{\"path\":\"/n2\",\"value\":1}");
        assertEquals(List.of("Correction c is listed twice."), applyAll(first + "," + second));
    }
}
