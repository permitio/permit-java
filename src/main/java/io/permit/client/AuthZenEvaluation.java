package io.permit.client;

import io.permit.client.internal.json.JsonValues;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A question to the AuthZEN API: may this subject do this action on this resource? */
public final class AuthZenEvaluation {
    private final AuthZenSubject subject;
    private final String action;
    private final AuthZenResource resource;
    private final Map<String, @Nullable Object> context;

    private AuthZenEvaluation(
            AuthZenSubject subject,
            String action,
            AuthZenResource resource,
            Map<String, @Nullable Object> context) {
        this.subject = subject;
        this.action = action;
        this.resource = resource;
        this.context = context;
    }

    /**
     * Returns a question.
     *
     * @param subject who acts
     * @param action the name of the action, such as {@code read}
     * @param resource the object or the resource type
     * @return the question
     * @throws IllegalArgumentException if the action is blank
     */
    public static AuthZenEvaluation of(
            AuthZenSubject subject, String action, AuthZenResource resource) {
        return new AuthZenEvaluation(
                Objects.requireNonNull(subject, "subject"),
                Arguments.notBlank("action", action),
                Objects.requireNonNull(resource, "resource"),
                Map.of());
    }

    /**
     * Returns this question with a context, which the policy can read. It is merged with the
     * context of the client.
     *
     * @param values the context: texts, numbers, booleans, lists, maps and null
     * @return the new question
     * @throws IllegalArgumentException if JSON has no form for a value
     */
    public AuthZenEvaluation withContext(Map<String, ? extends @Nullable Object> values) {
        return new AuthZenEvaluation(
                subject, action, resource, JsonValues.copyWithAnyNumber("context", values));
    }

    /**
     * Returns who acts.
     *
     * @return the subject
     */
    public AuthZenSubject subject() {
        return subject;
    }

    /**
     * Returns the name of the action.
     *
     * @return the action
     */
    public String action() {
        return action;
    }

    /**
     * Returns the resource.
     *
     * @return the resource
     */
    public AuthZenResource resource() {
        return resource;
    }

    /**
     * Returns the context of this question.
     *
     * @return the context, which cannot be changed
     */
    public Map<String, @Nullable Object> context() {
        return context;
    }

    private List<Object> values() {
        return List.of(subject, action, resource, context);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AuthZenEvaluation that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the types and IDs, for a log. The context is not shown. */
    @Override
    public String toString() {
        return new ModelText("AuthZenEvaluation")
                .add("subject", subject)
                .add("action", action)
                .add("resource", resource)
                .toString();
    }
}
