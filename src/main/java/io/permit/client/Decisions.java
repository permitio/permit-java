package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonFormatException;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Asks the PDP for decisions. docs/decisions.md says what each reply means. */
final class Decisions {
    private static final Route CHECK = route("check", "/allowed");
    private static final Route BULK = route("bulk_check", "/allowed/bulk");
    private static final Route ALL_TENANTS =
            route("check_in_all_tenants", "/allowed/all-tenants").onlyInContainer();
    private static final Route URL = route("check_url", "/allowed_url").onlyInContainer();
    private static final Route USER_TENANTS = route("get_user_tenants", "/user-tenants");
    private static final Route USER_PERMISSIONS =
            route("get_user_permissions", "/user-permissions");
    private static final Route AUTHORIZED_USERS =
            route("get_authorized_users", "/authorized_users");
    private static final Route LOCAL_ROLE_ASSIGNMENTS =
            new Route("get_local_role_assignments", "GET", "/local/role_assignments")
                    .onlyInContainer();

    private static final Pattern HEADER_VALUE = Pattern.compile("[!-~]+");

    private static final JsonInput.Decoder<List<TenantDetails>> TENANTS =
            JsonInput.list(TenantDetails::new);
    private static final JsonInput.Decoder<Map<String, ObjectPermissions>> PERMISSIONS =
            JsonInput.map(ObjectPermissions::new);
    private static final JsonOutput.Encoder<List<String>> TEXTS =
            JsonOutput.list(JsonOutput::string);

    private final Caller pdp;
    private final @Nullable String defaultTenant;
    private final Shared shared;

    Decisions(Caller pdp, Shared shared) {
        this.pdp = pdp;
        this.defaultTenant = shared.defaultTenant();
        this.shared = shared;
    }

    /**
     * What all decisions of a client have in common.
     *
     * @param defaultTenant the tenant of a resource that names none, or null to refuse the resource
     * @param context what every call sends, as a copy that cannot be changed
     */
    record Shared(@Nullable String defaultTenant, Map<String, @Nullable Object> context) {
        /** Writes the context of the client, merged with that of a call, which wins. */
        void writeContext(JsonOutput out, Map<String, @Nullable Object> own) {
            Map<String, @Nullable Object> merged = merge(context, own);
            out.field("context", merged.isEmpty() ? null : merged, JsonOutput::object);
        }

        private static Map<String, @Nullable Object> merge(Map<?, ?> shared, Map<?, ?> own) {
            Map<String, @Nullable Object> merged = new LinkedHashMap<>();
            shared.forEach((name, value) -> merged.put(String.valueOf(name), value));
            own.forEach((name, value) -> {
                if (shared.get(name) instanceof Map<?, ?> before
                        && value instanceof Map<?, ?> after) {
                    merged.put(String.valueOf(name), merge(before, after));
                } else {
                    merged.put(String.valueOf(name), value);
                }
            });
            return merged;
        }
    }

    /** The PDP only reads for a decision, so a POST is safe to send again. */
    static Route route(String operation, String path) {
        return new Route(operation, "POST", path, Resend.IF_FAILED);
    }

    boolean check(CheckRequest check) {
        Call call =
                Call.of(CHECK)
                        .withHeaders(tenantHeader(check.resource().tenantOr(defaultTenant)))
                        .withBody(JsonOutput.write(check, this::write));
        return pdp.call(call, Decisions::readDecision);
    }

    boolean checkUrl(
            User user,
            String method,
            String url,
            String tenant,
            Map<String, @Nullable Object> own) {
        Arguments.notBlank("httpMethod", method);
        Arguments.notBlank("url", url);
        Arguments.notBlank("tenant", tenant);
        String body =
                JsonOutput.write(
                        user,
                        (out, value) -> {
                            out.beginObject();
                            out.field("user", value, Decisions::write);
                            out.field("http_method", method, JsonOutput::string);
                            out.field("url", url, JsonOutput::string);
                            out.field("tenant", tenant, JsonOutput::string);
                            shared.writeContext(out, own);
                            out.endObject();
                        });
        Call call = Call.of(URL).withHeaders(tenantHeader(tenant)).withBody(body);
        return pdp.call(call, Decisions::readDecision);
    }

    /** Returns one decision for each check, in the same order. */
    List<Boolean> bulkCheck(List<CheckRequest> checks) {
        List<CheckRequest> sent = List.copyOf(checks);
        if (sent.isEmpty()) {
            pdp.requireOpen();
            return List.of();
        }
        Call call = Call.of(BULK).withBody(JsonOutput.write(sent, JsonOutput.list(this::write)));
        return pdp.call(call, in -> readBulk(in, sent.size()));
    }

    /** Returns the objects that the user may do the action on, in their order. */
    <T> List<T> filterObjects(List<T> objects, Function<? super T, CheckRequest> checkOf) {
        List<T> asked = new ArrayList<>(objects);
        List<CheckRequest> checks = new ArrayList<>();
        for (T object : asked) checks.add(checkOf.apply(object));
        List<Boolean> allowed = bulkCheck(checks);
        List<T> kept = new ArrayList<>();
        for (int i = 0; i < asked.size(); i++) {
            if (allowed.get(i)) kept.add(asked.get(i));
        }
        return Collections.unmodifiableList(kept);
    }

    List<TenantDetails> checkInAllTenants(CheckRequest check) {
        Call call =
                Call.of(ALL_TENANTS).withBody(JsonOutput.write(check, this::writeForAllTenants));
        return pdp.call(call, Decisions::readAllowedTenants);
    }

