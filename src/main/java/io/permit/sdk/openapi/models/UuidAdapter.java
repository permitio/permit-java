package io.permit.sdk.openapi.models;

import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a UUID with or without dashes, since the API writes ids as 32 hexadecimal digits. Writes
 * it with dashes. Unlike the generated models, this one is written by hand.
 */
class UuidAdapter extends TypeAdapter<UUID> {
    private static final String HEX = "[0-9a-fA-F]";
    private static final Pattern WITHOUT_DASHES =
            Pattern.compile(
                    String.format("(%1$s{8})(%1$s{4})(%1$s{4})(%1$s{4})(%1$s{12})", HEX));
    private static final Pattern WITH_DASHES =
            Pattern.compile(String.format("%1$s{8}(-%1$s{4}){3}-%1$s{12}", HEX));

    @Override
    public void write(JsonWriter out, UUID value) throws IOException {
        out.value(value.toString());
    }

    @Override
    public UUID read(JsonReader in) throws IOException {
        String path = in.getPath();
        String text = in.nextString();
        Matcher digits = WITHOUT_DASHES.matcher(text);
        String id = digits.matches() ? digits.replaceFirst("$1-$2-$3-$4-$5") : text;
        if (!WITH_DASHES.matcher(id).matches()) {
            throw new JsonSyntaxException(
                    "Expected a UUID at path " + path + ", but got '" + text + "'");
        }
        return UUID.fromString(id);
    }
}
