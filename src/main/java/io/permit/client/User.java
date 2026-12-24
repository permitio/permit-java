package io.permit.client;

import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The user that a decision is about. It cannot be changed: each {@code with} method returns another
 * user.
 *
 * <pre>{@code
 * User user = User.of("john@acme.com").withAttribute("department", "finance");
 * }</pre>
 */
public final class User {
    private final String key;
    private final @Nullable String firstName;
    private final @Nullable String lastName;
    private final @Nullable String email;
    private final Map<String, @Nullable Object> attributes;

    private User(
            String key,
            @Nullable String firstName,
            @Nullable String lastName,
            @Nullable String email,
            Map<String, @Nullable Object> attributes) {
        this.key = key;
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.attributes = attributes;
    }

    /**
     * Returns a user.
     *
     * @param key the key of the user in Permit, which is sent unchanged
     * @return the user
     * @throws IllegalArgumentException if the key is blank
     */
    public static User of(String key) {
        return new User(Arguments.notBlank("user key", key), null, null, null, Map.of());
    }

    /**
     * Returns this user with a first name. Only your own policy code can read it.
     *
     * @param value the first name
     * @return the new user
     */
    public User withFirstName(String value) {
        Objects.requireNonNull(value, "firstName");
        return new User(key, value, lastName, email, attributes);
    }

    /**
     * Returns this user with a last name. Only your own policy code can read it.
     *
     * @param value the last name
     * @return the new user
     */
    public User withLastName(String value) {
        Objects.requireNonNull(value, "lastName");
        return new User(key, firstName, value, email, attributes);
    }

    /**
     * Returns this user with an email address. Only your own policy code can read it. To change the
     * email that attribute-based rules read, update the user in Permit.
     *
     * @param value the email address
     * @return the new user
     */
    public User withEmail(String value) {
        Objects.requireNonNull(value, "email");
        return new User(key, firstName, lastName, value, attributes);
    }

    /**
     * Returns this user with one more attribute, for attribute-based rules.
     *
     * <p>In the PDP container, the attribute wins over the stored one of the same name, for this
     * decision only. If both are maps, they are merged: a name that the new map leaves out keeps
     * its stored value.
     *
     * @param name the name of the attribute. An attribute that has the name is replaced.
     * @param value a text, number, boolean, list, map or null. Send an ID of more than 18 digits as
     *     text, and not as a number.
     * @return the new user
     * @throws IllegalArgumentException if JSON has no form for the value
     */
    public User withAttribute(String name, @Nullable Object value) {
        Map<String, @Nullable Object> added = new LinkedHashMap<>(attributes);
        added.put(Objects.requireNonNull(name, "name"), value);
        return withAttributes(added);
    }

    /**
     * Returns this user with other attributes, in place of those that were added to it. The PDP
     * still reads the stored attributes that the call does not send.
     *
     * @param values the attributes, whose values are as {@link #withAttribute} says
     * @return the new user
     * @throws IllegalArgumentException if JSON has no form for a value
     */
    public User withAttributes(Map<String, ? extends @Nullable Object> values) {
        return new User(
                key,
                firstName,
                lastName,
                email,
                JsonValues.copyWithAnyNumber("user attributes", values));
    }

    /**
     * Returns the key.
     *
     * @return the key
     */
    public String key() {
        return key;
    }

    /**
     * Returns the first name.
     *
     * @return the first name, or null if it is not set
     */
    public @Nullable String firstName() {
        return firstName;
    }

    /**
     * Returns the last name.
     *
     * @return the last name, or null if it is not set
     */
    public @Nullable String lastName() {
        return lastName;
    }

    /**
     * Returns the email address.
     *
     * @return the email address, or null if it is not set
     */
    public @Nullable String email() {
        return email;
    }

    /**
     * Returns the attributes.
     *
     * @return the attributes, which cannot be changed
     */
    public Map<String, @Nullable Object> attributes() {
        return attributes;
    }

    void write(JsonOutput out) {
        out.beginObject();
        out.field("key", key, JsonOutput::string);
        out.field("first_name", firstName, JsonOutput::string);
        out.field("last_name", lastName, JsonOutput::string);
        out.field("email", email, JsonOutput::string);
        out.field("attributes", attributes.isEmpty() ? null : attributes, JsonOutput::object);
        out.endObject();
    }

    private List<@Nullable Object> values() {
        return Arrays.asList(key, firstName, lastName, email, attributes);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof User that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the key, for a log. Names, the email address and the attributes are not shown. */
    @Override
    public String toString() {
        return new ModelText("User").add("key", key).toString();
    }
}
