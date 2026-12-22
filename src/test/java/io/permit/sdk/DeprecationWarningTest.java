package io.permit.sdk;

import static org.junit.jupiter.api.Assertions.*;

import static java.nio.charset.StandardCharsets.UTF_8;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;

class DeprecationWarningTest {
    /** Loads the SDK again, because this JVM may already have logged the warning. */
    @Test
    void theFirstClientLogsOneWarning() throws Exception {
        List<URL> classpath = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            classpath.add(new File(entry).toURI().toURL());
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream previous = System.err;
        try (var loader =
                        new URLClassLoader(
                                classpath.toArray(new URL[0]),
                                ClassLoader.getPlatformClassLoader());
                PrintStream output = new PrintStream(bytes, true, UTF_8)) {
            System.setErr(output);
            Class<?> config = loader.loadClass("io.permit.sdk.PermitConfig");
            Class<?> builder = loader.loadClass("io.permit.sdk.PermitConfig$Builder");
            Object built =
                    builder.getMethod("build")
                            .invoke(builder.getConstructor(String.class).newInstance("sample"));
            var permit = loader.loadClass("io.permit.sdk.Permit").getConstructor(config);
            permit.newInstance(built);
            permit.newInstance(built);
        } finally {
            System.setErr(previous);
        }
        List<String> warnings = bytes.toString(UTF_8).lines().toList();
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("WARN"), warnings.toString());
        assertTrue(warnings.get(0).contains("io.permit:permit-java"), warnings.toString());
        assertTrue(warnings.get(0).contains("io.permit.client"), warnings.toString());
    }
}
