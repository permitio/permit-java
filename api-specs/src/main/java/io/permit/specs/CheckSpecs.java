package io.permit.specs;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Fails the build when the pinned specs and the decisions about them disagree. */
public final class CheckSpecs {
    private CheckSpecs() {}

    /**
     * Prints every problem and exits with 1, or prints the registry's counts.
     *
     * @param args the specs directory
     * @throws IOException if a file cannot be read
     */
    public static void main(String[] args) throws IOException {
        Path directory = Path.of(args[0]);
        List<String> problems = check(directory);
        if (!problems.isEmpty()) {
            problems.forEach(System.err::println);
            System.err.println(
                    problems.size() + " problems in api-specs/specs. See api-specs/README.md.");
            System.exit(1);
        }
        System.out.println(OperationRegistry.summary(registry(directory)));
    }

    static List<String> check(Path directory) throws IOException {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> specs = PinnedSpecs.load(directory, problems);
        JsonObject corrections = Json.read(directory.resolve("corrections.json"));
        problems.addAll(Corrections.apply(corrections, specs));
        JsonObject registry = registry(directory);
        problems.addAll(OperationRegistry.check(registry, specs));
        problems.addAll(
                Behaviour.check(
                        Json.read(directory.resolve("behaviour.json")),
                        specs.get(PinnedSpecs.CONTROL_PLANE),
                        registry,
                        Corrections.ids(corrections)));
        return problems;
    }

    static JsonObject registry(Path directory) throws IOException {
        return Json.read(directory.resolve("operations.json"));
    }
}
