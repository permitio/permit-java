package io.permit.client.internal.json;

import org.jspecify.annotations.Nullable;

import java.util.StringJoiner;
import java.util.regex.Pattern;

/** Builds the text that a model prints, such as {@code UserCreate{key=anna}}. */
public final class ModelText {
    private static final String REDACTED = "[REDACTED]";

    // A line break in a reply could forge a line in the application's log.
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]+");

    private final StringJoiner text;

    /**
     * Starts the text.
     *
     * @param model the name of the model
     */
    public ModelText(String model) {
        text = new StringJoiner(", ", model + "{", "}");
    }

    /**
     * Adds a field that has a value.
     *
     * @param field the name of the field
     * @param value the value, or null to leave the field out
     * @return this text
     */
    public ModelText add(String field, @Nullable Object value) {
        return add(field, value, false);
    }

    /**
     * Adds a field that a caller can clear.
     *
     * @param field the name of the field
     * @param value the value, or null if there is none
     * @param clear whether the field is cleared if there is no value
     * @return this text
     */
    public ModelText add(String field, @Nullable Object value, boolean clear) {
        if (value != null || clear) text.add(field + "=" + oneLine(String.valueOf(value)));
        return this;
    }

    /**
     * Adds a field that can hold a credential, without its value.
     *
     * @param field the name of the field
     * @param value the value, or null to leave the field out
     * @return this text
     */
    public ModelText redact(String field, @Nullable Object value) {
        return redact(field, value, false);
    }

    /**
     * Adds a field that can hold a credential and that a caller can clear, without its value.
     *
     * @param field the name of the field
     * @param value the value, or null if there is none
     * @param clear whether the field is cleared if there is no value
     * @return this text
     */
    public ModelText redact(String field, @Nullable Object value, boolean clear) {
        return add(field, hidden(value), clear);
    }

    /**
     * Returns what to print for a value that can hold a credential or personal data.
     *
     * @param value the value, or null if there is none
     * @return a marker, or null if there is no value
     */
    public static @Nullable String hidden(@Nullable Object value) {
        return value == null ? null : REDACTED;
    }

    /**
     * Returns text with a space in place of line breaks and other control characters.
     *
     * @param text any text
     * @return the text on one line
     */
    public static String oneLine(String text) {
        return CONTROL.matcher(text).replaceAll(" ");
    }

    @Override
    public String toString() {
        return text.toString();
    }
}
