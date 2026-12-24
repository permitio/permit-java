package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.internal.StubServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ModuleFinder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

import javax.tools.ToolProvider;

/** Uses the JAR and its dependencies as an application does, on the Java version of the test. */
@Timeout(120)
class PublishedJarTest {
    /** The JAR of the SDK and what its POM brings, as a path. */
    private static final String SDK_PATH = System.getProperty("sdk.path");

    private static final String MODULE =
            """
            module example.app {
                requires io.permit.client;
            }
            """;

    /** Names a type of each public package, of JSpecify and of the JDK's HTTP client. */
    private static final String APPLICATION =
            """
            package example;

            import io.permit.client.Permit;
            import io.permit.client.Resource;
            import io.permit.client.User;
            import io.permit.client.model.UserRead;
            import java.net.http.HttpClient;
            import org.jspecify.annotations.Nullable;

            public final class App {
                static @Nullable UserRead none = null;

                public static void main(String[] args) {
                    HttpClient http = HttpClient.newHttpClient();
                    try (Permit permit = Permit.builder()
                            .apiKey("canary-canary-canary")
                            .pdpUrl(args[0])
                            .httpClient(http)
                            .build()) {
                        boolean allowed = permit.check(
                                User.of("alice"), "read", Resource.of("document", "report"));
                        System.out.println(
                                "allowed=" + allowed + " named=" + Permit.class.getModule().isNamed());
                    }
                }
            }
            """;

    private static final String REACHES_INSIDE =
            """
            package example;

            public final class App {
                io.permit.client.internal.Secret secret;
            }
            """;

    /** A class file has slashes in the name of a type. A text can hold a link to github.com. */
    private static final Pattern ORIGINAL_GSON =
            Pattern.compile("(?<!github\\.)com[./]google[./]gson");

    @TempDir private Path directory;

    /** Returns the messages of the compiler, which are empty if it accepts the application. */
    private String compile(String application, String... options) throws IOException {
        List<String> arguments = new ArrayList<>(List.of(options));
        arguments.addAll(List.of("-Xlint:all", "-Werror", "-d", classes().toString()));
        Path source = Files.createDirectories(directory.resolve("src/example")).resolve("App.java");
        arguments.add(Files.writeString(source, application).toString());
        if (arguments.contains("--module-path")) {
            Path module = directory.resolve("src/module-info.java");
            arguments.add(Files.writeString(module, MODULE).toString());
        }
        ByteArrayOutputStream messages = new ByteArrayOutputStream();
        ToolProvider.getSystemJavaCompiler()
                .run(null, messages, messages, arguments.toArray(String[]::new));
        return messages.toString(StandardCharsets.UTF_8);
    }

    private Path classes() {
        return directory.resolve("classes");
    }

    private static String run(String... options) throws Exception {
        try (StubServer pdp = new StubServer(reply(200, "{\"allow\":true}"))) {
            List<String> command = new ArrayList<>();
            command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            command.addAll(List.of(options));
            command.add(pdp.url());
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output =
                    new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.waitFor(), output);
            return output.strip();
        }
    }

    @Test
    void holdsOnlyTheNewPackage() throws IOException {
        Path sdk = Path.of(SDK_PATH.split(File.pathSeparator, -1)[0]);
        try (JarFile jar = new JarFile(sdk.toFile())) {
            List<String> others =
                    jar.stream()
                            .filter(entry -> !entry.isDirectory())
                            .map(JarEntry::getName)
                            .filter(name -> !name.startsWith("io/permit/client/"))
                            .sorted()
                            .toList();
            assertEquals(
                    List.of(
                            "META-INF/LICENSE",
                            "META-INF/MANIFEST.MF",
                            "META-INF/NOTICE",
                            "META-INF/maven/com.google.code.gson/gson/pom.properties",
                            "module-info.class"),
                    others);
        }
    }

    /** Spring Boot and others would replace the version of any other library. */
    @Test
    void needsNoLibraryButJSpecify() {
        List<String> libraries =
                Arrays.stream(SDK_PATH.split(File.pathSeparator, -1))
                        .skip(1)
                        .map(path -> Path.of(path).getFileName().toString())
                        .map(name -> name.replaceFirst("-[0-9.]+\\.jar$", ""))
                        .toList();
        assertEquals(List.of("jspecify"), libraries);
    }

    @Test
    void namesNoClassOfTheOriginalGson() throws IOException {
        List<String> copied = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        Path sdk = Path.of(SDK_PATH.split(File.pathSeparator, -1)[0]);
        try (JarFile jar = new JarFile(sdk.toFile())) {
            for (JarEntry entry : Collections.list(jar.entries())) {
                if (!entry.getName().endsWith(".class")) continue;
                if (entry.getName().contains("/internal/gson/")) copied.add(entry.getName());
                byte[] code = jar.getInputStream(entry).readAllBytes();
                String text = new String(code, StandardCharsets.ISO_8859_1);
                if (ORIGINAL_GSON.matcher(text).find()) wrong.add(entry.getName());
            }
        }
        assertTrue(copied.contains("io/permit/client/internal/gson/stream/JsonReader.class"));
        assertEquals(List.of(), wrong);
    }

    @Test
    void exportsEveryPackageThatIsNotInternal() {
        Path sdk = Path.of(SDK_PATH.split(File.pathSeparator, -1)[0]);
        ModuleDescriptor module =
                ModuleFinder.of(sdk).find("io.permit.client").orElseThrow().descriptor();
        Set<String> expected = new TreeSet<>(module.packages());
        expected.removeIf(name -> name.startsWith("io.permit.client.internal"));
        Set<String> exported = new TreeSet<>();
        for (ModuleDescriptor.Exports exports : module.exports()) {
            if (!exports.isQualified()) exported.add(exports.source());
        }
        assertEquals(expected, exported);
    }

    @Test
    void worksOnTheClassPath() throws Exception {
        assertEquals("", compile(APPLICATION, "--class-path", SDK_PATH));
        assertEquals(
                "allowed=true named=false",
                run("--class-path", classes() + File.pathSeparator + SDK_PATH, "example.App"));
    }

    @Test
    void worksOnTheModulePath() throws Exception {
        assertEquals("", compile(APPLICATION, "--module-path", SDK_PATH));
        assertEquals(
                "allowed=true named=true",
                run(
                        "--module-path",
                        classes() + File.pathSeparator + SDK_PATH,
                        "--module",
                        "example.app/example.App"));
    }

    @Test
    void hidesInternalPackagesFromModules() throws Exception {
        String messages = compile(REACHES_INSIDE, "--module-path", SDK_PATH);
        assertTrue(messages.contains("package io.permit.client.internal is not visible"), messages);
    }
}