    List<TenantDetails> getUserTenants(User user, Map<String, @Nullable Object> own) {
        String body =
                JsonOutput.write(
                        user,
                        (out, value) -> {
                            out.beginObject();
                            out.field("user", value, Decisions::write);
                            shared.writeContext(out, own);
                            out.endObject();
                        });
        return pdp.call(Call.of(USER_TENANTS).withBody(body), TENANTS);
    }

    Map<String, ObjectPermissions> getUserPermissions(UserPermissionsQuery query) {
        String body =
                JsonOutput.write(
                        query,
                        (out, value) -> {
                            out.beginObject();
                            out.field("user", value.user(), Decisions::write);
                            out.field("tenants", value.tenants(), TEXTS);
                            out.field("resources", value.resources(), TEXTS);
                            out.field("resource_types", value.resourceTypes(), TEXTS);
                            shared.writeContext(out, value.context());
                            out.endObject();
                        });
        return pdp.call(Call.of(USER_PERMISSIONS).withBody(body), PERMISSIONS);
    }

    AuthorizedUsers getAuthorizedUsers(
            String action, Resource resource, Map<String, @Nullable Object> own) {
        Arguments.notBlank("action", action);
        String body =
                JsonOutput.write(
                        resource,
                        (out, value) -> {
                            out.beginObject();
                            out.field("action", action, JsonOutput::string);
                            out.field(
                                    "resource",
                                    value,
                                    (output, sent) -> sent.write(output, defaultTenant));
                            shared.writeContext(out, own);
                            out.endObject();
                        });
        return pdp.call(Call.of(AUTHORIZED_USERS).withBody(body), AuthorizedUsers::new);
    }

    Page<LocalRoleAssignment> getLocalRoleAssignments(LocalRoleAssignmentListOptions options) {
        Call call = Call.of(LOCAL_ROLE_ASSIGNMENTS).withQuery(options.query());
        return pdp.list(call, options.page(), LocalRoleAssignment::new);
    }

    Paged<LocalRoleAssignment> getAllLocalRoleAssignments(LocalRoleAssignmentListOptions options) {
        Call call = Call.of(LOCAL_ROLE_ASSIGNMENTS).withQuery(options.query());
        return pdp.all(call, Caller.MAX_PER_PAGE, options.page(), LocalRoleAssignment::new);
    }

    // Replies

    private static boolean readDecision(JsonInput in) {
        return JsonInput.field("Decision", "allow", JsonInput::bool).decode(in);
    }

    private static List<Boolean> readBulk(JsonInput in, int checks) {
        List<Boolean> found =
                JsonInput.field("BulkDecision", "allow", JsonInput.list(Decisions::readDecision))
                        .decode(in);
        if (found.size() != checks) {
            throw new JsonFormatException(
                    "the reply has "
                            + found.size()
                            + " decisions for "
                            + checks
                            + " checks. If you run the PDP yourself, check its version and"
                            + " its logs"
                            + (found.isEmpty()
                                    ? ". A container older than 0.9.0 gives none until its policy"
                                            + " is loaded"
                                    : ""));
        }
        return found;
    }

    private record TenantDecision(boolean allowed, TenantDetails tenant) {}

    private static List<TenantDetails> readAllowedTenants(JsonInput in) {
        List<TenantDecision> decisions =
                JsonInput.field(
                                "AllowedTenants",
                                "allowed_tenants",
                                JsonInput.list(Decisions::readTenantDecision))
                        .decode(in);
        List<TenantDetails> allowed = new ArrayList<>();
        for (TenantDecision decision : decisions) {
            // A custom policy can list a tenant that it denies.
            if (decision.allowed()) allowed.add(decision.tenant());
        }
        return List.copyOf(allowed);
    }

    private static TenantDecision readTenantDecision(JsonInput in) {
        Boolean allow = null;
        TenantDetails tenant = null;
        in.beginObject("TenantDecision");
        while (in.hasNext()) {
            switch (in.nextName()) {
                case "allow" -> allow = in.read(JsonInput::bool);
                case "tenant" -> tenant = in.read(TenantDetails::new);
                default -> in.skip();
            }
        }
        TenantDecision decision =
                new TenantDecision(in.required("allow", allow), in.required("tenant", tenant));
        in.endObject();
        return decision;
    }

    // Requests

    private void write(JsonOutput out, CheckRequest check) {
        write(out, check, (output, resource) -> resource.write(output, defaultTenant));
    }

    private void writeForAllTenants(JsonOutput out, CheckRequest check) {
        write(out, check, (output, resource) -> resource.writeForAllTenants(output, defaultTenant));
    }

    private void write(JsonOutput out, CheckRequest check, JsonOutput.Encoder<Resource> resource) {
        out.beginObject();
        out.field("user", check.user(), Decisions::write);
        out.field("action", check.action(), JsonOutput::string);
        out.field("resource", check.resource(), resource);
        shared.writeContext(out, check.context());
        out.endObject();
    }

    private static void write(JsonOutput out, User user) {
        user.write(out);
    }

    /** Names the tenant for a proxy in front of several PDPs, if a header can hold its key. */
    private static Map<String, String> tenantHeader(String tenant) {
        return HEADER_VALUE.matcher(tenant).matches() ? Map.of("X-Tenant-ID", tenant) : Map.of();
    }
}
