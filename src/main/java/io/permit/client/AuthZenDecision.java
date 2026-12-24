package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** The answer to an {@link AuthZenEvaluation}. */
public final class AuthZenDecision {
    private final boolean decision;
    private final Map<String, @Nullable Object> context;

    AuthZenDecision(JsonInput in) {
        Boolean readDecision = null;
        Map<String, @Nullable Object> readContext = null;
        in.beginObject("AuthZenDecision");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "decision" -> readDecision = in.read(JsonInput::bool);
                case "context" -> readContext = in.nullable(JsonInput::object);
                default -> in.skip();
            }
        }
        decision = in.required("decision", readDecision);
        context = readContext == null ? Map.of() : readContext;
        in.endObject();
    }

    /**
     * Returns the decision.
     *
     * @return true if the PDP allows the action, and false if it denies it
     */
    public boolean decision() {
        return decision;
    }

    /**
     * Returns what the PDP adds to the decision, such as the reason. Its content can change with
     * the version of the PDP, so do not decide by it.
     *
     * @return the context, which cannot be changed. It is empty if the reply has none.
     */
    public Map<String, @Nullable Object> context() {
        return context;
    }

    private List<Object> values() {
        return List.of(decision, context);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AuthZenDecision that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    /** Returns the decision, for a log. The context is not shown. */
    @Override
    public String toString() {
        return new ModelText("AuthZenDecision").add("decision", decision).toString();
    }
}
