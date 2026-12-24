package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ProjectCreate;
import io.permit.client.model.ProjectRead;
import io.permit.client.model.ProjectUpdate;

/**
 * The projects of the organization that the API key belongs to. The scope of the client does not
 * matter here: each method takes the project that it acts on.
 *
 * <p>An API key of the organization works for every project. The key of a project or an environment
 * reads only its own project, and cannot create one. A change needs a key with write or admin
 * access to the project.
 *
 * <p>Get this service from {@link Permit#projects()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ProjectsExample.java">ProjectsExample</a>
 */
public final class ProjectsService {
    private static final Route LIST = new Route("list_projects", "GET", "/v2/projects");
    private static final Route CREATE = new Route("create_project", "POST", "/v2/projects");
    private static final Route GET = new Route("get_project", "GET", "/v2/projects/{proj_id}");
    private static final Route UPDATE =
            new Route("update_project", "PATCH", "/v2/projects/{proj_id}");
    private static final Route DELETE =
            new Route("delete_project", "DELETE", "/v2/projects/{proj_id}");

    private final Caller api;

    ProjectsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the projects that the API key may read.
     *
     * @param options the page
     * @return the page, without a total count
     * @throws PermitException if the call fails
     */
    public Page<ProjectRead> list(ListOptions options) {
        return api.list(Call.of(LIST), options, ModelAccess.codecs().decodeProjectRead());
    }

    /**
     * Reads the first page of the projects, as {@link #list(ListOptions)} does with the default
     * options.
     *
     * @return the page, without a total count
     * @throws PermitException if the call fails
     */
    public Page<ProjectRead> list() {
        return list(ListOptions.DEFAULT);
    }

    /**
     * Returns all projects that the API key may read. Only reading them sends requests.
     *
     * @param options the first page
     * @return the projects
     */
    public Paged<ProjectRead> all(ListOptions options) {
        return api.all(
                Call.of(LIST),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeProjectRead());
    }

    /**
     * Returns all projects, as {@link #all(ListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the projects
     */
    public Paged<ProjectRead> all() {
        return all(ListOptions.DEFAULT);
    }

    /**
     * Returns a project.
     *
     * @param project the key or ID of the project
     * @return the project
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such project
     * @throws PermitException if the call fails for another reason
     */
    public ProjectRead get(String project) {
        return api.call(Call.of(GET, project), ModelAccess.codecs().decodeProjectRead());
    }

    /**
     * Creates a project. This needs an API key of the organization.
     *
     * @param project the project
     * @return the new project
     * @throws ConflictException if there is a project with this key
     * @throws ForbiddenException if the API key may not create projects
     * @throws PermitException if the call fails for another reason
     */
    public ProjectRead create(ProjectCreate project) {
        String body = JsonOutput.write(project, ModelAccess.codecs().encodeProjectCreate());
        return api.call(Call.of(CREATE).withBody(body), ModelAccess.codecs().decodeProjectRead());
    }

    /**
     * Changes a project. What the changes leave out stays as it is.
     *
     * @param project the key or ID of the project
     * @param changes the changes
     * @return the project after the changes
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such project
     * @throws PermitException if the call fails for another reason
     */
    public ProjectRead update(String project, ProjectUpdate changes) {
        String body = JsonOutput.write(changes, ModelAccess.codecs().encodeProjectUpdate());
        return api.call(
                Call.of(UPDATE, project).withBody(body), ModelAccess.codecs().decodeProjectRead());
    }

    /**
     * Deletes a project with its environments and all their data.
     *
     * @param project the key or ID of the project
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such project, unless an earlier attempt of this call
     *     may have deleted it, see {@link RetryPolicy}
     * @throws ForbiddenException if the API key may not delete it, or a policy guard protects one
     *     of its environments
     * @throws PermitException if the call fails for another reason
     */
    public void delete(String project) {
        api.run(Call.of(DELETE, project));
    }
}
