package io.permit.tools;

import io.permit.client.Permit;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;

/** The class files of the SDK under test, which are in a folder or, for testJar, in the JAR. */
public final class SdkClasses {
    private static final Path ROOT = find();

    private SdkClasses() {}

    /** Returns the folder that holds the package {@code io}. */
    public static Path root() {
        return ROOT;
    }

    private static Path find() {
        try {
            Path code =
                    Path.of(
                            Permit.class
                                    .getProtectionDomain()
                                    .getCodeSource()
                                    .getLocation()
                                    .toURI());
            // The file system of a JAR stays open until the tests end.
            return Files.isDirectory(code) ? code : FileSystems.newFileSystem(code).getPath("/");
        } catch (IOException | URISyntaxException e) {
            throw new IllegalStateException("Cannot read the classes of the SDK", e);
        }
    }
}
