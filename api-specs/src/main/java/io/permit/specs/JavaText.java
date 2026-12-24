package io.permit.specs;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns text of a spec into Java string literals, names and Javadoc. */
final class JavaText {
    private static final Pattern CODE = Pattern.compile("`([^`\\n]+)`");

    private JavaText() {}

    static String literal(String text) {
        StringBuilder literal = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                literal.append('\\').append(c);
            } else if (c < ' ' || c > '~') {
                literal.append(String.format("\\u%04x", (int) c));
            } else {
                literal.append(c);
            }
        }
        return literal.append('"').toString();
    }

    /** Returns the name of the constant for a value, such as LEVEL_1 or USER_MANAGEMENT. */
    static String constant(String value) {
        String name =
                value.replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                        .replaceAll("[^A-Za-z0-9]+", "_")
                        .toUpperCase();
        return name.matches("[0-9].*") ? "_" + name : name;
    }

    /**
     * Returns a description as the paragraphs of a Javadoc comment. The text of a spec is not HTML,
     * so every character that Javadoc gives a meaning to is escaped.
     */
    static List<String> paragraphs(String description) {
        List<String> paragraphs = new ArrayList<>();
        if (description.chars().noneMatch(Character::isLetter)) return paragraphs;
        for (String paragraph : description.strip().split("\\n\\s*\\n")) {
            String text = paragraph.replaceAll("\\s+", " ").strip();
            StringBuilder html = new StringBuilder();
            Matcher code = CODE.matcher(text);
            int end = 0;
            while (code.find()) {
                html.append(escape(text.substring(end, code.start())));
                html.append(code(code.group(1)));
                end = code.end();
            }
            html.append(escape(text.substring(end)));
            String first = html.substring(0, 1).toUpperCase();
            String sentence = first + html.substring(1);
            paragraphs.add(sentence.matches(".*[.!?:]") ? sentence : sentence + ".");
        }
        return paragraphs;
    }

    private static String code(String text) {
        int depth = 0;
        for (char c : text.toCharArray()) {
            if (c == '{') depth++;
            if (c == '}' && --depth < 0) break;
        }
        boolean plain = depth == 0 && !text.contains("*/") && !text.contains("@");
        return plain ? "{@code " + text + "}" : "<code>" + escape(text) + "</code>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("@", "&#64;")
                .replace("*/", "*&#47;")
                .replace("\\", "&#92;");
    }
}
