package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.model.ConditionSetCreate;
import io.permit.client.model.ConditionSetUpdate;
import io.permit.client.model.EnvironmentCreate;
import io.permit.client.model.EnvironmentUpdate;
import io.permit.client.model.ProjectCreate;
import io.permit.client.model.ProjectUpdate;
import io.permit.client.model.ResourceCreate;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceInstanceUpdate;
import io.permit.client.model.ResourceRoleCreate;
import io.permit.client.model.ResourceRoleUpdate;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.RoleCreateBulk;
import io.permit.client.model.RoleUpdate;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.TenantUpdate;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserUpdate;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Which numbers a call sends if the API stores them. JsonValuesTest has more numbers. */
class StoredNumbersTest extends RoleServiceTestBase {
    private static final BigInteger GREATEST = new BigInteger("18446744073709551615");

    /** The calls that store values of any type, single and bulk. */
    enum Stored {
        USER((p, v) -> p.users().create(user(v))),
        SYNCED_USER((p, v) -> p.users().sync(user(v))),
        CHANGED_USER((p, v) -> p.users().update("k", UserUpdate.builder().attributes(v).build())),
        USERS((p, v) -> p.users().bulkCreate(List.of(user(Map.of()), user(v)))),
        REPLACED_USERS((p, v) -> p.users().bulkReplace(List.of(user(Map.of()), user(v)))),
        USER_OF_TENANT((p, v) -> p.tenants().addUser("t", user(v))),
        TENANT((p, v) -> p.tenants().create(tenant(v))),
        CHANGED_TENANT(
                (p, v) -> p.tenants().update("k", TenantUpdate.builder().attributes(v).build())),
        TENANTS((p, v) -> p.tenants().bulkCreate(List.of(tenant(Map.of()), tenant(v)))),
        INSTANCE((p, v) -> p.resourceInstances().create(instance(v))),
        CHANGED_INSTANCE((p, v) ->
                p.resourceInstances()
                        .update("r:k", ResourceInstanceUpdate.builder().attributes(v).build())),
        REPLACED_INSTANCES((p, v) ->
                p.resourceInstances().bulkReplace(List.of(instance(Map.of()), instance(v)))),
        ROLE((p, v) -> p.roles().create(RoleCreate.builder("k", "n").attributes(v).build())),
        CHANGED_ROLE((p, v) -> p.roles().update("k", RoleUpdate.builder().attributes(v).build())),
        REPLACED_ROLES((p, v) ->
                p.roles()
                        .bulkReplace(
                                List.of(RoleCreateBulk.builder("k", "n").attributes(v).build()))),
        RESOURCE_ROLE((p, v) ->
                p.resourceRoles()
                        .create("r", ResourceRoleCreate.builder("k", "n").attributes(v).build())),
        CHANGED_RESOURCE_ROLE((p, v) ->
                p.resourceRoles()
                        .update("r", "k", ResourceRoleUpdate.builder().attributes(v).build())),
        RESOURCE(
                "typeAttributes",
                (p, v) ->
                        p.resources()
                                .create(
                                        ResourceCreate.builder("k", "n", Map.of())
                                                .typeAttributes(v)
                                                .build())),
        CONDITION_SET(
                "conditions",
                (p, v) ->
                        p.conditionSets()
                                .create(
                                        ConditionSetCreate.builder("k", "n")
                                                .conditions(v)
                                                .build())),
        CHANGED_CONDITION_SET(
                "conditions",
                (p, v) ->
                        p.conditionSets()
                                .update("k", ConditionSetUpdate.builder().conditions(v).build())),
        PROJECT(
                "settings",
                (p, v) -> p.projects().create(ProjectCreate.builder("k", "n").settings(v).build())),
        CHANGED_PROJECT(
                "settings",
                (p, v) -> p.projects().update("k", ProjectUpdate.builder().settings(v).build())),
        ENVIRONMENT(
                "settings",
                (p, v) ->
                        p.environments()
                                .create(
                                        "p",
                                        EnvironmentCreate.builder("k", "n").settings(v).build())),
        CHANGED_ENVIRONMENT(
                "settings",
                (p, v) ->
                        p.environments()
                                .update("p", "k", EnvironmentUpdate.builder().settings(v).build()));

        final String field;
        final BiConsumer<Permit, Map<String, Object>> call;

        Stored(BiConsumer<Permit, Map<String, Object>> call) {
            this("attributes", call);
        }

        Stored(String field, BiConsumer<Permit, Map<String, Object>> call) {
            this.field = field;
            this.call = call;
        }

        private static UserCreate user(Map<String, Object> values) {
            return UserCreate.builder("k").attributes(values).build();
        }

        private static TenantCreate tenant(Map<String, Object> values) {
            return TenantCreate.builder("k", "n").attributes(values).build();
        }

        private static ResourceInstanceCreate instance(Map<String, Object> values) {
            return ResourceInstanceCreate.builder("k", "r", "t").attributes(values).build();
        }
    }

    private Permit viaPdp() {
        return Permit.builder()
                .apiKey("canary-canary-canary")
                .apiUrl(server.url())
                .pdpUrl(server.url())
                .scope("p", "e")
                .factsViaPdp(true)
                .build();
    }

    @ParameterizedTest
    @EnumSource
    void sendsTheLeastAndTheGreatest(Stored stored) {
        // The reply does not matter here, so each call gets one that it does not retry.
        server.then(reply(400, ""), reply(400, ""));
        Map<String, Object> values = Map.of("n", List.of(Long.MIN_VALUE, GREATEST, 1.5e19));
        assertThrows(PermitApiException.class, () -> stored.call.accept(permit, values));
        try (Permit proxied = viaPdp()) {
            assertThrows(PermitApiException.class, () -> stored.call.accept(proxied, values));
        }
        assertEquals(2, server.requests().size());
        String sent = "{\"n\":[-9223372036854775808,18446744073709551615,1.5E+19]}";
        for (var request : server.requests()) {
            assertTrue(request.body().contains(sent), request.body());
        }
    }

    @ParameterizedTest
    @EnumSource
    void sendsNothingBeyondTheLeastAndTheGreatest(Stored stored) {
        List<Number> numbers =
                List.of(
                        GREATEST.add(BigInteger.ONE),
                        BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.ONE),
                        1e20,
                        Double.MAX_VALUE);
        try (Permit proxied = viaPdp()) {
            for (Number number : numbers) {
                Map<String, Object> values = Map.of("n", List.of(Map.of("in", number)));
                for (Permit client : List.of(permit, proxied)) {
                    IllegalArgumentException error =
                            assertThrows(
                                    IllegalArgumentException.class,
                                    () -> stored.call.accept(client, values));
                    assertEquals(
                            stored.field
                                    + " holds a number outside -2^63 to 2^64-1. Send a larger"
                                    + " number as text.",
                            error.getMessage());
                }
            }
        }
        assertEquals(List.of(), server.requests());
    }
}
