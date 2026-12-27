package io.permit.client;

import io.permit.client.internal.Endpoint;
import io.permit.client.internal.ErrorBody;
import io.permit.client.internal.NoReplyException;
import io.permit.client.internal.Redactor;
import io.permit.client.internal.Reply;
import io.permit.client.internal.RetryAfter;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonFormatException;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

/** Creates every exception for a failed call to one endpoint, without credentials. */
final class Failures {
    private static final String CONTAINER_ONLY =
            "Only the PDP container serves this call. The cloud PDP does not";
    private static final String ALL_TENANTS = "check_in_all_tenants";
    private static final String ALL_TENANTS_ELSEWHERE =
            ". There, getUserPermissions without tenants returns the user's permissions in every"
                    + " tenant";

    private static final String APPROVAL = "approve_user_invite";
    private static final String APPROVAL_REFUSED =
            "Check that the invite is not approved already, and that the email is that of the"
                    + " invite";

    /** What the API answers for a path without a route, and also for some objects. */
    private static final ErrorBody UNKNOWN_PATH =
            new ErrorBody(null, null, null, "Not Found", List.of(), null);

    private static final int MAX_LISTED_FIELDS = 10;

    private final Endpoint endpoint;
    private final Redactor redactor;
    private final InstantSource clock;

    Failures(Endpoint endpoint, InstantSource clock) {
        this(endpoint, endpoint.redactor(), clock);
    }

    private Failures(Endpoint endpoint, Redactor redactor, InstantSource clock) {
        this.endpoint = endpoint;
        this.redactor = redactor;
        this.clock = clock;
    }

    /** Returns failures that also leave out the credentials of one call. */
    Failures without(Set<String> secrets) {
        return secrets.isEmpty() ? this : new Failures(endpoint, redactor.with(secrets), clock);
    }

    /** Returns the exception for a reply whose status is not in 200 to 299. */
    PermitApiException errorReply(Route route, Reply reply) {
        return errorReply(
                route, reply.status(), reply.errorText(), reply.requestId(), reply.retryAfter());
    }

    /** Returns the exception for a reply with a body that the SDK cannot use. */
    UnexpectedResponseException unexpectedReply(
            Route route, Reply reply, JsonFormatException failure) {
        String why = Objects.requireNonNullElse(failure.getMessage(), "the body is not valid");
        return unexpectedReply(route, reply.status(), reply.requestId(), why);
    }

    /** Returns the exception for a call that ended without a complete reply. */
    PermitConnectionException noReply(Route route, NoReplyException failure, Duration limit) {
        return switch (failure.reason()) {
            case CONNECTION -> noReply(route, failure.failure());
            case PROXY_PASSWORD ->
                    stopped(
                            route,
                            "a proxy asked for a password (status 407, see"
                                    + " Permit.Builder.httpClient)");
            case TIMEOUT -> timeout(route, limit);
            case INTERRUPTED -> stopped(route, "the thread was interrupted");
            case CLOSED -> stopped(route, "the client was closed");
        };
    }

    /** Returns the exception for a reply with this status, body and headers. */
    PermitApiException errorReply(
            Route route,
            int status,
            String body,
            @Nullable String requestIdHeader,
            @Nullable String retryAfterHeader) {
        ErrorBody error = ErrorBody.parse(body);
        List<ValidationException.FieldError> fields =
                error.fields().stream()
                        .map(field ->
                                new ValidationException.FieldError(
                                        redactor.clean(field.location()),
                                        redactor.clean(field.message()),
                                        clean(field.type())))
                        .toList();
        String detail = clean(error.message());
        if (detail == null) {
            detail = fields.isEmpty() ? clean(error.title()) : summary(fields);
        } else if (!fields.isEmpty()) {
            detail = redactor.clean(detail + " " + summary(fields));
        }
        String requestId = clean(error.id());
        // The text can have the email address of the invite, which the request does not have.
        boolean isPrivate = status == 400 && route.operation().equals(APPROVAL);
        String hint = endpoint.isPdp() ? pdpHint(route, status, body) : apiHint(status, error);
        PermitApiException.Reply reply =
                new PermitApiException.Reply(
                        route.operation(),
                        status,
                        clean(error.code()),
                        detail,
                        requestId == null ? clean(requestIdHeader) : requestId,
                        redactor.cleanJson(error.additionalInfo()),
                        isPrivate ? APPROVAL_REFUSED : hint,
                        isPrivate);
        return switch (status) {
            case 401 -> new UnauthorizedException(reply);
            case 403 -> new ForbiddenException(reply);
            case 404 -> new NotFoundException(reply);
            case 409 -> new ConflictException(reply);
            case 422 -> new ValidationException(reply, fields);
            case 429 ->
                    new RateLimitedException(
                            reply, RetryAfter.parse(retryAfterHeader, clock.instant()));
            default ->
                    status >= 500 && status <= 599
                            ? new ServerException(reply)
                            : new PermitApiException(reply);
        };
    }

