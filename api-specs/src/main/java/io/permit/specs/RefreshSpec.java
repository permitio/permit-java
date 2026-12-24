package io.permit.specs;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/** Pins the current version of one spec and records its source. It sends no credentials. */
public final class RefreshSpec {
    private static final String IMAGE = "permitio/pdp-v2:[\\w.-]+@sha256:[0-9a-f]{64}";
    private static final String SPEC_LINE = "SPEC:";

    private RefreshSpec() {}

    /**
     * Fetches, normalizes and writes one spec.
     *
     * @param args the specs directory, the spec's name, and for the container PDP an image with its
     *     digest, or an empty text for the recorded one
     * @throws IOException if the spec cannot be fetched or written
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public static void main(String[] args) throws IOException, InterruptedException {
        Path directory = Path.of(args[0]);
        String name = args[1];
        if (!PinnedSpecs.NAMES.contains(name)) {
            throw new IllegalArgumentException("Pass -Pspec= with one of " + PinnedSpecs.NAMES);
        }
        JsonObject source = Json.read(PinnedSpecs.sources(directory)).getAsJsonObject(name);
        String raw;
        if (name.equals(PinnedSpecs.PDP_CONTAINER)) {
            String image = args[2].isEmpty() ? Json.text(source, "image") : args[2];
            source.addProperty("image", image);
            raw = readFromImage(image);
        } else {
            raw = download(URI.create(Json.text(source, "url")));
        }
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        System.out.println(name + ": " + pin(directory, name, raw, source, today));
    }

    /** Writes the spec and its record, unless the normalized spec and its source are unchanged. */
    static String pin(Path directory, String name, String raw, JsonObject source, String today)
            throws IOException {
        JsonObject spec = parse(name, raw);
        JsonObject sources = Json.read(PinnedSpecs.sources(directory));
        String text = SpecNormalizer.normalize(spec);
        String sha256 = Json.sha256(text);
        if (source.equals(sources.get(name)) && sha256.equals(Json.text(source, "sha256"))) {
            return "unchanged";
        }
        source.addProperty("fetched", today);
        source.addProperty("sourceSha256", Json.sha256(raw));
        source.addProperty("sha256", sha256);
        source.addProperty("operations", Operation.of(spec).size());
        sources.add(name, source);
        Files.writeString(PinnedSpecs.file(directory, name), text);
        Files.writeString(PinnedSpecs.sources(directory), Json.write(sources));
        return "updated. Review the diff, then run checkSpecs.";
    }

    /** Reads a fetched document, and refuses one that is no spec. */
    static JsonObject parse(String name, String raw) {
        JsonObject spec = Json.parse(raw);
        if (!spec.has("openapi") || !spec.has("paths") || Operation.of(spec).isEmpty()) {
            throw new IllegalStateException("The document fetched for " + name + " is no spec.");
        }
        return spec;
    }

    static String download(URI url) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
        HttpRequest request = HttpRequest.newBuilder(url).timeout(Duration.ofMinutes(1)).build();
        HttpResponse<String> response =
                client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("GET " + url + " answered " + response.statusCode() + ".");
        }
        return response.body();
    }

    /** Asks the PDP's code for its spec inside the image, which has no network and no key. */
    private static String readFromImage(String image) throws IOException, InterruptedException {
        if (!image.matches(IMAGE)) {
            throw new IllegalArgumentException(
                    "Pass -PpdpImage=permitio/pdp-v2:<tag>@sha256:<digest>, not " + image);
        }
        byte[] script;
        try (InputStream in = RefreshSpec.class.getResourceAsStream("dump_pdp_spec.py")) {
            script = in.readAllBytes();
        }
        List<String> command =
                List.of(
                        "docker",
                        "run",
                        "--rm",
                        "-i",
                        "--network",
                        "none",
                        "--entrypoint",
                        "python",
                        image,
                        "-");
        Process docker =
                new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (OutputStream stdin = docker.getOutputStream()) {
            stdin.write(script);
        }
        String output = new String(docker.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = docker.waitFor();
        return output.lines()
                .filter(line -> line.startsWith(SPEC_LINE))
                .map(line -> line.substring(SPEC_LINE.length()))
                .findFirst()
                .orElseThrow(() ->
                        new IllegalStateException(
                                image + " printed no spec (exit " + exit + "):\n" + output));
    }
}
