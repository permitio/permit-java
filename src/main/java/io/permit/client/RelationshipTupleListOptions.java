package io.permit.client;

import io.permit.client.internal.Query;
import io.permit.client.internal.json.ModelText;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** Which relationship tuples to list, and which page of them. */
public final class RelationshipTupleListOptions {
    private final ListOptions page;
    private final @Nullable String tenant;
    private final @Nullable String subject;
    private final @Nullable String relation;
    private final @Nullable String objectKey;
    private final @Nullable String subjectType;
    private final @Nullable String objectType;

    private RelationshipTupleListOptions(Builder builder) {
        this.page = builder.page;
        this.tenant = builder.tenant;
        this.subject = builder.subject;
        this.relation = builder.relation;
        this.objectKey = builder.objectKey;
        this.subjectType = builder.subjectType;
        this.objectType = builder.objectType;
    }

    /**
     * Returns a builder for the first page of all relationship tuples.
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
     * Returns the tenant whose tuples to list.
     *
     * @return the tenant, or null for all
     */
    public @Nullable String tenant() {
        return tenant;
    }

    /**
     * Returns the subject whose tuples to list.
     *
     * @return the resource instance, or null for all
     */
    public @Nullable String subject() {
        return subject;
    }

    /**
     * Returns the relation whose tuples to list.
     *
     * @return the relation, or null for all
     */
    public @Nullable String relation() {
        return relation;
    }

    /**
     * Returns the object whose tuples to list.
     *
     * @return the resource instance, or null for all
     */
    public @Nullable String objectKey() {
        return objectKey;
    }

    /**
     * Returns the resource that the subjects belong to.
     *
     * @return the resource, or null for all
     */
    public @Nullable String subjectType() {
        return subjectType;
    }

    /**
     * Returns the resource that the objects belong to.
     *
     * @return the resource, or null for all
     */
    public @Nullable String objectType() {
        return objectType;
    }

    /** Returns the filters as query parameters. The page is not among them. */
    Query query() {
        return new Query()
                .add("tenant", tenant)
                .add("subject", subject)
                .add("relation", relation)
                .add("object", objectKey)
                .add("subject_type", subjectType)
                .add("object_type", objectType);
    }

    @Override
    public String toString() {
        return ModelText.oneLine(
                "RelationshipTupleListOptions[page="
                        + page
                        + ", tenant="
                        + tenant
                        + ", subject="
                        + subject
                        + ", relation="
                        + relation
                        + ", objectKey="
                        + objectKey
                        + ", subjectType="
                        + subjectType
                        + ", objectType="
                        + objectType
                        + "]");
    }

    /** Builds {@link RelationshipTupleListOptions}. */
    public static final class Builder {
        private ListOptions page = ListOptions.DEFAULT;
        private @Nullable String tenant;
        private @Nullable String subject;
        private @Nullable String relation;
        private @Nullable String objectKey;
        private @Nullable String subjectType;
        private @Nullable String objectType;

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
         * Lists only the tuples in a tenant.
         *
         * @param value the key or ID of the tenant
         * @return this builder
         * @throws IllegalArgumentException if the tenant is blank
         */
        public Builder tenant(String value) {
            tenant = Arguments.notBlank("tenant", value);
            return this;
        }

        /**
         * Lists only the tuples with a subject.
         *
         * @param value the resource instance, such as {@code folder:f1}, or its ID
         * @return this builder
         * @throws IllegalArgumentException if the subject is blank
         */
        public Builder subject(String value) {
            subject = Arguments.notBlank("subject", value);
            return this;
        }

        /**
         * Lists only the tuples with a relation.
         *
         * @param value the key or ID of the relation, such as {@code parent}
         * @return this builder
         * @throws IllegalArgumentException if the relation is blank
         */
        public Builder relation(String value) {
            relation = Arguments.notBlank("relation", value);
            return this;
        }

        /**
         * Lists only the tuples with an object.
         *
         * @param value the resource instance, such as {@code document:doc-1}, or its ID
         * @return this builder
         * @throws IllegalArgumentException if the object is blank
         */
        public Builder objectKey(String value) {
            objectKey = Arguments.notBlank("objectKey", value);
            return this;
        }

        /**
         * Lists only the tuples whose subject is an instance of a resource.
         *
         * @param value the key or ID of the resource, such as {@code folder}
         * @return this builder
         * @throws IllegalArgumentException if the resource is blank
         */
        public Builder subjectType(String value) {
            subjectType = Arguments.notBlank("subjectType", value);
            return this;
        }

        /**
         * Lists only the tuples whose object is an instance of a resource.
         *
         * @param value the key or ID of the resource, such as {@code document}
         * @return this builder
         * @throws IllegalArgumentException if the resource is blank
         */
        public Builder objectType(String value) {
            objectType = Arguments.notBlank("objectType", value);
            return this;
        }

        /**
         * Returns the options.
         *
         * @return the options
         */
        public RelationshipTupleListOptions build() {
            return new RelationshipTupleListOptions(this);
        }
    }
}
