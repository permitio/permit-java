package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.model.ConditionSetRuleCreate;
import io.permit.client.model.ConditionSetRuleRead;
import io.permit.client.model.ConditionSetRuleRemove;

import org.junit.jupiter.api.Test;

import java.util.List;

class ConditionSetRulesServiceTest extends RoleServiceTestBase {
    private static final String RULE =
            "{\"key\": \"r\", \"user_set\": \"adults\", \"permission\": \"document:read\","
                    + " \"resource_set\": \"drafts\", "
                    + COMMON
                    + "}";
    private static final String RULES = "/v2/facts/p/e/set_rules";
    private static final String BODY =
            "{\"permission\":\"document:read\",\"resource_set\":\"drafts\",\"user_set\":\"adults\"}";
    private static final ConditionSetRuleCreate CREATE =
            ConditionSetRuleCreate.builder("adults", "document:read", "drafts").build();

    @Test
    void listsAPageOfRules() {
        server.then(reply(200, "[" + RULE + "]"));
        ConditionSetRuleListOptions options =
                ConditionSetRuleListOptions.builder()
                        .userSet("a b")
                        .permission("read")
                        .resourceSet("c&d")
                        .page(ListOptions.builder().page(2).perPage(2).build())
                        .build();
        assertEquals("adults", permit.conditionSetRules().list(options).items().get(0).userSet());
        assertSent(
                "GET "
                        + RULES
                        + "?user_set=a%20b&permission=read&resource_set=c%26d"
                        + "&page=2&per_page=2",
                "");
    }

    @Test
    void readsAllRules() {
        server.then(reply(200, "[" + RULE + "]"));
        ConditionSetRuleListOptions options =
                ConditionSetRuleListOptions.builder().userSet("adults").build();
        assertEquals(1, permit.conditionSetRules().all(options).stream().count());
        assertRequest(0, "GET " + RULES + "?user_set=adults&page=1&per_page=100", "");
        assertRequest(1, "GET " + RULES + "?user_set=adults&page=2&per_page=100", "");
    }

    @Test
    void createsARuleAndReturnsEveryRuleOfTheReply() {
        server.then(reply(200, "[" + RULE + ", " + RULE + "]"));
        List<ConditionSetRuleRead> rules = permit.conditionSetRules().create(CREATE);
        assertEquals(2, rules.size());
        assertEquals("drafts", rules.get(0).resourceSet());
        assertSent("POST " + RULES, BODY);
    }

    @Test
    void doesNotCreateARuleTwiceAfterAFailure() {
        server.then(reply(503, "{}"));
        assertThrows(ServerException.class, () -> permit.conditionSetRules().create(CREATE));
        assertSent("POST " + RULES, BODY);
    }

    @Test
    void deletesARule() {
        server.then(reply(204, ""));
        permit.conditionSetRules()
                .delete(
                        ConditionSetRuleRemove.builder("adults", "document:read", "drafts")
                                .build());
        assertSent("DELETE " + RULES, BODY);
    }
}