    /**
     * Returns the exception for a success status with content that the SDK cannot use.
     *
     * @param why what is wrong, in the SDK's own words. It can name a field of the reply.
     */
    UnexpectedResponseException unexpectedReply(
            Route route, int status, @Nullable String requestIdHeader, String why) {
        return new UnexpectedResponseException(
                route.operation(),
                status,
                clean(requestIdHeader),
                "unexpected reply with status "
                        + status
                        + " from "
                        + server()
                        + ": "
                        + redactor.clean(why));
    }

    /** Returns the exception for a request that got no complete reply. */
    PermitConnectionException noReply(Route route, Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String reason = cause.getClass().getSimpleName();
        if (cause.getMessage() != null) reason += ": " + redactor.clean(cause.getMessage());
        return new PermitConnectionException(
                route.operation(),
                "no reply from " + server() + " (" + reason + "). " + whatToCheck(cause),
                redactor.isSafeCause(cause) ? cause : null);
    }

    /** Returns the exception for a call that did not finish within its timeout. */
    PermitTimeoutException timeout(Route route, Duration timeout) {
        return new PermitTimeoutException(
                route.operation(),
                "no complete reply from "
                        + server()
                        + " within "
                        + timeout.toMillis()
                        + " ms. "
                        + whatToCheck());
    }

    /** Returns the exception for a call that ended without a reply for another reason. */
    PermitConnectionException stopped(Route route, String why) {
        return new PermitConnectionException(
                route.operation(), why + " before " + server() + " replied", null);
    }

    private String server() {
        return (endpoint.isPdp() ? "the PDP at " : "the Permit API at ")
                + redactor.clean(endpoint.address());
    }

    private String whatToCheck(Throwable cause) {
        return cause instanceof RejectedExecutionException
                ? "The executor of the HttpClient refused the task. Check that it is not shut down"
                        + " or full"
                : whatToCheck();
    }

    private String whatToCheck() {
        if (!endpoint.isPdp()) {
            return "Check the API URL, and that this machine can reach it";
        }
        if (endpoint.isCloudPdp()) return "Check that this machine can reach it";
        String check = "Check that the PDP is running, and that the PDP URL is right";
        return endpoint.isLoopback()
                ? check + ". Inside a container, localhost is that container and not its host"
                : check;
    }

    private static @Nullable String apiHint(int status, ErrorBody error) {
        return status == 404 && error.equals(UNKNOWN_PATH)
                ? "If the object exists, check the API URL: the API answers an unknown path like"
                        + " this too"
                : null;
    }

    private @Nullable String pdpHint(Route route, int status, String body) {
        return switch (status) {
            case 401, 403 ->
                    endpoint.isCloudPdp()
                            ? "Check the API key"
                            : "Check that the PDP runs with the same API key as this client";
            // The cloud PDP gives no body for a route that it does not serve. With a body, the
            // object does not exist.
            case 404 -> body.isBlank() ? containerHint(route) : null;
            case 405, 501 -> containerHint(route);
            case 424 -> "Permit made the change, and it did not reach the PDP within the wait";
            default -> null;
        };
    }

    private static @Nullable String containerHint(Route route) {
        if (!route.containerOnly()) return null;
        return route.operation().equals(ALL_TENANTS)
                ? CONTAINER_ONLY + ALL_TENANTS_ELSEWHERE
                : CONTAINER_ONLY;
    }

    private String summary(List<ValidationException.FieldError> fields) {
        String listed =
                fields.stream()
                        .limit(MAX_LISTED_FIELDS)
                        .map(Object::toString)
                        .collect(Collectors.joining("; "));
        int more = fields.size() - MAX_LISTED_FIELDS;
        return redactor.clean(more > 0 ? listed + "; and " + more + " more" : listed);
    }

    private @Nullable String clean(@Nullable String text) {
        if (text == null) return null;
        String cleaned = redactor.clean(text);
        return cleaned.isEmpty() ? null : cleaned;
    }
}
