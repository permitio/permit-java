package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.json.ModelText;
import io.permit.tools.SdkClasses;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/** The text of options with a filter that can hold the name or the email address of a person. */
class ListOptionsTextTest {
    private static final String PERSON = "anna@example.com";
    private static final String PAGE = "page=ListOptions[page=1, perPage=null]";

    @Test
    void hidesTheSearchForUsers() {
        assertEquals(
                "UserListOptions["
                        + PAGE
                        + ", search=[REDACTED], searchOperator=null, role=admin,"
                        + " includeResourceInstanceRoles=false]",
                UserListOptions.builder().search(PERSON).role("admin").build().toString());
        assertEquals(
                "TenantUserListOptions["
                        + PAGE
                        + ", search=[REDACTED], role=admin, includeResourceInstanceRoles=false]",
                TenantUserListOptions.builder().search(PERSON).role("admin").build().toString());
        assertEquals(
                "UserInviteListOptions[" + PAGE + ", role=admin, tenant=acme, search=[REDACTED]]",
                UserInviteListOptions.builder()
                        .search(PERSON)
                        .role("admin")
                        .tenant("acme")
                        .build()
                        .toString());
    }

    @Test
    void hidesTheSearchForGroups() {
        assertEquals(
                "GroupListOptions[tenant=acme, resource=null, search=[REDACTED], " + PAGE + "]",
                GroupListOptions.builder().search(PERSON).tenant("acme").build().toString());
    }

    @Test
    void hidesTheUsersOfAuditLogs() {
        assertEquals(
                "AuditLogListOptions["
                        + PAGE
                        + ", pdpId=null, users=[REDACTED], decision=null, resources=[],"
                        + " tenant=acme, action=null, from=null, to=null, queryType=null]",
                AuditLogListOptions.builder()
                        .users(List.of(PERSON))
                        .tenant("acme")
                        .build()
                        .toString());
    }

    @Test
    void showsThatAFilterIsNotSet() {
        assertEquals(
                "GroupListOptions[tenant=null, resource=null, search=null, " + PAGE + "]",
                GroupListOptions.builder().build().toString());
    }

    /** A builder of each class of options. */
    static Stream<Object> builders() {
        return Stream.of(
                AccessRequestListOptions.builder(),
                ApiKeyListOptions.builder(),
                AuditLogListOptions.builder(),
                ConditionSetListOptions.builder(),
                ConditionSetRuleListOptions.builder(),
                ElementsAccessRequestListOptions.builder(),
                GroupListOptions.builder(),
                LocalRoleAssignmentListOptions.builder(),
                OperationApprovalListOptions.builder(),
                RelationshipTupleListOptions.builder(),
                ResourceActionGroupListOptions.builder(),
                ResourceActionListOptions.builder(),
                ResourceInstanceListOptions.builder(),
                ResourceListOptions.builder(),
                RoleAssignmentListOptions.builder(),
                RoleListOptions.builder(),
                TenantListOptions.builder(),
                TenantUserListOptions.builder(),
                UserInviteListOptions.builder(),
                UserListOptions.builder());
    }

    @Test
    void everyClassOfOptionsWithAFilterHasABuilderHere() throws Exception {
        Path client = SdkClasses.root().resolve("io/permit/client");
        Set<String> classes = new TreeSet<>();
        try (DirectoryStream<Path> files =
                Files.newDirectoryStream(client, "?*ListOptions.class")) {
            for (Path file : files) classes.add(file.getFileName().toString());
        }
        Set<String> tested = new TreeSet<>();
        builders()
                .map(builder -> builder.getClass().getDeclaringClass().getSimpleName() + ".class")
                .forEach(tested::add);
        assertEquals(classes, tested);
    }

    @ParameterizedTest
    @MethodSource("builders")
    void keepsTheTextOnOneLine(Object builder) throws Exception {
        String forged = "a\r\nb\u2028c\u001bd";
        int filters = 0;
        for (Method method : builder.getClass().getDeclaredMethods()) {
            if (method.getName().equals("attributeEquals")) {
                method.invoke(builder, forged, forged);
                filters++;
                continue;
            }
            if (!Modifier.isPublic(method.getModifiers()) || method.getParameterCount() != 1) {
                continue;
            }
            Class<?> type = method.getParameterTypes()[0];
            if (type == String.class) {
                method.invoke(builder, forged);
            } else if (Collection.class.isAssignableFrom(type)) {
                method.invoke(builder, List.of(forged));
            } else {
                continue;
            }
            filters++;
        }
        assertTrue(filters > 0, "no filter takes a text");
        String text = builder.getClass().getMethod("build").invoke(builder).toString();
        assertEquals(ModelText.oneLine(text), text);
        assertTrue(text.contains("a b c d") || text.contains("[REDACTED]"), text);
    }
}
