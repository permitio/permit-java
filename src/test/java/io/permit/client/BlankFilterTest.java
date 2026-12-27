package io.permit.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.List;

/** Every filter of a list refuses a blank text, apart from the exceptions below. */
class BlankFilterTest {
    private static final List<String> BLANKS = List.of("", " ", "\t\n");

    /** Values of a filter that hold a blank text, or none if the method does not set a filter. */
    private static List<Object> values(Class<?> type, String blank) throws Exception {
        if (type == String.class) return List.of(blank);
        if (Collection.class.isAssignableFrom(type)) {
            return List.of(List.of(blank), List.of("a", blank));
        }
        if (type.getPackageName().equals("io.permit.client.model")) {
            return List.of(type.getMethod("of", String.class).invoke(null, blank));
        }
        return List.of();
    }

    /** An empty role stands for the users without a role. An empty search does not filter. */
    private static boolean canBeEmpty(Method method) {
        Class<?> options = method.getDeclaringClass().getDeclaringClass();
        return switch (method.getName()) {
            case "role" ->
                    options == UserListOptions.class || options == TenantUserListOptions.class;
            case "search" -> options == UserListOptions.class;
            default -> false;
        };
    }

    private static String text(Object builder) throws Exception {
        return builder.getClass().getMethod("build").invoke(builder).toString();
    }

    @ParameterizedTest
    @MethodSource("io.permit.client.ListOptionsTextTest#builders")
    void everyFilterRefusesABlankText(Object builder) throws Exception {
        String unset = text(builder);
        for (Method method : builder.getClass().getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers())
                    || method.getParameterCount() != 1
                    || canBeEmpty(method)) {
                continue;
            }
            for (String blank : BLANKS) {
                for (Object value : values(method.getParameterTypes()[0], blank)) {
                    Throwable refused =
                            assertThrows(
                                            InvocationTargetException.class,
                                            () -> method.invoke(builder, value),
                                            method::toString)
                                    .getCause();
                    assertInstanceOf(IllegalArgumentException.class, refused);
                    assertTrue(refused.getMessage().endsWith(" is blank"), refused::getMessage);
                }
            }
        }
        assertEquals(unset, text(builder));
    }

    @Test
    void anEmptyRoleListsTheUsersWithoutARole() {
        assertEquals("", UserListOptions.builder().role("").build().role());
        assertEquals("", TenantUserListOptions.builder().role("").build().role());
    }

    @Test
    void anEmptySearchListsAllUsers() {
        assertEquals("", UserListOptions.builder().search("").build().search());
    }

    @Test
    void anAttributeCanBeAnEmptyText() {
        assertEquals(
                "",
                TenantListOptions.builder().attributeEquals("k", "").build().attributes().get("k"));
    }
}
