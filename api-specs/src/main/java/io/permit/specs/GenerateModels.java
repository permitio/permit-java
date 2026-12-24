package io.permit.specs;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.spi.ToolProvider;
import java.util.stream.Stream;

/** Generates the models from the pinned spec, or checks that the committed ones are the same. */
public final class GenerateModels {
    private static final String MODELS = "src/main/java/io/permit/client/model/";
    private static final String CODECS =
            "src/main/java/io/permit/client/internal/json/ModelCodecs.java";
    private static final String SAMPLES = "src/test/resources/io/permit/client/model/samples.json";

    private GenerateModels() {}

    /**
     * Writes the models, or exits with 1 when the committed ones differ.
     *
     * @param args "write" or "check", the specs directory and the repository's directory
     * @throws IOException if a file cannot be read or written
     */
    public static void main(String[] args) throws IOException {
        List<String> problems = new ArrayList<>();
        Map<String, String> sources = generate(Path.of(args[1]), problems);
        if (problems.isEmpty()) {
            Map<String, String> formatted = format(sources);
            Path repository = Path.of(args[2]);
            if (args[0].equals("write")) {
                write(repository, formatted);
            } else {
                problems.addAll(compare(repository, formatted));
            }
        }
        if (!problems.isEmpty()) {
            problems.forEach(System.err::println);
            System.err.println("See \"Generate the models\" in api-specs/README.md.");
            System.exit(1);
        }
        System.out.println(sources.size() + " generated files.");
    }

    /** Returns the unformatted text of each file by its path in the repository. */
    static Map<String, String> generate(Path specs, List<String> problems) throws IOException {
        Map<String, JsonObject> pinned = PinnedSpecs.load(specs, problems);
        problems.addAll(Corrections.apply(Json.read(specs.resolve("corrections.json")), pinned));
        return generate(
                pinned.get(PinnedSpecs.CONTROL_PLANE),
                CheckSpecs.registry(specs),
                Json.read(specs.resolve("behaviour.json")),
                Json.read(specs.resolve("models.json")),
                problems);
    }

    static Map<String, String> generate(
            JsonObject spec,
            JsonObject registry,
            JsonObject behaviour,
            JsonObject models,
            List<String> problems) {
        ModelRules rules = new ModelRules(models);
        ModelPlan plan = ModelPlan.of(spec, registry, behaviour, rules);
        Map<String, String> files = new TreeMap<>();
        problems.addAll(rules.problems());
        if (!problems.isEmpty()) return files;
        for (Model model : plan.models()) {
            files.put(MODELS + model.name() + ".java", ModelWriter.write(model));
        }
        Collection<String> requests = plan.requestRoots();
        Collection<String> replies = plan.replyRoots();
        files.put(CODECS, ModelWriter.codecs(requests, plan.listBodies(), replies));
        files.put(
                MODELS + "GeneratedCodecs.java",
                ModelWriter.generatedCodecs(requests, plan.listBodies(), replies));
        files.put(SAMPLES, samples(plan));
        return files;
    }

    /** Returns a JSON value for each class, one per line, which the tests read and write. */
    private static String samples(ModelPlan plan) {
        Map<String, String> schemas = plan.schemasByClass();
        List<String> lines = new ArrayList<>();
        for (Model model : plan.models()) {
            if (model.values() != null) continue;
            JsonObject sample = new JsonObject();
            sample.addProperty("class", model.name());
            sample.addProperty("request", model.request());
            sample.addProperty("reply", model.reply());
            JsonArray required = new JsonArray();
            JsonArray parameters = new JsonArray();
            JsonArray clears = new JsonArray();
            JsonObject names = new JsonObject();
            for (Model.Field field : model.fields()) {
                if (field.required()) required.add(field.json());
                if (field.clears()) clears.add(field.json());
                names.addProperty(field.json(), field.name());
            }
            model.required().forEach(field -> parameters.add(field.json()));
            sample.add("required", required);
            sample.add("parameters", parameters);
            sample.add("clears", clears);
            sample.add("names", names);
            sample.add("json", plan.sample(schemas.get(model.name())));
            lines.add(sample.toString());
        }
        return "[\n" + String.join(",\n", lines) + "\n]\n";
    }

    private static Map<String, String> format(Map<String, String> sources) throws IOException {
        ToolProvider formatter =
                ToolProvider.findFirst("google-java-format")
                        .orElseThrow(() -> new IllegalStateException("The formatter is missing."));
        Path directory = Files.createTempDirectory("permit-models");
        try {
            Map<String, Path> files = new TreeMap<>();
            List<String> arguments = new ArrayList<>(List.of("--aosp", "--replace"));
            for (Map.Entry<String, String> source : sources.entrySet()) {
                Path file = directory.resolve(source.getKey());
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.getValue());
                files.put(source.getKey(), file);
                if (source.getKey().endsWith(".java")) arguments.add(file.toString());
            }
            int status = formatter.run(System.out, System.err, arguments.toArray(String[]::new));
            if (status != 0) {
                throw new IllegalStateException("The formatter failed with status " + status + ".");
            }
            Map<String, String> formatted = new TreeMap<>();
            for (Map.Entry<String, Path> file : files.entrySet()) {
                formatted.put(file.getKey(), Files.readString(file.getValue()));
            }
            return formatted;
        } finally {
            try (Stream<Path> files = Files.walk(directory)) {
                for (Path file : files.sorted((a, b) -> b.compareTo(a)).toList()) {
                    Files.delete(file);
                }
            }
        }
    }

    static void write(Path repository, Map<String, String> files) throws IOException {
        for (Path stale : stale(repository, files)) Files.delete(stale);
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path path = repository.resolve(file.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, file.getValue());
        }
    }

    static List<String> compare(Path repository, Map<String, String> files) throws IOException {
        List<String> problems = new ArrayList<>();
        for (Path stale : stale(repository, files)) {
            problems.add(repository.relativize(stale) + " is not generated any more.");
        }
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path path = repository.resolve(file.getKey());
            if (!Files.exists(path)) {
                problems.add(file.getKey() + " is missing.");
            } else if (!Files.readString(path).equals(file.getValue())) {
                problems.add(file.getKey() + " differs from what the generator writes.");
            }
        }
        if (!problems.isEmpty()) problems.add("Run ./gradlew :api-specs:generateModels.");
        return problems;
    }

    /** Returns the files that an earlier run wrote and this one does not. */
    private static List<Path> stale(Path repository, Map<String, String> files) throws IOException {
        List<Path> stale = new ArrayList<>();
        Path directory = repository.resolve(MODELS);
        if (!Files.exists(directory)) return stale;
        try (Stream<Path> found = Files.list(directory)) {
            for (Path file : found.sorted().toList()) {
                boolean generated = Files.readString(file).startsWith(ModelWriter.HEADER);
                if (generated && !files.containsKey(MODELS + file.getFileName())) stale.add(file);
            }
        }
        return stale;
    }
}
