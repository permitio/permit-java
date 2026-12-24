package io.permit.sdk;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;

import io.permit.sdk.enforcement.Resource;
import io.permit.sdk.enforcement.User;
import io.permit.sdk.openapi.models.Attributes;
import io.permit.sdk.openapi.models.ResourceInstanceUpdate;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;

/** Builds that manage versions can run the SDK with an older Gson and Kotlin than it names. */
class OldDependenciesTest {
    @Test
    void theSdkRunsWithOldGsonAndKotlin() throws Exception {
        String old = System.getProperty("oldDependencies");
        List<URL> classpath = new ArrayList<>();
        for (String entry : old.split(File.pathSeparator)) {
            classpath.add(new File(entry).toURI().toURL());
        }
        assertEquals(2, classpath.size(), old);
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            String name = new File(entry).getName();
            if (!name.startsWith("gson-") && !name.startsWith("kotlin-stdlib-")) {
                classpath.add(new File(entry).toURI().toURL());
            }
        }
        try (var loader =
                new URLClassLoader(
                        classpath.toArray(new URL[0]), ClassLoader.getPlatformClassLoader())) {
            assertThrows(
                    ClassNotFoundException.class,
                    () -> loader.loadClass("com.google.gson.Strictness"));
            assertThrows(
                    ClassNotFoundException.class,
                    () -> loader.loadClass("kotlin.enums.EnumEntriesKt"));
            var scenario = loader.loadClass(Scenario.class.getName()).getDeclaredConstructor();
            scenario.setAccessible(true);
            Runnable checks = (Runnable) scenario.newInstance();
            try {
                checks.run();
            } catch (Throwable failed) {
                // Gradle loses a failure whose classes come from this loader, which is closed then.
                StringWriter trace = new StringWriter();
                failed.printStackTrace(new PrintWriter(trace));
                throw new AssertionError(trace.toString());
            }
        }
    }

    /** Runs in the class loader that has the older versions. */
    static class Scenario implements Runnable {
        @Override
        public void run() {
            try (WireServer server = new WireServer()) {
                Permit permit = new Permit(server.config().build());
                checks(server, permit);
                attributes(server, permit);
                actionGroups(server, permit);
            } catch (Exception failed) {
                throw new AssertionError(failed);
            }
        }

        private static void checks(WireServer server, Permit permit) throws Exception {
            User user = User.fromString("alice");
            Resource document = Resource.fromString("document:plan");
            for (boolean allow : new boolean[] {true, false}) {
                server.response = "{\"allow\":" + allow + ",\"debug\":{\"score\":1.5E3}}";
                assertEquals(allow, permit.check(user, "read", document));
            }
            for (String reply :
                    List.of(
                            "",
                            "{}",
                            "{\"allow\":\"true\"}",
                            "{\"allow\":TRUE}",
                            "{\"allow\":truE}",
                            "{allow:true}",
                            "{\"allow\":true} {}",
                            "{\"allow\":false,\"allow\":true}",
                            "{\"allow\":true,\"text\":\"\\u12G4\"}",
                            "{\"allow\":true,\"nested\":" + nested(255) + "}")) {
                server.response = reply;
                assertThrows(IOException.class, () -> permit.check(user, "read", document), reply);
            }
            server.response = "{\"allow\":true,\"nested\":" + nested(254) + "}";
            assertTrue(permit.check(user, "read", document));
            server.response =
                    "{\"allowed_tenants\":[{\"allow\":true,\"tenant\":{\"key\":\"acme\","
                            + "\"attributes\":{\"nested\":"
                            + nested(20_000)
                            + "}}}]}";
            assertThrows(IOException.class, () -> permit.checkInAllTenants(user, "read", document));
        }

        private static String nested(int depth) {
            return "[".repeat(depth) + "]".repeat(depth);
        }

        private static void attributes(WireServer server, Permit permit) throws Exception {
            server.requests.clear();
            server.response = "{}";
            Attributes attributes = new Attributes().withAdditionalProperty("level", 3L);
            permit.api.resourceInstances.update(
                    "document:plan", new ResourceInstanceUpdate().withAttributes(attributes));
            assertEquals("{\"attributes\":{\"level\":3}}", server.only().body());
            Attributes read = new Gson().fromJson("{\"level\":3}", Attributes.class);
            assertEquals(attributes.getAdditionalProperties(), read.getAdditionalProperties());
        }

        private static void actionGroups(WireServer server, Permit permit) throws Exception {
            server.response = "{\"id\":\"35e2a6ea1d3942bd8af03cfed98eb156\"}";
            assertEquals(
                    "35e2a6ea-1d39-42bd-8af0-3cfed98eb156",
                    permit.api.resourceActionGroups.get("document", "editing").id.toString());
        }
    }
}
