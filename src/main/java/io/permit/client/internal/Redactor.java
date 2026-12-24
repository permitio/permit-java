package io.permit.client.internal;

import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Removes credentials from text that came from a reply, an exception or the environment. It finds
 * exact, JSON-escaped and percent-encoded copies of a credential, and no copies changed in another
 * way.
 */
public final class Redactor {
    private static final int MAX_LENGTH = 1024;
    private static final String CUT = "...";

    /** About the most characters of a JSON value. */
    private static final int MAX_JSON_LENGTH = 64_000;

    /** A deeper value could not be serialized on a thread with a small stack. */
    private static final int MAX_JSON_DEPTH = 50;

    /** The most zeros that an exponent can add to the digits in which a secret is searched. */
    private static final int MAX_ZEROS = 1000;

    // A shorter key is a placeholder, and replacing it would garble unrelated text.
    private static final int MIN_SECRET_LENGTH = 8;

    private static final Pattern PERMIT_KEY = Pattern.compile("permit_key_[A-Za-z0-9_-]+");

    // The lookahead leaves the bracket of a marker to the last part, which replaces the marker.
    private static final Pattern AUTHORIZATION =
            Pattern.compile(
                    "(?i)(?:(authorization[\"']?\\s*[:=]\\s*[\\[\"']*(?!REDACTED]))"
                            + "(?:(?:bearer|basic|token|api-?key)\\s+)?"
                            + "|(\\bbearer\\s+)(?:(?:bearer|basic)\\s+)?)[^\\s\"',;]+");

    private static final Pattern AUTHORIZATION_NAME =
            Pattern.compile("(?i)authorization[^\\p{L}\\p{N}]*$");

    private final Set<String> secrets;
    private final @Nullable Pattern anySecret;

    /**
     * Creates a redactor for one client.
     *
     * @param secret the client's API key
     */
    public Redactor(Secret secret) {
        this(isLongEnough(secret.reveal()) ? Set.of(secret.reveal()) : Set.of());
    }

    /** Returns whether a value is too long to be a placeholder or an ordinary short text. */
    static boolean isLongEnough(String secret) {
        return secret.length() >= MIN_SECRET_LENGTH;
    }

    private Redactor(Set<String> secrets) {
        this.secrets = secrets;
        this.anySecret = secrets.isEmpty() ? null : anyOf(secrets);
    }

    /**
     * Returns a redactor that also removes the secrets of one call, however short they are.
     *
     * @param more the secrets
     * @return the redactor
     */
    public Redactor with(Set<String> more) {
        if (more.isEmpty()) return this;
        Set<String> all = new HashSet<>(secrets);
        all.addAll(more);
        return new Redactor(all);
    }

    /** Returns a pattern that finds each secret as it is, inside a JSON string and in a URL. */
    private static Pattern anyOf(Set<String> secrets) {
        Set<String> forms = new HashSet<>();
        for (String secret : secrets) {
            forms.add(secret);
            String json = JsonOutput.write(secret, (out, value) -> out.string(value));
            forms.add(json.substring(1, json.length() - 1));
            String encoded = PercentEncoder.encode(secret);
            if (encoded != null) forms.add(encoded);
            // The text is searched on one line, where a line break in the secret is a space too.
            String oneLine = ModelText.oneLine(secret);
            if (!oneLine.isBlank()) forms.add(oneLine);
        }
        // The longest comes first, so that a secret inside another one leaves nothing of it.
        return Pattern.compile(
                forms.stream()
                        .sorted(Comparator.comparingInt(String::length).reversed())
                        .map(Pattern::quote)
                        .collect(Collectors.joining("|")));
    }

    /**
     * Returns text on one line, without credentials, and at most 1,024 characters long.
     *
     * @param text any text
     * @return the text to show
     */
    public String clean(String text) {
        // Join the lines first, which can make a credential whole that a server wrapped at a space.
        // Cut last, so that the cut cannot leave a part of a credential.
        String cleaned = redact(ModelText.oneLine(text)).strip();
        if (cleaned.length() <= MAX_LENGTH) return cleaned;
        int end = MAX_LENGTH - CUT.length();
        if (Character.isHighSurrogate(cleaned.charAt(end - 1))) end--;
        return cleaned.substring(0, end) + CUT;
    }

