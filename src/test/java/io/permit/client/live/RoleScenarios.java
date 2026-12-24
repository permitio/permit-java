package io.permit.client.live;

import static io.permit.client.live.LiveData.createResource;
import static io.permit.client.live.LiveData.createResourceRole;
import static io.permit.client.live.LiveData.createRole;
import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.ListOptions;
import io.permit.client.RoleListOptions;
import io.permit.client.model.DerivedRoleBlockEdit;
import io.permit.client.model.DerivedRoleRuleCreate;
import io.permit.client.model.DerivedRoleRuleDelete;
import io.permit.client.model.RelationCreate;
import io.permit.client.model.ResourceRoleCreate;
import io.permit.client.model.ResourceRoleRead;
import io.permit.client.model.ResourceRoleUpdate;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.RoleCreateBulk;
import io.permit.client.model.RoleDerivationSettings;
import io.permit.client.model.RoleRead;
import io.permit.client.model.RoleUpdate;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

class RoleScenarios {
    private static final ListOptions ONE_ON_A_PAGE = ListOptions.builder().perPage(1).build();

    @Test
    void roles() {
        createResource("role-doc", "read", "write", "share");
        var roles = LIVE.permit.roles();
        createRole("role-base", "role-doc:read");
        RoleRead child =
                roles.create(
                        RoleCreate.builder("role-child", "Child")
                                .extendedRoles(List.of("role-base"))
                                .attributes(Map.of("billable", true))
                                .build());
        assertEquals(LIVE.id, child.environmentId());
        assertEquals(child.id(), roles.get("role-child").id());
        assertEquals(List.of("role-base"), roles.get(child.id()).extendedRoles());

        var search = RoleListOptions.builder().search("role-child").build();
        assertEquals(List.of("role-child"), keys(roles.list(search).items()));
        var billable = RoleListOptions.builder().attributeEquals("billable", true).build();
        assertEquals(List.of("role-child"), keys(roles.list(billable).items()));
        List<String> all =
                keys(
                        roles.all(RoleListOptions.builder().page(ONE_ON_A_PAGE).build()).stream()
                                .toList());
        assertTrue(all.containsAll(List.of("role-base", "role-child")), all::toString);
        assertEquals(List.of("role-base"), keys(roles.ancestors("role-child")));
        assertEquals(List.of("role-child"), keys(roles.descendants("role-base")));

        RoleRead renamed = roles.update("role-child", RoleUpdate.builder().name("Kid").build());
        assertEquals("Kid", renamed.name());
        assertEquals(List.of("role-base"), renamed.extendedRoles());
        assertEquals(
                Set.of("role-doc:write", "role-doc:share"),
                Set.copyOf(
                        roles.assignPermissions(
                                        "role-child", List.of("role-doc:write", "role-doc:share"))
                                .permissions()));
        assertEquals(
                List.of("role-doc:share"),
                roles.removePermissions("role-child", List.of("role-doc:write")).permissions());

        var replaced =
                roles.bulkReplace(
                        List.of(
                                RoleCreateBulk.builder("role-child", "Child")
                                        .permissions(List.of("role-doc:read"))
                                        .build(),
                                RoleCreateBulk.builder("role-new", "New").build()));
        assertEquals(1, replaced.created().size(), replaced::toString);
        assertEquals(1, replaced.updated().size(), replaced::toString);
        assertEquals(List.of("role-doc:read"), roles.get("role-child").permissions());

        roles.delete("role-new");
        LIVE.awaitGone("role-new", () -> roles.get("role-new"));
    }

    @Test
    void resourceRoles() {
        String doc = "rrole-doc";
        createResource(doc, "read", "write", "share");
        createResourceRole(doc, "base", "read");
        var roles = LIVE.permit.resourceRoles();
        ResourceRoleRead child =
                roles.create(
                        doc,
                        ResourceRoleCreate.builder("child", "Child")
                                .extendedRoles(List.of("base"))
                                .build());
        assertEquals(child.id(), roles.get(doc, "child").id());
        assertEquals(
                Set.of("base", "child"),
                resourceKeys(roles.list(doc, ListOptions.builder().build()).items()));
        assertEquals(
                Set.of("base", "child"),
                resourceKeys(roles.all(doc, ONE_ON_A_PAGE).stream().toList()));
        assertEquals(Set.of("base"), resourceKeys(roles.ancestors(doc, "child")));
        assertEquals(Set.of("child"), resourceKeys(roles.descendants(doc, "base")));

        ResourceRoleRead kept =
                roles.update(
                        doc,
                        "child",
                        ResourceRoleUpdate.builder().permissions(List.of("write")).build());
        assertEquals(Set.of("write"), actions(kept));
        assertEquals(List.of("base"), kept.extendedRoles());
        ResourceRoleRead cleared =
                roles.update(
                        doc,
                        "child",
                        ResourceRoleUpdate.builder().extendedRoles(List.of()).build());
        assertEquals(List.of(), cleared.extendedRoles());
        assertEquals(
                Set.of("write", "share"),
                actions(roles.assignPermissions(doc, "child", List.of("share"))));
        assertEquals(
                Set.of("share"), actions(roles.removePermissions(doc, "child", List.of("write"))));

        roles.delete(doc, "child");
        LIVE.awaitGone("child", () -> roles.get(doc, "child"));
    }

