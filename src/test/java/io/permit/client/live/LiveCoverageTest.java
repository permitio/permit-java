package io.permit.client.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.AuthorizedUsers;
import io.permit.client.Page;
import io.permit.client.Paged;
import io.permit.client.Permit;
import io.permit.client.Scope;
import io.permit.tools.ClassFile;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Every public method that sends a request is called by a live scenario, or is a line of
 * local-only.txt that says why it cannot be.
 */
class LiveCoverageTest {
    private static final Set<String> SEND_NOTHING =
            Set.of("builder", "close", "fromEnv", "toString", "withScope", "withTimeout");

    /** What the client returns and is no service. Any other class of its package is one. */
    private static final Set<Class<?>> VALUES =
            Set.of(AuthorizedUsers.class, Page.class, Paged.class, Scope.class);

    private static final Pattern LINE =
            Pattern.compile(
                    "(\\w+\\.\\w+) "
                            + "(org-key|account-level-write|needs-pdp-id|unverified-response) "
                            + "([a-z_]+\\.[a-z_]+)");

    @Test
    void everyMethodHasAScenarioOrAReason() throws Exception {
        Set<String> missing = new TreeSet<>(publicMethods());
        missing.removeAll(calledMethods());
        assertEquals(missing, listedMethods(), "without a scenario, and in local-only.txt");
    }

    private static Set<String> publicMethods() {
        Set<String> methods = new TreeSet<>();
        for (Method method : Permit.class.getDeclaredMethods()) {
            if (!isPublic(method) || SEND_NOTHING.contains(method.getName())) continue;
            Class<?> service = method.getReturnType();
            if (!service.getPackageName().equals(Permit.class.getPackageName())
                    || VALUES.contains(service)) {
                methods.add("Permit." + method.getName());
                continue;
            }
            for (Method call : service.getDeclaredMethods()) {
                if (isPublic(call)) methods.add(service.getSimpleName() + "." + call.getName());
            }
        }
        return methods;
    }

    private static boolean isPublic(Method method) {
        return Modifier.isPublic(method.getModifiers()) && !method.isSynthetic();
    }

    private static Set<String> listedMethods() throws IOException {
        Set<String> listed = new TreeSet<>();
        try (InputStream in = LiveCoverageTest.class.getResourceAsStream("local-only.txt")) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                var matcher = LINE.matcher(line);
                assertTrue(matcher.matches(), "not <Type>.<method> <reason> <phase>: " + line);
                assertTrue(listed.add(matcher.group(1)), "there twice: " + line);
            }
        }
        return listed;
    }

    /** Reads the compiled scenarios, so that a name in a comment or a text does not count. */
    private static Set<String> calledMethods() throws IOException, URISyntaxException {
        Path classes =
                Path.of(LiveCoverageTest.class.getResource("LiveCoverageTest.class").toURI());
        Set<String> called = new TreeSet<>();
        try (DirectoryStream<Path> scenarios =
                Files.newDirectoryStream(classes.getParent(), "*Scenarios*.class")) {
            for (Path file : scenarios) {
                for (ClassFile.Method call : ClassFile.read(file).methods()) {
                    String type = call.owner().substring(call.owner().lastIndexOf('/') + 1);
                    called.add(type + "." + call.name());
                }
            }
        }
        return called;
    }
}
