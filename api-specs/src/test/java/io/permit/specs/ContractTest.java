package io.permit.specs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonObject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ContractTest {
    private static final JsonObject SPEC =
            Json.parse(
                    """
                    {"components": {"schemas": {
                      "User": {"type": "object", "properties": {"data": {}}},
                      "Users": {"type": "array", "items": {"$ref": "#/components/schemas/User"}},
                      "UserPage": {"type": "object",
                        "properties": {"data": {}, "total_count": {}, "page_count": {}}}
                    }}}
                    """);

    private static Contract contract(String... definitions) {
        Contract contract = new Contract();
        for (String definition : definitions) {
            contract.add(Json.parse(definition), SPEC);
        }
        return contract;
    }

    private static String reply(String status, String schema) {
        return "\"%s\": {\"content\": {\"application/json\": {\"schema\": %s}}}"
                .formatted(status, schema.replace("#", "#/components/schemas/"));
    }

    private static String replies(String... replies) {
        return "{\"responses\": {" + String.join(",", replies) + "}}";
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '\0',
            value = {
                "{\"$ref\": \"#User\"} | one",
                "{\"type\": \"object\", \"additionalProperties\": {\"$ref\": \"#User\"}} | one",
                "{\"type\": \"array\", \"items\": {\"$ref\": \"#User\"}} | list",
                "{\"$ref\": \"#Users\"} | list",
                "{\"$ref\": \"#UserPage\"} | page",
                "{\"type\": \"object\", \"properties\": {\"data\": {}, \"total_count\": {}}} | one",
                "{\"anyOf\": [{\"type\": \"array\"}, {\"$ref\": \"#UserPage\"}]} | page",
                "{\"anyOf\": [{\"$ref\": \"#User\"}, {\"type\": \"array\"}]} | list or one",
                "{\"anyOf\": [{\"$ref\": \"#User\"}, {\"type\": \"null\"}]} | null or one"
            })
    void namesTheFormOfAReply(String schema, String expected) {
        assertEquals(expected, contract(replies(reply("200", schema))).reply());
    }

    @Test
    void aReplyWithoutContentIsNone() {
        assertEquals("none", contract("{\"responses\": {\"204\": {}}}").reply());
    }

    @Test
    void aCallCannotCountOnAValueThatOnlySomeRepliesHave() {
        String one = reply("200", "{\"$ref\": \"#User\"}");
        assertEquals("none", contract(replies(one, "\"204\": {}")).reply());
    }

    @Test
    void saysNothingAboutAReplyThatTheSpecLeavesOpen() {
        assertNull(contract(replies(reply("200", "{\"title\": \"Any\"}"))).reply());
        assertNull(contract("{\"operationId\": \"unlisted\"}").reply());
    }

    @Test
    void ignoresAnErrorReply() {
        String one = reply("200", "{\"$ref\": \"#User\"}");
        assertEquals("one", contract(replies(one, "\"401\": {}")).reply());
    }

    @Test
    void listsTheRequiredParametersThatThePathDoesNotShow() {
        String definition =
                """
                {"parameters": [
                  {"in": "query", "name": "tenant", "required": true},
                  {"in": "header", "name": "X-Request-ID", "required": true},
                  {"in": "path", "name": "user_id", "required": true},
                  {"in": "query", "name": "page", "required": false},
                  {"in": "query", "name": "per_page"}
                ]}
                """;
        assertEquals("header X-Request-ID, query tenant", contract(definition).requires());
        assertNull(contract("{}").requires());
    }

    @Test
    void joinsWhatTwoServersSay() {
        String unlisted = "{\"operationId\": \"unlisted\"}";
        String one = replies(reply("200", "{\"$ref\": \"#User\"}"));
        String list = replies(reply("200", "{\"$ref\": \"#Users\"}"));
        assertEquals("one", contract(unlisted, one).reply());
        assertEquals("list or one", contract(one, list).reply());
    }
}
