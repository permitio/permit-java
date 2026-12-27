package io.permit.specs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** The decisions of models.json: the name of each class, and the fields that need care. */
final class ModelRules {
    private static final Set<String> MODEL_KEYS =
            Set.of("schema", "class", "required", "as", "fields", "of", "adds", "reason");
    private static final Set<String> NOT_CLASSES =
            Set.of("page", "empty", "omitted", "list", "client", "same");
    private static final Set<String> FIELD_KEYS = Set.of("field", "as", "class", "form", "reason");
    private static final Set<String> FIELD_KINDS =
            Set.of("omitted", "object", "enum", "secret", "redacted", "shown");
    private static final Set<String> NEED_A_REASON = Set.of("omitted", "object", "shown");

    /** Starts a row that hides each field of that name with any content or personal data. */
    private static final String EVERY_MODEL = "*.";

    private static final String ONE_OF_TWO_ROWS =
            " a row in models.json: redacted. Or give the field a row: shown, with its form and a"
                    + " reason.";

    /** A field with such a name can hold a credential, so models.json must say what it is. */
    private static final Pattern SENSITIVE =
            Pattern.compile(
                    "secret|token|passw|credential|private|bearer|auth|jwk|header|cookie|session"
                            + "|invite_code|signature|certificate|url|(api|access)_?key",
                    Pattern.CASE_INSENSITIVE);

    /** A field with such a name, after its schema, can hold the name of a person or an address. */
    private static final Pattern PERSONAL =
            Pattern.compile(
                    "\\..*(mail|phone|mobile|avatar|picture|photo|birth|gender|address|nickname"
                            + "|surname|(first|last|full|middle|given|family|display|user|member"
                            + "|person)_?name)|(User|Member|Person|Invite)[^.]*\\.name$",
                    Pattern.CASE_INSENSITIVE);

    /** As {@link #SENSITIVE}, for names that are also a part of harmless words. */
    private static final Pattern SENSITIVE_WORD =
            word(
                    "signing_?key|encryption_?key|ssh_?key|connection_?string|dsn|jwt|passphrase"
                            + "|pwd|otp|recovery_?code|webhook|uri");

    /** As {@link #PERSONAL}, for names that are also a part of harmless words. */
    private static final Pattern PERSONAL_WORD =
            word("ssn|national_?id|passport|dob|birth|tel|street|city|ip|contact");

    /** Two capitals in a row, unless the second starts a word, as in {@code UserARead}. */
    private static final Pattern ACRONYM = Pattern.compile("[A-Z]{2}(?![a-z])");

    private final Map<String, JsonObject> models = new TreeMap<>();
    private final Map<String, JsonObject> fields = new TreeMap<>();
    private final JsonObject names;
    private final JsonObject notes;
    private final JsonObject spelling;
    private final Set<String> notBlank = new HashSet<>();
    private final Set<String> used = new HashSet<>();
    private final List<String> problems = new ArrayList<>();

    private static Pattern word(String names) {
        return Pattern.compile("(?<![a-z])(" + names + ")s?(?![a-z])");
    }

    /** Returns a name such as clientIP as client_ip. */
    private static String words(String json) {
        return json.replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                .replaceAll("([A-Z])([A-Z][a-z])", "$1_$2")
                .toLowerCase(Locale.ROOT);
    }

    ModelRules(JsonObject document) {
        names = document.getAsJsonObject("names");
        notes = document.getAsJsonObject("notes");
        spelling = document.getAsJsonObject("spelling");
        document.getAsJsonArray("notBlank").forEach(field -> notBlank.add(field.getAsString()));
        Set<String> classes = new HashSet<>();
        for (JsonElement element : document.getAsJsonArray("models")) {
            JsonObject row = element.getAsJsonObject();
            String schema = Json.text(row, "schema");
            String as = Json.text(row, "as");
            String name = Json.text(row, "class");
            if (!MODEL_KEYS.containsAll(row.keySet())
                    || schema == null
                    || (as == null) == (name == null)
                    || (as != null && !NOT_CLASSES.contains(as))
                    || "client".equals(as) != row.has("fields")
                    || "same".equals(as) != row.has("of")
                    || (row.has("adds") && !row.has("of"))) {
                problems.add("models.json: a model needs a schema, and class or as: " + row);
            } else if (("omitted".equals(as) || "client".equals(as)) && !row.has("reason")) {
                problems.add("models.json: " + schema + " needs a reason.");
            } else if (models.put(schema, row) != null) {
                problems.add("models.json lists the schema " + schema + " twice.");
            } else if (name != null && !classes.add(name)) {
                problems.add("models.json uses the class " + name + " twice.");
            }
            checkCapitals(name);
        }
        shared().forEach((schema, row) -> {
            String of = Json.text(row, "of");
            if (!models.containsKey(of) || !models.get(of).has("class")) {
                problems.add(
                        "models.json: "
                                + schema
                                + " shares the class of "
                                + of
                                + ", which has none.");
            }
        });
        for (JsonElement element : document.getAsJsonArray("fields")) {
            JsonObject row = element.getAsJsonObject();
            String field = Json.text(row, "field");
            String as = Json.text(row, "as");
            if (!FIELD_KEYS.containsAll(row.keySet())
                    || field == null
                    || as == null
                    || !FIELD_KINDS.contains(as)
                    || (field.startsWith(EVERY_MODEL) && !as.equals("redacted"))
                    || as.equals("shown") != row.has("form")
                    || (as.equals("enum") && !row.has("class"))) {
                problems.add("models.json has an invalid field: " + row);
            } else if (NEED_A_REASON.contains(as) && !row.has("reason")) {
                problems.add("models.json: " + field + " needs a reason.");
            } else if (fields.put(field, row) != null) {
                problems.add("models.json lists the field " + field + " twice.");
            } else if (as.equals("enum") && classes.contains(Json.text(row, "class"))) {
                problems.add("models.json uses the class " + Json.text(row, "class") + " twice.");
            }
            checkCapitals(Json.text(row, "class"));
        }
    }

