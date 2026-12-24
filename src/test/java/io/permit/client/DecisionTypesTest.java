package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.permit.client.internal.json.JsonInput;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

class DecisionTypesTest {
    private static final Map<String, Object> SECRET = Map.of("ssn", "canary");

    private static User user() {
        return User.of("john")
                .withFirstName("canary")
                .withLastName("canary")
                .withEmail("canary@example.com")
                .withAttributes(SECRET);
    }

    private static Resource resource() {
        return Resource.of("document", "budget")
                .inTenant("acme")
                .withAttributes(SECRET)
                .withContext(SECRET);
    }

    private static CheckRequest check() {
        return CheckRequest.of(user(), "read", resource()).withContext(SECRET);
    }

    private static UserPermissionsQuery query() {
        return UserPermissionsQuery.of(user())
                .withTenants(List.of("acme"))
                .withResources(List.of("document:budget"))
                .withResourceTypes(List.of("document"))
                .withContext(SECRET);
    }

    private static ObjectPermissions permissions() {
        return JsonInput.parse(
                """
                {"tenant":{"key":"acme","attributes":{"ssn":"canary"}},
                 "resource":{"type":"document","key":"budget","attributes":{"ssn":"canary"}},
                 "permissions":["document:read"],"roles":["viewer"]}\
                """,
                ObjectPermissions::new);
    }

    private static void check(String text, Supplier<Object> create) {
        Object value = create.get();
        assertEquals(value, create.get());
        assertEquals(value.hashCode(), create.get().hashCode());
        assertNotEquals(value, "other");
        assertEquals(text, value.toString());
        assertFalse(value.toString().contains("canary"));
    }

    @Test
    void comparesByValueAndPrintsOnlyKeys() {
        String user = "User{key=john}";
        String resource = "Resource{type=document, key=budget, tenant=acme}";
        check(user, DecisionTypesTest::user);
        check(resource, DecisionTypesTest::resource);
        check(
                "CheckRequest{user=" + user + ", action=read, resource=" + resource + "}",
                DecisionTypesTest::check);
        check(
                "UserPermissionsQuery{user="
                        + user
                        + ", tenants=[acme], resources=[document:budget],"
                        + " resourceTypes=[document]}",
                DecisionTypesTest::query);
        check(
                "ObjectPermissions{tenant=TenantDetails{key=acme},"
                        + " resource=ResourceDetails{type=document, key=budget},"
                        + " permissions=[document:read], roles=[viewer]}",
                DecisionTypesTest::permissions);
    }

    private static AuthZenEvaluation evaluation() {
        return AuthZenEvaluation.of(
                        AuthZenSubject.of("user", "john").withProperties(SECRET),
                        "read",
                        AuthZenResource.of("document", "budget")
                                .inTenant("acme")
                                .withProperties(SECRET))
                .withContext(SECRET);
    }

    @Test
    void comparesAuthZenTypesByValueAndPrintsOnlyKeys() {
        String subject = "AuthZenSubject{type=user, id=john}";
        String resource = "AuthZenResource{type=document, id=budget, tenant=acme}";
        check(subject, () -> evaluation().subject());
        check(resource, () -> evaluation().resource());
        check(
                "AuthZenEvaluation{subject="
                        + subject
                        + ", action=read, resource="
                        + resource
                        + "}",
                DecisionTypesTest::evaluation);
        check(
                "AuthZenDecision{decision=true}",
                () ->
                        JsonInput.parse(
                                "{\"decision\":true,\"context\":{\"ssn\":\"canary\"}}",
                                AuthZenDecision::new));
        assertEquals("read", evaluation().action());
        assertEquals(SECRET, evaluation().context());
        assertEquals(SECRET, evaluation().subject().properties());
        assertEquals("user", evaluation().subject().type());
        assertEquals("john", evaluation().subject().id());
        assertEquals("document", evaluation().resource().type());
        assertEquals("budget", evaluation().resource().id());
        assertEquals("acme", evaluation().resource().tenant());
        assertEquals(SECRET, evaluation().resource().properties());
    }

    @Test
    void comparesPdpDataByValue() {
        String fields = "\"user\":\"john\",\"tenant\":\"acme\",\"role\":\"editor\"";
        String assignment =
                "AuthorizedUserAssignment{user=john, tenant=acme, resource=__tenant:acme,"
                        + " role=editor}";
        check(
                "AuthorizedUsers{resource=document:*, tenant=acme, users={john=["
                        + assignment
                        + "]}}",
                () ->
                        JsonInput.parse(
                                "{\"resource\":\"document:*\",\"tenant\":\"acme\",\"users\":"
                                        + "{\"john\":[{\"resource\":\"__tenant:acme\","
                                        + fields
                                        + "}]}}",
                                AuthorizedUsers::new));
        check(
                "LocalRoleAssignment{user=john, role=editor, tenant=acme}",
                () -> JsonInput.parse("{" + fields + "}", LocalRoleAssignment::new));
    }

    private static AuthorizedUsers authorized(String tenant, String role, String added) {
        String assignment =
                "{\"user\":\"john\",\"tenant\":\"acme\",\"resource\":\"__tenant:acme\","
                        + "\"role\":\""
                        + role
                        + "\"}";
        return JsonInput.parse(
                "{"
                        + added
                        + "\"resource\":\"document:*\",\"tenant\":\""
                        + tenant
                        + "\",\"users\":{\"john\":["
                        + assignment
                        + "]}}",
                AuthorizedUsers::new);
    }

