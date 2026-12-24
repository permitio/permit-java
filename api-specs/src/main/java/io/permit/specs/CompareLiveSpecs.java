package io.permit.specs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Compares the pinned specs with the published ones. It only reports, and changes no file of the
 * specs. It sends no credentials.
 *
 * <p>The container PDP publishes its spec only from its image, so for that one it compares the
 * pinned image with the tag {@code latest}.
 */
public final class CompareLiveSpecs {
    private static final URI TAGS =
            URI.create("https://hub.docker.com/v2/repositories/permitio/pdp-v2/tags?page_size=100");
    private static final String DIGEST = "sha256:[0-9a-f]{64}";

    private CompareLiveSpecs() {}

    enum State {
        SAME,
        CHANGED,
        UNKNOWN
    }

    /**
     * What the comparison of one spec found.
     *
     * @param spec the name of the spec
     * @param state whether it changed, or could not be compared
     * @param summary what changed, in a few words, or why there is no result
     * @param details one line for each change
     */
    record Result(String spec, State state, String summary, List<String> details) {}

    /**
     * Prints what changed. A difference is no failure, and a spec that could not be compared is.
     *
     * @param args the specs directory, and in a workflow the files of {@code GITHUB_OUTPUT} and
     *     {@code GITHUB_STEP_SUMMARY}, or empty texts
     * @throws IOException if a file cannot be read or written
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public static void main(String[] args) throws IOException, InterruptedException {
        List<Result> results = compare(Path.of(args[0]), TAGS);
        String summary = summary(results);
        System.out.print(summary);
        append(args[1], output(results));
        append(args[2], summary);
        List<String> unknown =
                results.stream()
                        .filter(result -> result.state() == State.UNKNOWN)
                        .map(Result::spec)
                        .toList();
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("Could not compare " + String.join(", ", unknown));
        }
    }

    private static void append(String file, String text) throws IOException {
        if (file.isEmpty()) return;
        Files.writeString(
                Path.of(file), text, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    static List<Result> compare(Path directory, URI tags) throws IOException, InterruptedException {
        JsonObject sources = Json.read(PinnedSpecs.sources(directory));
        List<Result> results = new ArrayList<>();
        for (String name : PinnedSpecs.NAMES) {
            JsonObject source = sources.getAsJsonObject(name);
            try {
                results.add(
                        name.equals(PinnedSpecs.PDP_CONTAINER)
                                ? compareImage(Json.text(source, "image"), tags)
                                : compareSpec(directory, name, source));
            } catch (IOException | RuntimeException e) {
                results.add(new Result(name, State.UNKNOWN, reason(e), List.of()));
            }
        }
        return results;
    }

    private static String reason(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static Result compareSpec(Path directory, String name, JsonObject source)
            throws IOException, InterruptedException {
        String raw = RefreshSpec.download(URI.create(Json.text(source, "url")));
        String text = SpecNormalizer.normalize(RefreshSpec.parse(name, raw));
        String pinnedText = Files.readString(PinnedSpecs.file(directory, name));
        if (text.equals(pinnedText)) return new Result(name, State.SAME, "", List.of());
        JsonObject pinned = Json.parse(pinnedText);
        JsonObject live = Json.parse(text);
        Changes changes = new Changes();
        changes.add("operation", operations(pinned), operations(live));
        changes.add("schema", schemas(pinned), schemas(live));
        return new Result(name, State.CHANGED, changes.summary(), changes.details);
    }

    private static Map<String, JsonElement> operations(JsonObject spec) {
        Map<String, JsonElement> operations = new TreeMap<>();
        for (Operation operation : Operation.of(spec)) {
            operations.put(operation.route(), operation.definition());
        }
        return operations;
    }

    private static Map<String, JsonElement> schemas(JsonObject spec) {
        JsonObject components = spec.getAsJsonObject("components");
        if (components == null || !components.has("schemas")) return Map.of();
        return components.getAsJsonObject("schemas").asMap();
    }

    /** Collects what was added, removed and changed, first in numbers and then by name. */
    private static final class Changes {
        private final List<String> counts = new ArrayList<>();
        private final List<String> details = new ArrayList<>();