    /** Class names write an acronym as a word, such as ApiKeyRead for the schema APIKeyRead. */
    private void checkCapitals(String className) {
        if (className != null && ACRONYM.matcher(className).find()) {
            problems.add("models.json: write the acronym in " + className + " as a word.");
        }
    }

    /** Returns the rows of the schemas that share the class of another one, by their schema. */
    Map<String, JsonObject> shared() {
        Map<String, JsonObject> shared = new TreeMap<>(models);
        shared.values().removeIf(row -> !row.has("of"));
        return shared;
    }

    /** Returns the row of a schema, or null after it adds a problem. */
    JsonObject model(String schema) {
        used.add(schema);
        JsonObject row = models.get(schema);
        if (row == null) {
            problems.add(
                    "The schema "
                            + schema
                            + " has no row in models.json. If the spec renamed it, keep the"
                            + " class and change its schema.");
        }
        return row;
    }

    /** Returns what models.json says about a field, or null. */
    String kind(String field) {
        used.add(field);
        JsonObject row = fields.get(field);
        return row == null ? null : Json.text(row, "as");
    }

    String fieldClass(String field) {
        return Json.text(fields.get(field), "class");
    }

    /** Adds a problem if a field can hold a credential and nobody has decided what to do. */
    void checkSensitive(String field, String json, JsonObject definition) {
        boolean sensitive =
                SENSITIVE.matcher(json).find()
                        || SENSITIVE_WORD.matcher(words(json)).find()
                        || Schemas.isPassword(definition);
        if (sensitive && kind(field) == null) {
            problems.add(
                    field
                            + " can hold a credential. Give it a row in models.json: secret,"
                            + " redacted or omitted, or shown with its form and a reason.");
        }
    }

    /** Adds a problem if a field is shown, and has another form than when that was decided. */
    void checkShown(String field, JsonObject definition) {
        if (!"shown".equals(kind(field))) return;
        String form = Schemas.form(definition);
        String decided = Json.text(fields.get(field), "form");
        if (!form.equals(decided)) {
            problems.add(
                    field
                            + " is "
                            + form
                            + " now, and models.json shows it as "
                            + decided
                            + ". Decide again.");
        }
    }

    /**
     * Returns whether the text form leaves out a field that can hold any content. The spec cannot
     * say that it never holds a credential, so models.json must decide for each name.
     */
    boolean redactsAnyContent(String field, String json) {
        String kind = kind(EVERY_MODEL + json);
        if (kind == null) {
            problems.add(
                    field + " can hold any content. Give " + EVERY_MODEL + json + ONE_OF_TWO_ROWS);
        }
        return "redacted".equals(kind);
    }

    /**
     * Returns whether the text form leaves out a field that can hold personal data. Its own row
     * decides, or else the row for its name in every model.
     */
    boolean redactsPersonalData(String field, String json) {
        boolean personal =
                PERSONAL.matcher(field).find() || PERSONAL_WORD.matcher(words(json)).find();
        if (!personal || kind(field) != null) return false;
        String kind = kind(EVERY_MODEL + json);
        if (kind == null) {
            problems.add(
                    field
                            + " can hold personal data. Give "
                            + EVERY_MODEL
                            + json
                            + ONE_OF_TWO_ROWS);
        }
        return "redacted".equals(kind);
    }

    /** Returns the Java name of a field: the one for its model, or else the one for its name. */
    String javaName(String field, String json) {
        used.add(field);
        if (names.has(field)) return Json.text(names, field);
        used.add(json);
        if (names.has(json)) return Json.text(names, json);
        StringBuilder name = new StringBuilder();
        for (String word : json.split("_")) {
            name.append(
                    name.isEmpty()
                            ? word
                            : Character.toUpperCase(word.charAt(0)) + word.substring(1));
        }
        return name.toString();
    }

    /** Returns what models.json adds to the documentation of a schema or a field, or nothing. */
    String note(String key) {
        used.add(key);
        return notes.has(key) ? Json.text(notes, key) : "";
    }

    /** Returns whether a builder refuses a blank text for a field. */
    boolean notBlank(String field) {
        used.add(field);
        return notBlank.contains(field);
    }

    /** Returns whether only some of the calls that return the class of a schema return a field. */
    boolean onlySomeCallsReturn(String schema, String json) {
        return shared().values().stream()
                .filter(row -> schema.equals(Json.text(row, "of")) && row.has("adds"))
                .anyMatch(row -> row.getAsJsonArray("adds").contains(new JsonPrimitive(json)));
    }

    /** Corrects the spelling of a description, which becomes public documentation. */
    String spell(String description) {
        String text = description;
        for (String word : spelling.keySet()) {
            if (!text.contains(word)) continue;
            used.add(word);
            text = text.replace(word, Json.text(spelling, word));
        }
        return text;
    }

    void problem(String problem) {
        problems.add(problem);
    }

    /** Returns every problem, with those of the rows that nothing used. */
    List<String> problems() {
        List<String> all = new ArrayList<>(problems);
        for (Set<String> rows :
                List.of(
                        models.keySet(),
                        fields.keySet(),
                        names.keySet(),
                        notes.keySet(),
                        spelling.keySet(),
                        notBlank)) {
            for (String row : rows) {
                if (!used.contains(row)) {
                    all.add("models.json has a row for " + row + ", which no model uses.");
                }
            }
        }
        return all;
    }
}
