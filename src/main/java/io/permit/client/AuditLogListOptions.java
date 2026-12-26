package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;
import io.permit.client.model.AuditLogQueryType;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Which audit logs to list, and which page of them. */
public final class AuditLogListOptions {
    /** The end of the year 9999. The API filters by time only if it gets a start and an end. */
    private static final Instant LAST = Instant.ofEpochSecond(253402300799L);

    private final ListOptions page;
    private final @Nullable String pdpId;
    private final List<String> users;
    private final @Nullable Boolean decision;
    private final List<String> resources;
    private final @Nullable String tenant;
    private final @Nullable String action;
    private final @Nullable Instant from;
    private final @Nullable Instant to;
    private final @Nullable AuditLogQueryType queryType;

    private AuditLogListOptions(Builder builder) {
        this.page = builder.page;
        this.pdpId = builder.pdpId;
        this.users = builder.users;
        this.decision = builder.decision;
        this.resources = builder.resources;
        this.tenant = builder.tenant;
        this.action = builder.action;
        this.from = builder.from;
        this.to = builder.to;
        this.queryType = builder.queryType;
    }

    /**
     * Returns a builder for the first page of the audit logs of all checks.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns which page to read.
     *
     * @return the page
     */
    public ListOptions page() {
        return page;
    }

    /**
     * Returns the PDP that made the decisions.
     *
     * @return the ID of the PDP configuration, or null for all PDPs
     */
    public @Nullable String pdpId() {
        return pdpId;
    }

    /**
     * Returns the users that the decisions are about.
     *
     * @return the users, or an empty list for all users
     */
    public List<String> users() {
        return users;
    }

    /**
     * Returns the decision.
     *
     * @return true for allowed, false for denied, or null for both
     */
    public @Nullable Boolean decision() {
        return decision;
    }

    /**
     * Returns the types of the resources that the decisions are about.
     *
     * @return the resource types, or an empty list for all resources
     */
    public List<String> resources() {
        return resources;
    }

    /**
     * Returns the tenant that the decisions are about.
     *
     * @return the key of the tenant, or null for all tenants
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the action that the decisions are about.
     *
     * @return the key of the action, or null for all actions
     */
    public @Nullable String action() {
        return action;
    }

    /**
     * Returns the start of the time range.
     *
     * @return the start, or null for no start
     */
    public @Nullable Instant from() {
        return from;
    }

    /**
     * Returns the end of the time range.
     *
     * @return the end, or null for no end
     */
    public @Nullable Instant to() {
        return to;
    }

    /**
     * Returns the kind of query that the PDP answered.
     *
     * @return the kind, or null for checks
     */
    public @Nullable AuditLogQueryType queryType() {
        return queryType;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        Instant start = from == null && to != null ? Instant.EPOCH : from;
        Instant end = to == null && from != null ? LAST : to;
        return new Query()
                .add("pdp_id", pdpId)
                .addAll("users", users)
                .add("decision", decision == null ? null : decision.toString())
                .addAll("resources", resources)
                .add("tenant", tenant)
                .add("action", action)
                .add("timestamp_from", start == null ? null : seconds(start.getEpochSecond()))
                .add("timestamp_to", end == null ? null : seconds(endSecond(end)))
                .add("query", queryType == null ? null : queryType.value());
    }

    // The API ignores the whole time range if one of its ends is 0.
    private static String seconds(long epochSecond) {
        return Long.toString(Math.max(1, epochSecond));
    }

