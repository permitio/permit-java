package io.permit.specs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class SpecNormalizerTest {
    private static String normalize(String json) {
        return SpecNormalizer.normalize(Json.parse(json));
    }

    @Test
    void sortsKeysAndKeepsNumbersTextAndArrayOrder() {
        assertEquals(
                """
                {
                  "a": 0.0,
                  "b": {
                    "x": null,
                    "y": "<é>"
                  },
                  "c": [
                    2,
                    1
                  ]
                }
                """,
                normalize("{\"c\":[2,1],\"b\":{\"y\":\"<\\u00e9>\",\"x\":null},\"a\":0.0}"));
    }

    @Test
    void ignoresExamplesThatChangeWithEachServer() {
        String spec = "{\"schemas\":{\"User\":{\"type\":\"object\",\"example\":{\"id\":\"%s\"}}}}";
        assertEquals(normalize(spec.formatted("1")), normalize(spec.formatted("2")));
        String media = "{\"content\":{\"application/json\":{\"examples\":{\"a\":\"%s\"}}}}";
        assertEquals(normalize(media.formatted("1")), normalize(media.formatted("2")));
    }

    @Test
    void keepsPropertiesAndValuesNamedExample() {
        for (String spec :
                new String[] {
                    "{\"properties\":{\"example\":{\"type\":\"%s\"}}}",
                    "{\"default\":{\"example\":\"%s\"}}",
                    "{\"enum\":[{\"example\":\"%s\"}]}"
                }) {
            assertNotEquals(normalize(spec.formatted("a")), normalize(spec.formatted("b")));
        }
    }

    @Test
    void keepsDescriptions() {
        assertNotEquals(normalize("{\"description\":\"a\"}"), normalize("{\"description\":\"b\"}"));
    }
}
