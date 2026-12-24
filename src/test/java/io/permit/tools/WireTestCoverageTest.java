package io.permit.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.permit.client.AuthorizedUsers;
import io.permit.client.Page;
import io.permit.client.Permit;
import io.permit.client.Scope;
import io.permit.client.internal.StubServer;

import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Every public instance method that can send a request has a wire test, which is a test class that
 * uses {@link StubServer} and calls the method. Every covered row of the registry names such a
 * method.
 *
 * <p>The check reads the compiled tests, so it sees that a test calls a method, not what the test
 * asserts about it.
 */
class WireTestCoverageTest {
    private static final String STUB = StubServer.class.getName().replace('.', '/');
    private static final Set<Class<?>> VALUES =
            Set.of(AuthorizedUsers.class, Page.class, Scope.class);

    private static Path codeOf(Class<?> type) throws URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    /**
     * The client, and each class of its package that a public method of it returns. Every service
     * is one of these, whatever it holds to send with.
     */
    private static List<Class<?>> sendingClasses(Class<?> client) {
        Stream<Class<?>> returned =
                Arrays.stream(client.getMethods())
                        .filter(method -> !Modifier.isStatic(method.getModifiers()))
                        .<Class<?>>map(Method::getReturnType)
                        .filter(type -> type.getPackageName().equals(client.getPackageName()))
                        // These are values that the client returns, and send nothing. Name each
                        // such value here, so that a new service is never left out by its shape.
                        .filter(type -> !VALUES.contains(type));
        return Stream.concat(Stream.of(client), returned).distinct().toList();
    }

    private static String key(Method method) {
        StringBuilder descriptor = new StringBuilder("(");
        for (Class<?> parameter : method.getParameterTypes()) {
            descriptor.append(parameter.descriptorString());
        }
        descriptor.append(')').append(method.getReturnType().descriptorString());
        return method.getDeclaringClass().getName().replace('.', '/')
                + "."
                + method.getName()
                + descriptor;
    }

    /** The calls of every test class that uses the stub server, with its nested classes. */
    private static Set<String> wireCalls() throws Exception {
        Path root = codeOf(WireTestCoverageTest.class);
        Map<String, List<ClassFile>> groups = new HashMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String outer = root.relativize(file).toString().split("[$.]", 2)[0];
                groups.computeIfAbsent(outer, name -> new ArrayList<>()).add(ClassFile.read(file));
            }
        }
        Set<String> calls = new HashSet<>();
        for (List<ClassFile> group : groups.values()) {
            if (group.stream().noneMatch(type -> type.classes().contains(STUB))) continue;
            for (ClassFile type : group) {
                for (ClassFile.Method call : type.methods()) {
                    calls.add(call.owner() + "." + call.name() + call.descriptor());
                }
            }
        }
        return calls;
    }

    private static List<String> untested(List<Class<?>> types, Set<String> calls) {
        return types.stream()
                .flatMap(type -> Arrays.stream(type.getDeclaredMethods()))
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                // A static factory has no caller of the API yet, so it cannot send.
                .filter(method -> !Modifier.isStatic(method.getModifiers()))
                .filter(method -> !method.isSynthetic())
                .map(WireTestCoverageTest::key)
                .filter(method -> !calls.contains(method))
                .sorted()
                .toList();
    }

    public static final class Untested {
        public void never() {}
    }

    public static final class UntestedFacts {
        public void never() {}
    }

    public static final class UntestedClient {
        public UntestedFacts facts() {
            return new UntestedFacts();
        }
    }

    @Test
    void reportsAServiceThatTheClientReturns() throws Exception {
        assertEquals(
                List.of(
                        "io/permit/tools/WireTestCoverageTest$UntestedClient.facts()"
                                + "Lio/permit/tools/WireTestCoverageTest$UntestedFacts;",
                        "io/permit/tools/WireTestCoverageTest$UntestedFacts.never()V"),
                untested(sendingClasses(UntestedClient.class), wireCalls()));
    }

    @Test
    void reportsAMethodThatNoWireTestCalls() throws Exception {
        assertEquals(
                List.of("io/permit/tools/WireTestCoverageTest$Untested.never()V"),
                untested(List.of(Untested.class), wireCalls()));
    }

    @Test
    void everyPublicMethodThatCanSendARequestHasAWireTest() throws Exception {
        List<Class<?>> types = sendingClasses(Permit.class);
        assertTrue(types.contains(Permit.class.getMethod("resourceInstances").getReturnType()));
        assertEquals(List.of(), untested(types, wireCalls()));
    }

    @Test
    void everyCoveredRowNamesAPublicMethod() throws Exception {
        JsonObject registry;
        try (Reader reader = Files.newBufferedReader(Path.of("api-specs/specs/operations.json"))) {
            registry = JsonParser.parseReader(reader).getAsJsonObject();
        }
        List<String> missing = new ArrayList<>();
        int covered = 0;
        for (Map.Entry<String, JsonElement> section : registry.entrySet()) {
            if (!section.getValue().isJsonArray()) continue;
            for (JsonElement element : section.getValue().getAsJsonArray()) {
                JsonObject row = element.getAsJsonObject();
                if (!"covered".equals(row.get("status").getAsString()) || !row.has("method")) {
                    continue;
                }
                covered++;
                String service = row.get("service").getAsString();
                String method = row.get("method").getAsString();
                if (!hasMethod(service, method)) missing.add(service + "." + method);
            }
        }
        assertFalse(covered == 0);
        assertEquals(List.of(), missing);
    }

    private static boolean hasMethod(String service, String method) {
        Class<?> type =
                service.equals("permit")
                        ? Permit.class
                        : Arrays.stream(Permit.class.getMethods())
                                .filter(accessor -> accessor.getName().equals(service))
                                .<Class<?>>map(Method::getReturnType)
                                .findFirst()
                                .orElse(null);
        return type != null
                && Arrays.stream(type.getMethods())
                        .anyMatch(candidate -> candidate.getName().equals(method));
    }
}