    // Rounds up, because the API compares the milliseconds of a log with the start of this second.
    private static long endSecond(Instant time) {
        return time.getNano() == 0 ? time.getEpochSecond() : time.getEpochSecond() + 1;
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "AuditLogListOptions[page="
                        + page
                        + ", pdpId="
                        + pdpId
                        + ", users="
                        + (users.isEmpty() ? users : ModelText.hidden(users))
                        + ", decision="
                        + decision
                        + ", resources="
                        + resources
                        + ", tenant="
                        + tenant
                        + ", action="
                        + action
                        + ", from="
                        + from
                        + ", to="
                        + to
                        + ", queryType="
                        + queryType
                        + "]");
    }

    /** Builds {@link AuditLogListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String pdpId;
        private List<String> users = List.of();
        private @Nullable Boolean decision;
        private List<String> resources = List.of();
        private @Nullable String tenant;
        private @Nullable String action;
        private @Nullable Instant from;
        private @Nullable Instant to;
        private @Nullable AuditLogQueryType queryType;

        private Builder() {}

        /**
         * Sets which page to read, and how many items it has.
         *
         * @param value the page
         * @return this builder
         */
        public Builder page(ListOptions value) {
            page = Objects.requireNonNull(value, "page");
            return this;
        }

        /**
         * Lists only the decisions of one PDP.
         *
         * @param value the ID of the PDP configuration
         * @return this builder
         * @throws IllegalArgumentException if the ID is blank
         */
        public Builder pdpId(String value) {
            pdpId = Arguments.notBlank("pdpId", value);
            return this;
        }

        /**
         * Lists only decisions about some users.
         *
         * <p>The API searches for each value in the key, the email and the name of a user, so it
         * can also find other users: {@code ann@acme.com} finds {@code joann@acme.com}, and {@code
         * 123} finds {@code 5123}. Compare the {@link
         * io.permit.client.model.AuditLogRead#userKey()} of each audit log if you need exactly
         * these users. For a value of fewer than 3 characters, the API can return an empty list
         * although there are decisions.
         *
         * @param value the key, the email or the name of each user, in full
         * @return this builder
         * @throws IllegalArgumentException if a user is blank
         */
        public Builder users(Collection<String> value) {
            users = Arguments.texts("users", value);
            return this;
        }

        /**
         * Lists only decisions with one result.
         *
         * @param value true for allowed, or false for denied
         * @return this builder
         */
        public Builder decision(boolean value) {
            decision = value;
            return this;
        }

        /**
         * Lists only decisions about some types of resources. The API cannot list the decisions
         * about one resource instance.
         *
         * @param value the key of each resource type, such as {@code document}
         * @return this builder
         * @throws IllegalArgumentException if a resource type is blank
         */
        public Builder resources(Collection<String> value) {
            resources = Arguments.texts("resources", value);
            return this;
        }

        /**
         * Lists only decisions in one tenant.
         *
         * @param value the key of the tenant
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder tenant(String value) {
            tenant = Arguments.notBlank("tenant", value);
            return this;
        }

        /**
         * Lists only decisions about one action.
         *
         * <p>Use this only for a key without capital letters and hyphens. For another key, such as
         * {@code createUser} or {@code read-all}, the API can return an empty list although there
         * are decisions. List those without this filter, and compare the {@link
         * io.permit.client.model.AuditLogRead#action()} of each audit log. Compare it also if you
         * need exactly one action: {@code read} can find {@code Read} and {@code read-all} too.
         *
         * @param value the key of the action
         * @return this builder
         * @throws IllegalArgumentException if the key is blank
         */
        public Builder action(String value) {
            action = Arguments.notBlank("action", value);
            return this;
        }

        /**
         * Lists only decisions in a time range. The API takes whole seconds, so a start within a
         * second is moved back to its beginning, and an end within a second to its end.
         *
         * @param start the start of the range
         * @param end the end of the range
         * @return this builder
         * @throws IllegalArgumentException if the end is before the start
         */
        public Builder between(Instant start, Instant end) {
            checkOrder(start, end);
            from = start;
            to = end;
            return this;
        }

        /**
         * Lists only decisions from a time on. Without {@link #to}, the time range has no end.
         *
         * @param value the start of the range, which is moved back as {@link #between} says
         * @return this builder
         */
        public Builder from(Instant value) {
            from = Objects.requireNonNull(value, "from");
            return this;
        }

        /**
         * Lists only decisions up to a time. Without {@link #from}, the time range has no start.
         *
         * @param value the end of the range, which is moved on as {@link #between} says
         * @return this builder
         */
        public Builder to(Instant value) {
            to = Objects.requireNonNull(value, "to");
            return this;
        }

        /**
         * Lists the answers to one kind of query. The default is {@link AuditLogQueryType#CHECK},
         * which includes bulk checks.
         *
         * @param value the kind of query, or {@link AuditLogQueryType#NONE} for every kind
         * @return this builder
         * @throws IllegalArgumentException if the kind is blank
         */
        public Builder queryType(AuditLogQueryType value) {
            Arguments.notBlank("queryType", Objects.requireNonNull(value, "queryType").value());
            queryType = value;
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         * @throws IllegalArgumentException if the end of the time range is before the start
         */
        public AuditLogListOptions build() {
            if (from != null && to != null) checkOrder(from, to);
            return new AuditLogListOptions(this);
        }

        private static void checkOrder(Instant start, Instant end) {
            if (end.isBefore(start)) {
                throw new IllegalArgumentException("The end is before the start");
            }
        }
    }
}