        void add(String kind, Map<String, JsonElement> pinned, Map<String, JsonElement> live) {
            add(kind + " added", live.keySet().stream().filter(key -> !pinned.containsKey(key)));
            add(kind + " removed", pinned.keySet().stream().filter(key -> !live.containsKey(key)));
            add(
                    kind + " changed",
                    pinned.keySet().stream()
                            .filter(key ->
                                    live.containsKey(key)
                                            && !live.get(key).equals(pinned.get(key))));
        }

        private void add(String change, Stream<String> found) {
            List<String> names = found.sorted().toList();
            if (names.isEmpty()) return;
            counts.add(names.size() + " " + (names.size() == 1 ? change : plural(change)));
            names.forEach(name -> details.add(change + ": " + name));
        }

        private static String plural(String change) {
            return change.replace(" ", "s ");
        }

        String summary() {
            return counts.isEmpty() ? "other parts changed" : String.join(", ", counts);
        }
    }

    private static Result compareImage(String image, URI tags)
            throws IOException, InterruptedException {
        String pinnedDigest = image.substring(image.indexOf('@') + 1);
        String pinnedTag = image.substring(image.indexOf(':') + 1, image.indexOf('@'));
        JsonArray found = Json.parse(RefreshSpec.download(tags)).getAsJsonArray("results");
        if (found == null) throw new IllegalStateException("Docker Hub gave no list of tags.");
        String latest = null;
        for (JsonElement tag : found) {
            JsonObject known = tag.getAsJsonObject();
            if ("latest".equals(Json.text(known, "name"))) latest = Json.text(known, "digest");
        }
        if (latest == null || !latest.matches(DIGEST)) {
            throw new IllegalStateException("Docker Hub gave no digest for the tag latest.");
        }
        if (latest.equals(pinnedDigest)) {
            return new Result(PinnedSpecs.PDP_CONTAINER, State.SAME, "", List.of());
        }
        List<String> names = new ArrayList<>();
        for (JsonElement tag : found) {
            JsonObject known = tag.getAsJsonObject();
            String name = Json.text(known, "name");
            if (latest.equals(Json.text(known, "digest")) && !"latest".equals(name)) {
                names.add(name);
            }
        }
        String newest = names.isEmpty() ? "an image without another tag" : String.join(", ", names);
        return new Result(
                PinnedSpecs.PDP_CONTAINER,
                State.CHANGED,
                "pinned " + pinnedTag + ", and latest is " + newest,
                List.of("latest: permitio/pdp-v2@" + latest));
    }

    /**
     * Returns the line for GITHUB_OUTPUT, a check report for {@code permitio/actions/slack-notify}.
     * It leaves out the details, which can be long.
     */
    static String output(List<Result> results) {
        JsonArray changed = new JsonArray();
        List<String> unknown = new ArrayList<>();
        for (Result result : results) {
            switch (result.state()) {
                case SAME -> {}
                case CHANGED -> changed.add(code(result.spec()) + ": " + result.summary());
                case UNKNOWN ->
                        unknown.add(
                                result.spec() + " was not compared: " + oneLine(result.summary()));
            }
        }
        JsonObject report = new JsonObject();
        String same = unknown.isEmpty() ? "passed" : "unknown";
        report.addProperty("result", changed.isEmpty() ? same : "found");
        report.addProperty("reason", String.join("; ", unknown));
        report.add("lines", changed);
        return "report=" + report + "\n";
    }

    static String summary(List<Result> results) {
        StringBuilder text = new StringBuilder("## Published API specs\n");
        for (Result result : results) {
            String found =
                    switch (result.state()) {
                        case SAME -> "same as pinned";
                        case CHANGED -> "changed: " + code(result.summary());
                        case UNKNOWN -> "not compared: " + code(result.summary());
                    };
            text.append("\n**").append(result.spec()).append("**: ").append(found).append("\n\n");
            for (String detail : result.details()) {
                text.append("- ").append(code(detail)).append('\n');
            }
        }
        return text.toString();
    }

    /** Keeps text from outside on one line, and from formatting itself. */
    private static String code(String text) {
        return "`" + oneLine(text).replace('`', '\'') + "`";
    }

    private static String oneLine(String text) {
        return text.replaceAll("\\s+", " ");
    }
}
