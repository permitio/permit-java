package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.JsonValues;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The AuthZEN Authorization API of the PDP, for an application that already uses its terms. {@link
 * Permit#check} and the other methods of {@link Permit} ask the same PDP.
 *
 * <p>Every request sends the context of the client, {@link Permit.Builder#context}. None sends its
 * default tenant: name the tenant with {@link AuthZenResource#inTenant}.
 *
 * <p>The searches read every page and return all results. One timeout covers all pages.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/AuthZenExample.java">AuthZenExample</a>
 */
public final class AuthZenService {
    private static final Route METADATA =
            new Route("authzen_metadata", "GET", "/.well-known/authzen-configuration");
    private static final Route EVALUATION =
            Decisions.route("authzen_evaluation", "/access/v1/evaluation");
    private static final Route EVALUATIONS =
            Decisions.route("authzen_evaluations", "/access/v1/evaluations");
    private static final Route SUBJECTS =
            Decisions.route("authzen_search_subjects", "/access/v1/search/subject");
    private static final Route RESOURCES =
            Decisions.route("authzen_search_resources", "/access/v1/search/resource");
    private static final Route ACTIONS =
            Decisions.route("authzen_search_actions", "/access/v1/search/action");

    private final Caller pdp;
    private final Decisions.Shared shared;

    AuthZenService(Caller pdp, Decisions.Shared shared) {
        this.pdp = pdp;
        this.shared = shared;
    }

    /**
     * Returns the addresses of the API, as the PDP writes them. The cloud PDP answers this without
     * checking the API key.
     *
     * @return the addresses
     * @throws PermitException if the call fails
     */
    public AuthZenMetadata metadata() {
        return pdp.call(Call.of(METADATA), AuthZenMetadata::new);
    }

    /**
     * Returns whether a subject may do an action on a resource.
     *
     * <pre>{@code
     * AuthZenResource budget = AuthZenResource.of("document", "budget").inTenant("acme");
     * boolean allowed = permit.authZen()
     *         .evaluation(AuthZenEvaluation.of(AuthZenSubject.of("user", "john"), "read", budget))
     *         .decision();
     * }</pre>
     *
     * @param evaluation the question
     * @return the decision. Every failure throws.
     * @throws UnexpectedResponseException if the reply is not a decision
     * @throws PermitException if the call fails for another reason
     */
    public AuthZenDecision evaluation(AuthZenEvaluation evaluation) {
        String body = JsonOutput.write(evaluation, this::write);
        return pdp.call(Call.of(EVALUATION).withBody(body), AuthZenDecision::new);
    }

    /**
     * Asks several questions with one request.
     *
     * @param evaluations the questions. Without any, the call sends nothing.
     * @return one decision for each question, in the same order. The list cannot be changed.
     * @throws UnexpectedResponseException if the reply does not have one decision for each question
     * @throws PermitException if the call fails for another reason
     */
    public List<AuthZenDecision> evaluations(List<AuthZenEvaluation> evaluations) {
        List<AuthZenEvaluation> sent = List.copyOf(evaluations);
        if (sent.isEmpty()) {
            pdp.requireOpen();
            return List.of();
        }
        String body =
                JsonOutput.write(
                        sent,
                        (out, value) -> {
                            out.beginObject();
                            out.field("evaluations", value, JsonOutput.list(this::write));
                            out.endObject();
                        });
        return pdp.call(Call.of(EVALUATIONS).withBody(body), in -> readDecisions(in, sent.size()));
    }

    /**
     * Returns the subjects who may do an action on a resource.
     *
     * <p>The PDP finds users, whatever the type is, and nobody for a resource without a tenant.
     * Name it with {@link AuthZenResource#inTenant}. The PDP container finds a user whom only an
     * attribute-based rule allows if the context has {@code enable_abac_authorized_users} set to
     * true. The cloud PDP never does.
     *
     * @param subjectType the type of the subjects, such as {@code user}
     * @param action the name of the action
     * @param resource the object or the resource type
     * @return the subjects, or an empty list. The list cannot be changed.
     * @throws IllegalArgumentException if the type or the action is blank
     * @throws UnexpectedResponseException if the reply is not a list of subjects
     * @throws PermitException if the call fails for another reason
     */
    public List<AuthZenSubject> searchSubjects(
            String subjectType, String action, AuthZenResource resource) {
        return searchSubjects(subjectType, action, resource, Map.of());
    }

    /**
     * Returns the subjects who may do an action on a resource, in a context.
     *
     * @param subjectType the type of the subjects, such as {@code user}
     * @param action the name of the action
     * @param resource the object or the resource type
     * @param context what the policy can read, merged with {@link Permit.Builder#context}
     * @return the subjects, or an empty list. The list cannot be changed.
     * @throws IllegalArgumentException if the type or the action is blank, or JSON has no form for
     *     a value of the context
     * @throws UnexpectedResponseException if the reply is not a list of subjects
     * @throws PermitException if the call fails for another reason
     * @see #searchSubjects(String, String, AuthZenResource)
     */
    public List<AuthZenSubject> searchSubjects(
            String subjectType,
            String action,
            AuthZenResource resource,
            Map<String, ? extends @Nullable Object> context) {
        Arguments.notBlank("subject type", subjectType);
        Arguments.notBlank("action", action);
        Objects.requireNonNull(resource, "resource");
        return search(
                SUBJECTS,
                AuthZenSubject::new,
                context,
                out -> {
                    out.field("subject", subjectType, AuthZenService::writeType);
                    out.field("action", action, AuthZenService::writeAction);
                    out.field("resource", resource, (output, value) -> value.write(output));
                });
    }

    /**
     * Returns the objects of a type on which a subject has a role.
     *
     * <p>This is not a decision. The PDP does not look at the action: it finds each object on which
     * the subject has a role, whatever the role allows, and none that only a role in the tenant
     * allows. Ask {@link #evaluations} about the objects before you allow anything.
     *
     * <p>A result does not name the tenant of the object, and an evaluation needs it. Name it with
     * {@link AuthZenResource#inTenant} first. {@link Permit#getUserPermissions} names the tenant of
     * each object.
     *
     * <p>The properties of a result are the stored attributes of the object. One that is called
     * {@code tenant} is left out, because an evaluation would take it for the tenant.
     *
     * <p>An evaluation of a result sends these properties. In the PDP container, they win over the
     * attributes that the object has by then, and over those that your own policy code sets. Two
     * maps under one name are merged. To decide without them, call {@code withProperties(Map.of())}
     * on the result first.
     *
     * @param subject who acts
     * @param action the name of the action, which AuthZEN requires
     * @param resourceType the key of the resource type, such as {@code document}
     * @return the objects, or an empty list. The list cannot be changed.
     * @throws IllegalArgumentException if the action or the type is blank, or the type holds a
     *     colon
     * @throws UnexpectedResponseException if the reply is not a list of objects
     * @throws PermitException if the call fails for another reason
     */
    public List<AuthZenResource> searchResources(
            AuthZenSubject subject, String action, String resourceType) {
        return searchResources(subject, action, resourceType, Map.of());
    }

    /**
     * Returns the objects of a type on which a subject has a role, in a context. This is not a
     * decision.
     *
     * @param subject who acts
     * @param action the name of the action, which AuthZEN requires
     * @param resourceType the key of the resource type, such as {@code document}
     * @param context what the policy can read, merged with {@link Permit.Builder#context}
     * @return the objects, or an empty list. The list cannot be changed.
     * @throws IllegalArgumentException if the action or the type is blank, the type holds a colon,
     *     or JSON has no form for a value of the context
     * @throws UnexpectedResponseException if the reply is not a list of objects
     * @throws PermitException if the call fails for another reason
     * @see #searchResources(AuthZenSubject, String, String)
     */
    public List<AuthZenResource> searchResources(
            AuthZenSubject subject,
            String action,
            String resourceType,
            Map<String, ? extends @Nullable Object> context) {
        Objects.requireNonNull(subject, "subject");
        Arguments.notBlank("action", action);
        Arguments.resourceType(resourceType);
        return search(
                RESOURCES,
                AuthZenResource::new,
                context,
                out -> {
                    out.field("subject", subject, (output, value) -> value.write(output));
                    out.field("action", action, AuthZenService::writeAction);
                    out.field("resource", resourceType, AuthZenService::writeType);
                });
    }

    /**
     * Returns the actions that the roles of a subject on a resource allow. The PDP leaves out what
     * a role in the tenant allows.
     *
     * <p>For a whole type, the result has each action that the subject may do on at least one
     * object of the type. Ask {@link #evaluation} about an object before you allow anything on it.
     *
     * <p>Pass a resource without a tenant here, because the PDP container can find nothing with
     * one. An evaluation needs it.
     *
     * @param subject who acts
     * @param resource the object or the resource type
     * @return the actions, each with its resource type, such as {@code document:read}, or an empty
     *     list. An evaluation takes only the part after the colon. The list cannot be changed.
     * @throws UnexpectedResponseException if the reply is not a list of actions
     * @throws PermitException if the call fails for another reason
     */
    public List<String> searchActions(AuthZenSubject subject, AuthZenResource resource) {
        return searchActions(subject, resource, Map.of());
    }

    /**
     * Returns the actions that the roles of a subject on a resource allow, in a context.
     *
     * @param subject who acts
     * @param resource the object or the resource type
     * @param context what the policy can read, merged with {@link Permit.Builder#context}
     * @return the actions, each with its resource type, such as {@code document:read}, or an empty
     *     list. The list cannot be changed.
     * @throws IllegalArgumentException if JSON has no form for a value of the context
     * @throws UnexpectedResponseException if the reply is not a list of actions
     * @throws PermitException if the call fails for another reason
     * @see #searchActions(AuthZenSubject, AuthZenResource)
     */
    public List<String> searchActions(
            AuthZenSubject subject,
            AuthZenResource resource,
            Map<String, ? extends @Nullable Object> context) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(resource, "resource");
        return search(
                ACTIONS,
                AuthZenService::readAction,
                context,
                out -> {
                    out.field("subject", subject, (output, value) -> value.write(output));
                    out.field("resource", resource, (output, value) -> value.write(output));
                });
    }

    // Requests

    private void write(JsonOutput out, AuthZenEvaluation evaluation) {
        out.beginObject();
        out.field("subject", evaluation.subject(), (output, value) -> value.write(output));
        out.field("action", evaluation.action(), AuthZenService::writeAction);
        out.field("resource", evaluation.resource(), (output, value) -> value.write(output));
        shared.writeContext(out, evaluation.context());
        out.endObject();
    }

    private static void writeAction(JsonOutput out, String action) {
        out.beginObject();
        out.field("name", action, JsonOutput::string);
        out.endObject();
    }

    private static void writeType(JsonOutput out, String type) {
        out.beginObject();
        out.field("type", type, JsonOutput::string);
        out.endObject();
    }

    private <T> List<T> search(
            Route route,
            JsonInput.Decoder<T> result,
            Map<String, ? extends @Nullable Object> context,
            Consumer<JsonOutput> question) {
        Map<String, @Nullable Object> own = JsonValues.copyWithAnyNumber("context", context);
        List<T> found = new ArrayList<>();
        Set<String> tokens = new HashSet<>();
        String token = null;
        pdp.requireOpen();
        long start = System.nanoTime();
        do {
            String body =
                    JsonOutput.write(
                            new PageRequest(token),
                            (out, page) -> {
                                out.beginObject();
                                question.accept(out);
                                shared.writeContext(out, own);
                                if (page.token() != null)
                                    out.field("page", page, PageRequest::write);
                                out.endObject();
                            });
            Results<T> page =
                    pdp.callSince(
                            start,
                            Call.of(route).withBody(body),
                            in -> readResults(in, result, tokens));
            found.addAll(page.items());
            token = page.nextToken();
        } while (token != null);
        return List.copyOf(found);
    }

    private record PageRequest(@Nullable String token) {
        static void write(JsonOutput out, PageRequest page) {
            out.beginObject();
            out.field("next_token", page.token(), JsonOutput::string);
            out.endObject();
        }
    }

    // Replies

    private static List<AuthZenDecision> readDecisions(JsonInput in, int questions) {
        List<AuthZenDecision> found =
                JsonInput.field(
                                "AuthZenDecisions",
                                "evaluations",
                                JsonInput.list(AuthZenDecision::new))
                        .decode(in);
        if (found.size() != questions) {
            throw new JsonFormatException(
                    "the reply has " + found.size() + " decisions for " + questions + " questions");
        }
        return found;
    }

    private static String readAction(JsonInput in) {
        return JsonInput.field("AuthZenAction", "name", JsonInput::string).decode(in);
    }

    private record Results<T>(List<T> items, @Nullable String nextToken) {}

    /** Reads a page. A token that an earlier page had would make the search endless. */
    private static <T> Results<T> readResults(
            JsonInput in, JsonInput.Decoder<T> result, Set<String> tokens) {
        List<T> items = null;
        String token = null;
        in.beginObject("AuthZenResults");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "results" -> items = in.read(JsonInput.list(result));
                case "page" -> token = in.nullable(AuthZenService::readNextToken);
                default -> in.skip();
            }
        }
        List<T> found = in.required("results", items);
        in.endObject();
        if (token == null || token.isEmpty()) return new Results<>(found, null);
        if (!tokens.add(token)) {
            throw new JsonFormatException("the reply names a next page that it named before");
        }
        return new Results<>(found, token);
    }

    /** Returns the token of the next page. It is empty on the last page, as in AuthZEN. */
    private static String readNextToken(JsonInput in) {
        String token = null;
        in.beginObject("AuthZenPage");
        while (in.hasNext()) {
            if (in.nextName().equals("next_token")) {
                token = in.nullable(JsonInput::string);
            } else {
                in.skip();
            }
        }
        in.endObject();
        return token == null ? "" : token;
    }
}