    @Test
    void differsIfAnyPartOfTheAuthorizedUsersDiffers() {
        AuthorizedUsers users = authorized("acme", "editor", "");
        assertEquals(users, authorized("acme", "editor", "\"added\":[1],"));
        assertNotEquals(users, authorized("other", "editor", ""));
        assertNotEquals(users, authorized("acme", "viewer", ""));
        assertNotEquals(
                users.users().get("john").get(0),
                authorized("acme", "viewer", "").users().get("john").get(0));
    }

    @Test
    void differsIfAnyPartOfAnAuthZenTypeDiffers() {
        AuthZenEvaluation evaluation = evaluation();
        assertNotEquals(evaluation, evaluation.withContext(Map.of()));
        assertNotEquals(evaluation.subject(), AuthZenSubject.of("user", "jane"));
        assertNotEquals(evaluation.resource(), AuthZenResource.of("document", "other"));
        assertNotEquals(evaluation.resource(), evaluation.resource().inTenant("other"));
        assertNotEquals(
                JsonInput.parse("{\"decision\":true}", AuthZenDecision::new),
                JsonInput.parse("{\"decision\":false}", AuthZenDecision::new));
    }

    @Test
    void returnsWhatWasSet() {
        User user = user();
        assertEquals("john", user.key());
        assertEquals("canary", user.firstName());
        assertEquals("canary", user.lastName());
        assertEquals("canary@example.com", user.email());
        assertEquals(SECRET, user.attributes());
        Resource resource = resource();
        assertEquals("document", resource.type());
        assertEquals("budget", resource.key());
        assertEquals("acme", resource.tenant());
        assertEquals(SECRET, resource.attributes());
        assertEquals(SECRET, resource.context());
        CheckRequest check = check();
        assertEquals(user, check.user());
        assertEquals("read", check.action());
        assertEquals(resource, check.resource());
        assertEquals(SECRET, check.context());
        UserPermissionsQuery query = query();
        assertEquals(user, query.user());
        assertEquals(List.of("acme"), query.tenants());
        assertEquals(List.of("document:budget"), query.resources());
        assertEquals(List.of("document"), query.resourceTypes());
        assertEquals(SECRET, query.context());
    }

    private static ObjectPermissions permissions(String tenant, String resource) {
        return JsonInput.parse(
                "{\"tenant\":"
                        + tenant
                        + ",\"resource\":"
                        + resource
                        + ",\"permissions\":[],\"roles\":[]}",
                ObjectPermissions::new);
    }

    @Test
    void differsIfAnyPartDiffers() {
        assertNotEquals(user(), User.of("jane"));
        assertNotEquals(user(), user().withEmail("other@example.com"));
        assertNotEquals(resource(), resource().inTenant("other"));
        assertNotEquals(check(), check().withContext(Map.of()));
        assertNotEquals(query(), query().withTenants(List.of("other")));
        String tenant = "{\"key\":\"acme\"}";
        String resource = "{\"type\":\"document\",\"key\":\"budget\"}";
        ObjectPermissions permissions = permissions(tenant, resource);
        ObjectPermissions otherTenant = permissions("{\"key\":\"other\"}", resource);
        ObjectPermissions otherResource =
                permissions(tenant, "{\"type\":\"folder\",\"key\":\"budget\"}");
        assertNotEquals(permissions, otherTenant);
        assertNotEquals(permissions, otherResource);
        assertNotEquals(permissions.tenant(), otherTenant.tenant());
        assertNotEquals(permissions.resource(), otherResource.resource());
    }

    @Test
    void ignoresAMemberOfThePdpDataThatItDoesNotKnow() {
        String added = "\"added\":{\"a\":[1]},";
        ObjectPermissions permissions =
                permissions(
                        "{" + added + "\"key\":\"acme\"}",
                        "{" + added + "\"type\":\"document\",\"key\":\"budget\"}");
        assertEquals("acme", permissions.tenant().key());
        assertEquals("budget", permissions.resource().key());
    }

    @Test
    void doesNotChangeWithItsInput() {
        Map<String, Object> attributes = new HashMap<>(Map.of("level", 1));
        User user = User.of("john").withAttributes(attributes);
        attributes.put("level", 2);
        assertEquals(Map.of("level", 1L), user.attributes());
        assertEquals(Map.of("level", 3L), user.withAttribute("level", 3).attributes());
        assertEquals(Map.of("level", 1L), user.attributes());
        assertThrows(UnsupportedOperationException.class, () -> user.attributes().clear());
    }

    @Test
    void refusesValueWithoutJsonForm() {
        assertThrows(
                IllegalArgumentException.class,
                () -> User.of("john").withAttribute("since", new Object()));
    }

    @Test
    void aReplyCannotAddALineToALog() {
        String json = "{\"key\":\"a\\r\\nERROR b\\u2028c\\u001b[31m\",\"attributes\":{}}";
        assertEquals(
                "TenantDetails{key=a ERROR b c [31m}",
                JsonInput.parse(json, TenantDetails::new).toString());
    }
}
