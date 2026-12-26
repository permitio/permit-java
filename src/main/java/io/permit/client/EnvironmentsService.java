package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Query;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.EnvironmentCopy;
import io.permit.client.model.EnvironmentCreate;
import io.permit.client.model.EnvironmentRead;
import io.permit.client.model.EnvironmentUpdate;
import io.permit.client.model.EnvironmentWithStatistics;
import io.permit.client.model.TaskResultEnvironmentRead;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * The environments of a project. The scope of the client does not matter here: each method takes
 * the project and the environment that it acts on.
 *
 * <p>An API key of the organization works for every project, and the key of a project for the
 * environments of that project. The key of an environment works only for that environment, and
 * cannot create or copy one. A change needs a key with write or admin access.
 *
 * <p>Get this service from {@link Permit#environments()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/EnvironmentsExample.java">EnvironmentsExample</a>
 */
public final class EnvironmentsService {
    private static final Route LIST =
            new Route("list_environments", "GET", "/v2/projects/{proj_id}/envs");
    private static final Route CREATE =
            new Route("create_environment", "POST", "/v2/projects/{proj_id}/envs");
    private static final Route GET =
            new Route("get_environment", "GET", "/v2/projects/{proj_id}/envs/{env_id}");
    private static final Route UPDATE =
            new Route("update_environment", "PATCH", "/v2/projects/{proj_id}/envs/{env_id}");
    private static final Route DELETE =
            new Route("delete_environment", "DELETE", "/v2/projects/{proj_id}/envs/{env_id}");
    private static final Route STATS =
            new Route("stats_environments", "GET", "/v2/projects/{proj_id}/envs/{env_id}/stats");
    private static final Route COPY =
            new Route("copy_environment", "POST", "/v2/projects/{proj_id}/envs/{env_id}/copy");
    private static final Route START_COPY =
            new Route(
                    "copy_environment_async",
                    "POST",
                    "/v2/projects/{proj_id}/envs/{env_id}/copy/async");
    private static final Route GET_COPY_RESULT =
            new Route(
                    "get_copy_environment_async_result",
                    "GET",
                    "/v2/projects/{proj_id}/envs/{env_id}/copy/async/{task_id}/result");

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(60);

    private final Caller api;

    EnvironmentsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the environments of a project. The page is empty if there is no such
     * project, and leaves out the environments that the API key may not read.
     *
     * @param project the key or ID of the project
     * @param options the page
     * @return the page, without a total count
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws PermitException if the call fails for another reason
     */
    public Page<EnvironmentRead> list(String project, ListOptions options) {
        return api.list(
                Call.of(LIST, project), options, ModelAccess.codecs().decodeEnvironmentRead());
    }

    /**
     * Reads the first page of the environments of a project, as {@link #list(String, ListOptions)}
     * does with the default options.
     *
     * @param project the key or ID of the project
     * @return the page, without a total count
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws PermitException if the call fails for another reason
     */
    public Page<EnvironmentRead> list(String project) {
        return list(project, ListOptions.DEFAULT);
    }

    /**
     * Returns all environments of a project, as {@link #list} does. Only reading them sends
     * requests.
     *
     * @param project the key or ID of the project
     * @param options the first page
     * @return the environments
     */
    public Paged<EnvironmentRead> all(String project, ListOptions options) {
        return api.all(
                Call.of(LIST, project),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeEnvironmentRead());
    }

    /**
     * Returns all environments of a project, as {@link #all(String, ListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * @param project the key or ID of the project
     * @return the environments
     */
    public Paged<EnvironmentRead> all(String project) {
        return all(project, ListOptions.DEFAULT);
    }

    /**
     * Returns an environment.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment
     * @return the environment
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such environment
     * @throws PermitException if the call fails for another reason
     */
    public EnvironmentRead get(String project, String environment) {
        return api.call(
                Call.of(GET, project, environment), ModelAccess.codecs().decodeEnvironmentRead());
    }

    /**
     * Creates an environment.
     *
     * @param project the key or ID of the project
     * @param environment the environment
     * @return the new environment
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such project
     * @throws ConflictException if the project has an environment with this key
     * @throws ForbiddenException if the API key may not create environments in the project
     * @throws PermitException if the call fails for another reason
     */
    public EnvironmentRead create(String project, EnvironmentCreate environment) {
        String body = JsonOutput.write(environment, ModelAccess.codecs().encodeEnvironmentCreate());
        return api.call(
                Call.of(CREATE, project).withBody(body),
                ModelAccess.codecs().decodeEnvironmentRead());
    }

    /**
     * Changes an environment. What the changes leave out stays as it is.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment
     * @param changes the changes
     * @return the environment after the changes
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such environment
     * @throws ForbiddenException if the API key may not change it, or a policy guard protects it
     * @throws PermitException if the call fails for another reason
     */
    public EnvironmentRead update(String project, String environment, EnvironmentUpdate changes) {
        String body = JsonOutput.write(changes, ModelAccess.codecs().encodeEnvironmentUpdate());
        return api.call(
                Call.of(UPDATE, project, environment).withBody(body),
                ModelAccess.codecs().decodeEnvironmentRead());
    }

    /**
     * Deletes an environment with all its data.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such environment, unless an earlier attempt of this
     *     call may have deleted it, see {@link RetryPolicy}
     * @throws ForbiddenException if the API key may not delete it, or a policy guard protects it
     * @throws PermitException if the call fails for another reason
     */
    public void delete(String project, String environment) {
        api.run(Call.of(DELETE, project, environment));
    }

    /**
     * Returns an environment with its statistics, such as the number of users, and its PDPs. The
     * API key needs permission to change the environment. The PDPs come without their API keys.
     * {@link ApiKeysService#getEnvironmentKey} returns the key of the environment.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment
     * @return the environment with its statistics
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such environment
     * @throws ForbiddenException if the API key may not change the environment
     * @throws PermitException if the call fails for another reason
     */
    public EnvironmentWithStatistics stats(String project, String environment) {
        return api.call(
                Call.of(STATS, project, environment),
                ModelAccess.codecs().decodeEnvironmentWithStatistics());
    }

    /**
     * Copies an environment into a new or an existing environment of the same project, and waits
     * for the end of the copy. A copy can take longer than the timeout of the client, and then may
     * still end. {@link #startCopy} does not have this limit.
     *
     * <p>It copies the policy: resources, roles, condition sets and their rules, relations and role
     * derivations. Without a scope it copies all of them. It does not copy users, tenants or role
     * assignments.
     *
     * <p>A copy into an existing environment with the conflict strategy {@code overwrite} cannot be
     * undone. Objects with the same key get the values of the source. In the resources that it
     * copies, it also deletes what only the target has: attributes, actions with the permissions
     * and rules on them, and relations between these resources with their relationship tuples and
     * role derivations. Of the roles and condition sets that it copies, it deletes each permission
     * on these resources, and each rule between these sets, that the source does not have. A
     * built-in resource such as {@code __user} keeps its own, unless the scope names it. Resources
     * and roles that only the target has stay. So do condition sets, unless the copy sets {@code
     * deleteTargetOnlyConditionSets}, which works with both strategies.
     *
     * <p>The default strategy, {@code fail}, changes nothing if it finds a conflict. It does not
     * copy custom policy files into an existing environment. A role that both environments have is
     * not a conflict by itself. It gets the name and the description of the source, and each
     * permission that only the source has, so its users in the target can do more than before. It
     * is a conflict if its attributes have other values, or if it would lose a permission.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment to copy from
     * @param copy the environment to copy into, and what to copy
     * @return the environment that was copied into
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if one of the environments does not exist
     * @throws ConflictException if the conflict strategy is {@code fail} and the target has a
     *     resource, a relation or a condition set of the copy, or a role that is a conflict, or for
     *     another conflict that the message names
     * @throws ForbiddenException if the API key may not copy, or a policy guard protects an object
     *     that the copy would change
     * @throws PermitException if the call fails for another reason
     */
    public EnvironmentRead copy(String project, String environment, EnvironmentCopy copy) {
        return api.call(
                Call.of(COPY, project, environment).withBody(json(copy)),
                ModelAccess.codecs().decodeEnvironmentRead());
    }

    /**
     * Starts a copy as {@link #copy} does, and does not wait for its end. An existing target can
     * lose objects, permissions and rules that the source does not have, as {@link #copy} says.
     * Read the result until the status is no longer {@code processing}:
     *
     * <pre>{@code
     * var task = permit.environments().startCopy("shop", "staging", copy);
     * while (task.status().equals(TaskStatus.PROCESSING)) {
     *     task = permit.environments()
     *             .getCopyResult("shop", "staging", task.taskId(), Duration.ofSeconds(20));
     * }
     * if (!task.status().equals(TaskStatus.SUCCESS)) {
     *     throw new IllegalStateException("The copy failed: " + task.error());
     * }
     * }</pre>
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment to copy from
     * @param copy the environment to copy into, and what to copy
     * @return the task, with the ID to read its result with
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if one of the environments does not exist
     * @throws PermitException if the call fails for another reason
     */
    public TaskResultEnvironmentRead startCopy(
            String project, String environment, EnvironmentCopy copy) {
        return api.call(
                Call.of(START_COPY, project, environment).withBody(json(copy)),
                ModelAccess.codecs().decodeTaskResultEnvironmentRead());
    }

    /**
     * Starts a copy as {@link #startCopy(String, String, EnvironmentCopy)} does, and gives it time
     * to end first. The API answers when the copy ends or the time is over. The time is added to
     * the timeout of the client. If the status is still {@code processing}, read the result with
     * {@link #getCopyResult(String, String, String, Duration)}.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment to copy from
     * @param copy the environment to copy into, and what to copy
     * @param wait the longest time to wait for the end of the copy, up to 60 seconds
     * @return the task. A copy that failed has the status {@code failure} and the error, and does
     *     not throw.
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash, or if the wait is negative or longer than 60
     *     seconds
     * @throws NotFoundException if one of the environments does not exist
     * @throws PermitException if the call fails for another reason
     */
    public TaskResultEnvironmentRead startCopy(
            String project, String environment, EnvironmentCopy copy, Duration wait) {
        return api.call(
                waiting(Call.of(START_COPY, project, environment).withBody(json(copy)), wait),
                ModelAccess.codecs().decodeTaskResultEnvironmentRead());
    }

    /**
     * Returns how far a copy is, without waiting for it.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment that the copy was started from
     * @param taskId the ID of the task that {@link #startCopy} returned
     * @return the task. A copy that failed has the status {@code failure} and the error, and does
     *     not throw.
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if this environment has no such task. The API keeps a task for a
     *     limited time.
     * @throws PermitException if the call fails for another reason
     */
    public TaskResultEnvironmentRead getCopyResult(
            String project, String environment, String taskId) {
        return api.call(
                Call.of(GET_COPY_RESULT, project, environment, taskId),
                ModelAccess.codecs().decodeTaskResultEnvironmentRead());
    }

    /**
     * Returns how far a copy is, and gives it time to end first. The API answers when the copy ends
     * or the time is over. The time is added to the timeout of the client.
     *
     * @param project the key or ID of the project
     * @param environment the key or ID of the environment that the copy was started from
     * @param taskId the ID of the task that {@link #startCopy} returned
     * @param wait the longest time to wait for the end of the copy, up to 60 seconds
     * @return the task. A copy that failed has the status {@code failure} and the error, and does
     *     not throw.
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash, or if the wait is negative or longer than 60
     *     seconds
     * @throws NotFoundException if this environment has no such task. The API keeps a task for a
     *     limited time.
     * @throws PermitException if the call fails for another reason
     */
    public TaskResultEnvironmentRead getCopyResult(
            String project, String environment, String taskId, Duration wait) {
        return api.call(
                waiting(Call.of(GET_COPY_RESULT, project, environment, taskId), wait),
                ModelAccess.codecs().decodeTaskResultEnvironmentRead());
    }

    private static Call waiting(Call call, Duration wait) {
        if (wait.isNegative() || wait.compareTo(LONGEST_WAIT) > 0) {
            throw new IllegalArgumentException("wait is not between 0 and 60 seconds");
        }
        return call.withQuery(new Query().add("wait", seconds(wait))).withSyncWait(wait);
    }

    private static String seconds(Duration wait) {
        return BigDecimal.valueOf(wait.toNanos(), 9).stripTrailingZeros().toPlainString();
    }

    private static String json(EnvironmentCopy copy) {
        return JsonOutput.write(copy, ModelAccess.codecs().encodeEnvironmentCopy());
    }
}