    @Test
    void roleDerivation() {
        createResource("derive-folder", "read");
        createResource("derive-doc", "read");
        LIVE.permit
                .resourceRelations()
                .create(
                        "derive-doc",
                        RelationCreate.builder("parent", "Parent", "derive-folder").build());
        createResourceRole("derive-folder", "owner", "read");
        createResourceRole("derive-doc", "viewer", "read");
        var roles = LIVE.permit.resourceRoles();

        var rule =
                roles.createRoleDerivation(
                        "derive-doc",
                        "viewer",
                        DerivedRoleRuleCreate.builder("owner", "derive-folder", "parent").build());
        assertEquals("owner", rule.role());
        assertEquals("derive-folder", rule.onResource());
        assertEquals("parent", rule.linkedByRelation());
        LIVE.await("the derivation", RoleScenarios::derivations, count -> count == 1);

        for (boolean set : new boolean[] {true, false}) {
            var settings = RoleDerivationSettings.builder().noDirectRolesOnObject(set).build();
            assertEquals(
                    set,
                    roles.updateRoleDerivationConditions("derive-doc", "viewer", settings)
                            .noDirectRolesOnObject());
        }
        roles.deleteRoleDerivation(
                "derive-doc",
                "viewer",
                DerivedRoleRuleDelete.builder("owner", "derive-folder", "parent").build());
        LIVE.await("the end of the derivation", RoleScenarios::derivations, count -> count == 0);
    }

    @Test
    void roleDerivationSettings() {
        createResource("restrict-folder", "read");
        createResource("restrict-doc", "read");
        LIVE.permit
                .resourceRelations()
                .create(
                        "restrict-doc",
                        RelationCreate.builder("parent", "Parent", "restrict-folder").build());
        createResourceRole("restrict-folder", "owner", "read");
        createResourceRole("restrict-doc", "viewer", "read");
        createResourceRole("restrict-doc", "editor", "read");
        var roles = LIVE.permit.resourceRoles();
        var restricted = RoleDerivationSettings.builder().noDirectRolesOnObject(true).build();

        // This role has no derivation yet.
        assertTrue(
                roles.updateRoleDerivationConditions("restrict-doc", "viewer", restricted)
                        .noDirectRolesOnObject());

        // Adds a rule with settings.
        var rule =
                DerivedRoleRuleCreate.builder("owner", "restrict-folder", "parent")
                        .settings(restricted)
                        .build();
        var rules = DerivedRoleBlockEdit.builder().usersWithRole(List.of(rule)).build();
        roles.update(
                "restrict-doc", "editor", ResourceRoleUpdate.builder().grantedTo(rules).build());
        LIVE.await("the settings of the rule", RoleScenarios::isRestricted, set -> set);
    }

    private static boolean isRestricted() {
        var grantedTo = LIVE.permit.resourceRoles().get("restrict-doc", "editor").grantedTo();
        if (grantedTo == null || grantedTo.usersWithRole().size() != 1) return false;
        var settings = grantedTo.usersWithRole().get(0).settings();
        return settings != null && settings.noDirectRolesOnObject();
    }

    private static int derivations() {
        var grantedTo = LIVE.permit.resourceRoles().get("derive-doc", "viewer").grantedTo();
        return grantedTo == null ? 0 : grantedTo.usersWithRole().size();
    }

    /** The API gives a permission of a resource role as the action, or as resource:action. */
    private static Set<String> actions(ResourceRoleRead role) {
        assertFalse(role.permissions() == null, role::toString);
        return role.permissions().stream()
                .map(permission -> permission.substring(permission.indexOf(':') + 1))
                .collect(Collectors.toSet());
    }

    private static List<String> keys(List<RoleRead> roles) {
        return roles.stream().map(RoleRead::key).toList();
    }

    private static Set<String> resourceKeys(List<ResourceRoleRead> roles) {
        return roles.stream().map(ResourceRoleRead::key).collect(Collectors.toSet());
    }
}
