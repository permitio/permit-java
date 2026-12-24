package io.permit.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A public model can be removed only in a major version, so each one must be of use to a caller: a
 * public method takes or returns it, directly or inside another model.
 */
class ReachableModelsTest {
    private static final Pattern MODEL = Pattern.compile("io\\.permit\\.client\\.model\\.(\\w+)");
    private static final Pattern TYPE =
            Pattern.compile("^\\S.*?\\b(?:class|interface|enum) (io\\.permit\\.\\S+)");

    /** Returns the models that nothing outside the model package leads to. */
    private static Set<String> unreachable(List<String> api) {
        Map<String, Set<String>> named = new TreeMap<>();
        Set<String> roots = new TreeSet<>();
        Set<String> current = roots;
        for (String line : api) {
            Matcher type = TYPE.matcher(line);
            if (type.find()) {
                Matcher model = MODEL.matcher(type.group(1));
                current =
                        model.lookingAt()
                                ? named.computeIfAbsent(model.group(1), name -> new TreeSet<>())
                                : roots;
            }
            Matcher model = MODEL.matcher(line);
            while (model.find()) current.add(model.group(1));
        }
        Set<String> left = new TreeSet<>(named.keySet());
        Deque<String> open = new ArrayDeque<>(roots);
        while (!open.isEmpty()) {
            String name = open.remove();
            if (left.remove(name)) open.addAll(named.get(name));
        }
        return left;
    }

    @Test
    void aPublicMethodLeadsToEveryModel() throws Exception {
        List<String> api = ApiSnapshot.snapshot(SdkClasses.root(), "io.permit.client");
        assertFalse(api.isEmpty());
        assertEquals(
                Set.of(),
                unreachable(api),
                "Hide these in api-specs/specs/models.json. See \"as\" in api-specs/README.md.");
    }

    @Test
    void findsAModelThatOnlyItselfOrAnotherUnusedOneNames() {
        String model = "io.permit.client.model.";
        List<String> api =
                List.of(
                        "public final class io.permit.client.UsersService",
                        "    public " + model + "Used get(java.lang.String)",
                        "public final class " + model + "Part",
                        "public final class " + model + "Unused",
                        "    public static " + model + "Unused$Builder builder()",
                        "    public " + model + "UnusedPart part()",
                        "public static final class " + model + "Unused$Builder",
                        "    public " + model + "Unused build()",
                        "public final class " + model + "UnusedPart",
                        "public final class " + model + "Used",
                        "    public java.util.List<" + model + "Part> parts()");
        assertEquals(Set.of("Unused", "UnusedPart"), unreachable(api));
    }
}
