package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Checks behaviour.json, the record of what the API and the PDP do where a spec does not say.
 *
 * <p>A fact without a measurement must say what to check live. Each nullable field that a targeted
 * request can hold needs a row that says what null does to it.
 */
final class Behaviour {
    private static final Set<String> DOCUMENT_KEYS = Set.of("sources", "facts", "nulls");
    private static final Set<String> SOURCE_KEYS = Set.of("how", "what", "date");
    private static final Set<String> FACT_KEYS =
            Set.of("id", "finding", "sources", "liveCheck", "correction");
    private static final Set<String> NULL_KEYS = Set.of("field", "null", "source");
    private static final Set<String> HOW = Set.of("measured", "reported", "read");
    private static final Set<String> NULL_EFFECTS = Set.of("clears", "ignored", "rejected");

    private final JsonObject sources;
    private final Set<String> correctionIds;
    private final List<String> problems = new ArrayList<>();

    private Behaviour(JsonObject sources, Set<String> correctionIds) {
        this.sources = sources;
        this.correctionIds = correctionIds;
    }

    static List<String> check(
            JsonObject document, JsonObject spec, JsonObject registry, Set<String> correctionIds) {
        if (!document.keySet().equals(DOCUMENT_KEYS)) {
            return List.of("behaviour.json must have exactly the keys facts, nulls and sources.");
        }
        Behaviour check = new Behaviour(document.getAsJsonObject("sources"), correctionIds);
        check.checkSources();
        check.checkFacts(document);
        check.checkNulls(document, nullableRequestFields(spec, registry));
        return check.problems;
    }

    private static Set<String> nullableRequestFields(JsonObject spec, JsonObject registry) {
        Set<String> fields = new TreeSet<>();
        Set<String> routes = OperationRegistry.targetedRoutes(registry, OperationRegistry.API);
        for (String name : Schemas.ofRequests(spec, routes)) {
            JsonObject properties =
                    Schemas.shownProperties(Schemas.all(spec).getAsJsonObject(name));
            for (Map.Entry<String, JsonElement> property : properties.entrySet()) {
                if (Schemas.isNullable(property.getValue().getAsJsonObject())) {
                    fields.add(name + "." + property.getKey());
                }
            }
        }
        return fields;
    }

    private void checkSources() {
        for (Map.Entry<String, JsonElement> entry : sources.entrySet()) {
            String name = "Source " + entry.getKey();
            JsonObject source = entry.getValue().getAsJsonObject();
            if (!source.keySet().equals(SOURCE_KEYS)) {
                problems.add(name + " must have exactly the keys date, how and what.");
                continue;
            }
            if (!HOW.contains(Json.text(source, "how"))) {
                problems.add(name + ": how must be measured, reported or read.");
            }
            if (Json.text(source, "what").isBlank()) {
                problems.add(name + " needs what it is.");
            }
            try {
                LocalDate.parse(Json.text(source, "date"));
            } catch (DateTimeParseException e) {
                problems.add(name + ": date must be a day such as 2026-12-22.");
            }
        }
    }

    private void checkFacts(JsonObject document) {
        Set<String> ids = new HashSet<>();
        for (JsonElement element : document.getAsJsonArray("facts")) {
            JsonObject fact = element.getAsJsonObject();
            String id = Json.text(fact, "id");
            String name = "Fact " + id;
            fact.keySet().stream()
                    .filter(key -> !FACT_KEYS.contains(key))
                    .forEach(key -> problems.add(name + ": unknown key " + key + "."));
            if (!ids.add(id)) {
                problems.add(name + " is listed twice.");
            }
            String finding = Json.text(fact, "finding");
            if (id == null || finding == null || finding.isBlank()) {
                problems.add(name + " needs an id and a finding.");
            }
            checkEvidence(fact, name);
            String correction = Json.text(fact, "correction");
            if (correction != null && !correctionIds.contains(correction)) {
                problems.add(name + ": unknown correction " + correction + ".");
            }
        }
    }

    private void checkEvidence(JsonObject fact, String name) {
        if (!fact.has("sources") || fact.getAsJsonArray("sources").isEmpty()) {
            problems.add(name + " needs a source.");
            return;
        }
        boolean measured = false;
        for (JsonElement source : fact.getAsJsonArray("sources")) {
            measured |= checkSource(name, source.getAsString());
        }
        if (!measured && !fact.has("liveCheck")) {
            problems.add(name + ": no measurement supports it. Say what to check live.");
        }
    }

    /** Reports an unknown source, and returns whether the source is a measurement. */
    private boolean checkSource(String name, String source) {
        if (!sources.has(source)) {
            problems.add(name + ": unknown source " + source + ".");
            return false;
        }
        return "measured".equals(Json.text(sources.getAsJsonObject(source), "how"));
    }

    private void checkNulls(JsonObject document, Set<String> expected) {
        Set<String> found = new HashSet<>();
        for (JsonElement element : document.getAsJsonArray("nulls")) {
            JsonObject row = element.getAsJsonObject();
            String field = Json.text(row, "field");
            if (!found.add(field)) {
                problems.add(field + " is listed twice.");
                continue;
            }
            if (!row.keySet().equals(NULL_KEYS)) {
                problems.add(field + " must have exactly the keys field, null and source.");
                continue;
            }
            if (!expected.contains(field)) {
                problems.add(field + " is not a nullable field of a request.");
            }
            if (!NULL_EFFECTS.contains(Json.text(row, "null"))) {
                problems.add(field + ": null must be clears, ignored or rejected.");
            }
            checkSource(field, Json.text(row, "source"));
        }
        for (String field : expected) {
            if (!found.contains(field)) {
                problems.add(field + " is nullable in a request. Record what null does.");
            }
        }
    }
}
