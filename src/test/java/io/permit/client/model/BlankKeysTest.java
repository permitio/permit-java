package io.permit.client.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Named.named;

import io.permit.client.internal.json.JsonOutput;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.function.Consumer;
import java.util.stream.Stream;

/** The tenant and the resource instance of each model that gives or takes a role. */
class BlankKeysTest {
    private static final UserInviteStatus PENDING = UserInviteStatus.PENDING;

    static Stream<Named<Consumer<String>>> tenants() {
        return Stream.of(
                named(
                        "RoleAssignmentCreate",
                        key -> RoleAssignmentCreate.builder("r", "u").tenant(key)),
                named("RoleAssignmentRemove", key -> RoleAssignmentRemove.builder("r", "u", key)),
                named("UserRoleCreate", key -> UserRoleCreate.builder("r").tenant(key)),
                named("UserRoleRemove", key -> UserRoleRemove.builder("r", key)));
    }

    static Stream<Named<Consumer<String>>> resourceInstances() {
        return Stream.of(
                named("GroupAddRole", key -> GroupAddRole.builder("r", key, "doc", "t")),
                named(
                        "RoleAssignmentCreate",
                        key -> RoleAssignmentCreate.builder("r", "u").resourceInstance(key)),
                named(
                        "RoleAssignmentRemove",
                        key -> RoleAssignmentRemove.builder("r", "u", "t").resourceInstance(key)),
                named("UserRoleCreate", key -> UserRoleCreate.builder("r").resourceInstance(key)),
                named(
                        "UserRoleRemove",
                        key -> UserRoleRemove.builder("r", "t").resourceInstance(key)));
    }

    static Stream<Named<Consumer<String>>> tenantIds() {
        return Stream.of(
                named("UserInviteCreate", key -> UserInviteCreate.builder("e", "r", key, PENDING)),
                named("UserInviteUpdate", key -> UserInviteUpdate.builder("e", "r", key, PENDING)));
    }

    static Stream<Named<Consumer<String>>> resourceInstanceIds() {
        return Stream.of(
                named(
                        "UserInviteCreate",
                        key ->
                                UserInviteCreate.builder("e", "r", "t", PENDING)
                                        .resourceInstanceId(key)),
                named(
                        "UserInviteUpdate",
                        key ->
                                UserInviteUpdate.builder("e", "r", "t", PENDING)
                                        .resourceInstanceId(key)));
    }

    private static void assertRefusesBlank(String name, Consumer<String> set) {
        for (String blank : new String[] {"", " ", "\t\n"}) {
            String message =
                    assertThrows(IllegalArgumentException.class, () -> set.accept(blank))
                            .getMessage();
            assertEquals(name + " is blank", message);
        }
        assertThrows(NullPointerException.class, () -> set.accept(null));
        set.accept("acme");
    }

    @ParameterizedTest
    @MethodSource("tenants")
    void refusesABlankTenant(Consumer<String> set) {
        assertRefusesBlank("tenant", set);
    }

    /** The API does not use this tenant. */
    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void theTenantOfAGroupRoleCanBeBlank(String tenant) {
        GroupAddRole role = GroupAddRole.builder("r", "i", "doc", tenant).build();
        assertEquals(
                "{\"resource\":\"doc\",\"resource_instance\":\"i\",\"role\":\"r\",\"tenant\":\""
                        + tenant
                        + "\"}",
                JsonOutput.write(role, GroupAddRole::write));
    }

    @ParameterizedTest
    @MethodSource("resourceInstances")
    void refusesABlankResourceInstance(Consumer<String> set) {
        assertRefusesBlank("resourceInstance", set);
    }

    @ParameterizedTest
    @MethodSource("tenantIds")
    void refusesTheBlankTenantOfAnInvite(Consumer<String> set) {
        assertRefusesBlank("tenantId", set);
    }

    @ParameterizedTest
    @MethodSource("resourceInstanceIds")
    void refusesTheBlankResourceInstanceOfAnInvite(Consumer<String> set) {
        assertRefusesBlank("resourceInstanceId", set);
    }
}
