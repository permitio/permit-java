package io.permit.client;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** The project and the environment that calls to the Permit API act on. */
public final class Scope {
    private final @Nullable String project;
    private final @Nullable String environment;

    Scope(@Nullable String project, @Nullable String environment) {
        this.project = project;
        this.environment = environment;
    }

    /**
     * Returns the key or ID of the project.
     *
     * @return the project, or null for the API key of an organization
     */
    public @Nullable String project() {
        return project;
    }

    /**
     * Returns the key or ID of the environment.
     *
     * @return the environment, or null for the API key of an organization or a project
     */
    public @Nullable String environment() {
        return environment;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof Scope that
                && Objects.equals(project, that.project)
                && Objects.equals(environment, that.environment);
    }

    @Override
    public int hashCode() {
        return Objects.hash(project, environment);
    }

    @Override
    public String toString() {
        return "Scope[project=" + project + ", environment=" + environment + "]";
    }
}
