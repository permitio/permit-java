package io.permit.client;

import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The addresses of the AuthZEN API, as the PDP writes them. Behind a proxy they can have another
 * scheme or host than the PDP URL of the client, which never sends anything to them.
 */
public final class AuthZenMetadata {
    private final String policyDecisionPoint;
    private final String accessEvaluationEndpoint;
    private final String accessEvaluationsEndpoint;
    private final String searchSubjectEndpoint;
    private final String searchActionEndpoint;
    private final String searchResourceEndpoint;

    AuthZenMetadata(JsonInput in) {
        String pdp = null;
        String evaluation = null;
        String evaluations = null;
        String subject = null;
        String action = null;
        String resource = null;
        in.beginObject("AuthZenMetadata");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "policy_decision_point" -> pdp = in.read(JsonInput::string);
                case "access_evaluation_endpoint" -> evaluation = in.read(JsonInput::string);
                case "access_evaluations_endpoint" -> evaluations = in.read(JsonInput::string);
                case "search_subject_endpoint" -> subject = in.read(JsonInput::string);
                case "search_action_endpoint" -> action = in.read(JsonInput::string);
                case "search_resource_endpoint" -> resource = in.read(JsonInput::string);
                default -> in.skip();
            }
        }
        policyDecisionPoint = in.required("policy_decision_point", pdp);
        accessEvaluationEndpoint = in.required("access_evaluation_endpoint", evaluation);
        accessEvaluationsEndpoint = in.required("access_evaluations_endpoint", evaluations);
        searchSubjectEndpoint = in.required("search_subject_endpoint", subject);
        searchActionEndpoint = in.required("search_action_endpoint", action);
        searchResourceEndpoint = in.required("search_resource_endpoint", resource);
        in.endObject();
    }

    /**
     * Returns the URL of the PDP.
     *
     * @return the URL
     */
    public String policyDecisionPoint() {
        return policyDecisionPoint;
    }

    /**
     * Returns the URL for one evaluation.
     *
     * @return the URL
     */
    public String accessEvaluationEndpoint() {
        return accessEvaluationEndpoint;
    }

    /**
     * Returns the URL for several evaluations.
     *
     * @return the URL
     */
    public String accessEvaluationsEndpoint() {
        return accessEvaluationsEndpoint;
    }

    /**
     * Returns the URL to search for subjects.
     *
     * @return the URL
     */
    public String searchSubjectEndpoint() {
        return searchSubjectEndpoint;
    }

    /**
     * Returns the URL to search for actions.
     *
     * @return the URL
     */
    public String searchActionEndpoint() {
        return searchActionEndpoint;
    }

    /**
     * Returns the URL to search for resources.
     *
     * @return the URL
     */
    public String searchResourceEndpoint() {
        return searchResourceEndpoint;
    }

    private List<String> values() {
        return List.of(
                policyDecisionPoint,
                accessEvaluationEndpoint,
                accessEvaluationsEndpoint,
                searchSubjectEndpoint,
                searchActionEndpoint,
                searchResourceEndpoint);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AuthZenMetadata that && values().equals(that.values());
    }

    @Override
    public int hashCode() {
        return values().hashCode();
    }

    @Override
    public String toString() {
        return new ModelText("AuthZenMetadata")
                .add("policyDecisionPoint", policyDecisionPoint)
                .add("accessEvaluationEndpoint", accessEvaluationEndpoint)
                .add("accessEvaluationsEndpoint", accessEvaluationsEndpoint)
                .add("searchSubjectEndpoint", searchSubjectEndpoint)
                .add("searchActionEndpoint", searchActionEndpoint)
                .add("searchResourceEndpoint", searchResourceEndpoint)
                .toString();
    }
}
