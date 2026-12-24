package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.AuditLogDetailedRead;
import io.permit.client.model.AuditLogRead;

/**
 * The audit logs of an environment, which record the decisions of its PDPs. A decision appears here
 * some time after the PDP made it.
 *
 * <p>The methods of an audit log return what the application sent to the PDP, such as the
 * attributes of a user. Its {@code toString} leaves these values out, and still shows keys.
 *
 * <p>Get this service from {@link Permit#auditLogs()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/AuditLogsExample.java">AuditLogsExample</a>
 */
public final class AuditLogsService {
    private static final Route LIST =
            new Route("list_audit_logs", "GET", "/v2/pdps/{proj_id}/{env_id}/audit_logs");
    private static final Route GET =
            new Route(
                    "get_detailed_audit_log",
                    "GET",
                    "/v2/pdps/{proj_id}/{env_id}/audit_logs/{log_id}");

    private final Caller api;

    AuditLogsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the audit logs, with the newest first.
     *
     * <p>The API gives only the first 10,000 audit logs of a list. It answers a page that would end
     * after them with status 400, also if the page starts before. Use the filters to read others,
     * such as {@link AuditLogListOptions.Builder#between}.
     *
     * @param options which audit logs and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<AuditLogRead> list(AuditLogListOptions options) {
        return api.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeAuditLogRead());
    }

    /**
     * Reads the first page of the audit logs of checks, with the newest first, as {@link
     * #list(AuditLogListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<AuditLogRead> list() {
        return list(AuditLogListOptions.builder().build());
    }

    /**
     * Returns all audit logs, with the newest first. Only reading them sends requests.
     *
     * <p>With the default page size, this reads up to 9,900 audit logs to the end. If there are
     * more, it reads on until {@link #list} cannot reach the next page, and then throws a {@link
     * PermitApiException} with status 400. That can be after the last audit log, because only an
     * empty page ends the list. With a page size that does not divide 10,000, the last audit logs
     * before the limit can be missing. Use {@link AuditLogListOptions.Builder#between} to read a
     * shorter time.
     *
     * @param options which audit logs to read, the page to start at and the size of a page
     * @return the audit logs
     */
    public Paged<AuditLogRead> all(AuditLogListOptions options) {
        return api.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeAuditLogRead());
    }

    /**
     * Returns all audit logs of checks, with the newest first, as {@link #all(AuditLogListOptions)}
     * does with the default options. Only reading them sends requests.
     *
     * <p>With too many of them, reading ends with a {@link PermitApiException}, as described there.
     *
     * @return the audit logs
     */
    public Paged<AuditLogRead> all() {
        return all(AuditLogListOptions.builder().build());
    }

    /**
     * Returns an audit log with the decision log of the policy engine. For a short time, there can
     * be no such audit log here although {@link #list} has returned it. Then try again.
     *
     * @param auditLogId the ID of the audit log
     * @return the audit log
     * @throws IllegalArgumentException if the ID is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such audit log
     * @throws PermitException if the call fails
     */
    public AuditLogDetailedRead get(String auditLogId) {
        return api.call(
                Call.inScope(GET, auditLogId), ModelAccess.codecs().decodeAuditLogDetailedRead());
    }
}