    /**
     * Returns a copy of a JSON value with every text, name and number in it cleaned as {@link
     * #clean} does. Of a value with more than about 64,000 characters, it leaves out the last list
     * items and map entries, and never only a part of a list item. A list or map that is more than
     * 50 levels deep becomes the text {@code ...}.
     *
     * @param value a value that {@link io.permit.client.internal.json.JsonInput#value()} gives
     * @return the copy, which cannot be changed. A number that holds a credential becomes a text.
     */
    public @Nullable Object cleanJson(@Nullable Object value) {
        return new JsonCopy().copy(value);
    }

    private final class JsonCopy {
        private int left = MAX_JSON_LENGTH;
        private int depth;

        @Nullable Object copy(@Nullable Object value) {
            left -= 2;
            if (value == null || value instanceof Boolean) return value;
            if (value instanceof Number number) return copy(number);
            if (!(value instanceof Map || value instanceof List)) {
                String cleaned = clean(value.toString());
                left -= cleaned.length();
                return cleaned;
            }
            if (depth == MAX_JSON_DEPTH) return CUT;
            depth++;
            Object copy =
                    value instanceof Map<?, ?> members ? copy(members) : copy((List<?>) value);
            depth--;
            return copy;
        }

        private Object copy(Number number) {
            String text = number.toString();
            left -= text.length();
            return isClean(text) && isClean(digits(number)) ? number : Secret.MARKER;
        }

        /** Returns all digits. The text of 1234567000 can be 1.234567E+9, without the zeros. */
        private static String digits(Number number) {
            if (!(number instanceof BigDecimal decimal)) return number.toString();
            long zeros = Math.min(MAX_ZEROS, Math.max(0, -(long) decimal.scale()));
            return decimal.unscaledValue() + "0".repeat((int) zeros);
        }

        private boolean isClean(String text) {
            return redact(text).equals(text);
        }

        private Map<String, @Nullable Object> copy(Map<?, ?> members) {
            Map<String, @Nullable Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> member : members.entrySet()) {
                if (left < 0) break;
                String name = String.valueOf(member.getKey());
                String cleaned = clean(name);
                left -= cleaned.length();
                // In a text, the name and the value are together, and clean finds this itself.
                boolean hidden = AUTHORIZATION_NAME.matcher(name).find();
                copy.put(cleaned, hidden ? Secret.MARKER : copy(member.getValue()));
            }
            return Collections.unmodifiableMap(copy);
        }

        private List<@Nullable Object> copy(List<?> items) {
            List<@Nullable Object> copy = new ArrayList<>();
            for (Object item : items) {
                Object cleaned = copy(item);
                if (left < 0) break;
                copy.add(cleaned);
            }
            return Collections.unmodifiableList(copy);
        }
    }

    /**
     * Returns whether an exception can be the cause of a public one: no text in it, its causes or
     * its suppressed exceptions holds a credential or a control character, and each is a JDK type.
     * Other types can hold a request or an object that Java cannot serialize.
     *
     * @param failure the exception to inspect
     * @return whether to keep it
     */
    public boolean isSafeCause(Throwable failure) {
        return isSafeCause(failure, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private boolean isSafeCause(Throwable failure, Set<Throwable> seen) {
        if (!seen.add(failure)) return true;
        String text = failure.toString();
        if (!isJdkType(failure) || !text.equals(ModelText.oneLine(redact(text)))) return false;
        Throwable cause = failure.getCause();
        if (cause != null && !isSafeCause(cause, seen)) return false;
        for (Throwable suppressed : failure.getSuppressed()) {
            if (!isSafeCause(suppressed, seen)) return false;
        }
        return true;
    }

    private static boolean isJdkType(Throwable failure) {
        String module = failure.getClass().getModule().getName();
        return module != null && (module.startsWith("java.") || module.startsWith("jdk."));
    }

    private String redact(String text) {
        String result = text;
        if (anySecret != null) result = anySecret.matcher(result).replaceAll(Secret.MARKER);
        result = PERMIT_KEY.matcher(result).replaceAll(Secret.MARKER);
        // Only one of the two groups has a text, and the other one adds nothing.
        return AUTHORIZATION.matcher(result).replaceAll("$1$2" + Secret.MARKER);
    }
}
