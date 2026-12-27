package io.permit.specs;

import java.util.List;

/**
 * A class to generate.
 *
 * @param name the name of the class
 * @param words what it is, as the first sentence of its documentation
 * @param earlyAccess whether only early-access operations use it
 * @param values the values of an open enum, or null for a class with fields
 * @param request whether a request can hold it, so that it needs a builder
 * @param reply whether a reply can hold it, so that it needs accessors
 * @param fields the fields of the class, sorted by their JSON names
 * @param required the required fields that the builder takes, in this order
 */
record Model(
        String name,
        String words,
        boolean earlyAccess,
        List<String> values,
        boolean request,
        boolean reply,
        List<Field> fields,
        List<Field> required) {

    /** How a model's text form shows a field. */
    enum Print {
        VALUE,
        REDACTED
    }

    /**
     * A field of a class.
     *
     * @param json the name in JSON
     * @param name the name in Java
     * @param words the name in a sentence
     * @param type the type of its value, or null for a value of any type
     * @param description what models.json and the spec say about it, or a blank text
     * @param required whether it must be there
     * @param nullable whether the spec lets it be null
     * @param clears whether null in a request removes the value
     * @param fallback a Java expression for the value when a reply leaves the field out, or null
     * @param print how the model's text form shows it
     * @param onlySomeCalls whether only some of the calls that return the class return it
     * @param notBlank whether the builder refuses a blank text
     */
    record Field(
            String json,
            String name,
            String words,
            JavaType type,
            String description,
            boolean required,
            boolean nullable,
            boolean clears,
            String fallback,
            Print print,
            boolean onlySomeCalls,
            boolean notBlank) {

        /** Whether a value is always there once a reply is read. */
        boolean present() {
            return type != null && !nullable && (required || fallback != null);
        }

        String suffix() {
            return Character.toUpperCase(name.charAt(0)) + name.substring(1);
        }
    }
}
