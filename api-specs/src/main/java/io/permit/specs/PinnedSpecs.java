package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The committed specs, and the record in sources.json of where each one came from. */
final class PinnedSpecs {
    static final String CONTROL_PLANE = "control-plane";
    static final String PDP_CONTAINER = "pdp-container";
    static final String PDP_CLOUD = "pdp-cloud";
    static final List<String> NAMES = List.of(CONTROL_PLANE, PDP_CONTAINER, PDP_CLOUD);

    private PinnedSpecs() {}

    static Path file(Path directory, String name) {
        return directory.resolve(name + ".json");
    }

    static Path sources(Path directory) {
        return directory.resolve("sources.json");
    }

    /** Reads the specs as pinned, and adds a problem for each that its record does not match. */
    static Map<String, JsonObject> load(Path directory, List<String> problems) throws IOException {
        JsonObject sources = Json.read(sources(directory));
        Map<String, JsonObject> specs = new LinkedHashMap<>();
        for (String name : NAMES) {
            String text = Files.readString(file(directory, name));
            JsonObject spec = Json.parse(text);
            specs.put(name, spec);
            JsonElement source = sources.get(name);
            if (source == null) {
                problems.add("sources.json has no record of " + name + ".");
                continue;
            }
            if (!Json.sha256(text).equals(Json.text(source.getAsJsonObject(), "sha256"))) {
                problems.add(
                        name
                                + ".json does not match its SHA-256 in sources.json. Pinned specs"
                                + " are not edited by hand: use refreshSpec, or corrections.json.");
            }
            if (!text.equals(SpecNormalizer.normalize(spec))) {
                problems.add(name + ".json is not in normal form. Pin it with refreshSpec.");
            }
        }
        return specs;
    }
}
