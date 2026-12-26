package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ConditionSetCreate;
import io.permit.client.model.ConditionSetRead;
import io.permit.client.model.ConditionSetType;
import io.permit.client.model.ConditionSetUpdate;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * The condition sets of an environment. A user set holds the users, and a resource set the
 * resources, whose attributes match its conditions. A rule gives a user set a permission on a
 * resource set, see {@link ConditionSetRulesService}.
 *
 * <p>A set can have a parent of the same type, and for the same resource. It then holds only what
 * matches its own conditions and those of all sets above it.
 *
 * <p>Get this service from {@link Permit#conditionSets()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ConditionSetsExample.java">ConditionSetsExample</a>
 */
public final class ConditionSetsService {
    private static final Route LIST =
            new Route("list_condition_sets", "GET", "/v2/schema/{proj_id}/{env_id}/condition_sets");
    private static final Route GET =
            new Route(
                    "get_condition_set",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/condition_sets/{condition_set_id}");
    private static final Route CREATE =
            new Route(
                    "create_condition_set", "POST", "/v2/schema/{proj_id}/{env_id}/condition_sets");
    private static final Route UPDATE =
            new Route(
                    "update_condition_set",
                    "PATCH",
                    "/v2/schema/{proj_id}/{env_id}/condition_sets/{condition_set_id}");
    private static final Route DELETE =
            new Route(
                    "delete_condition_set",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/condition_sets/{condition_set_id}");
    private static final Route ANCESTORS =
            new Route(
                    "get_condition_set_ancestors",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/condition_sets/{condition_set_id}/ancestors");
    private static final Route DESCENDANTS =
            new Route(
                    "get_condition_set_descendants",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/condition_sets/{condition_set_id}/descendants");

    private final Caller api;

    ConditionSetsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the condition sets. The API leaves out the sets that it makes itself for
     * roles and resources. {@link #get} can read them.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ConditionSetRead> list(ConditionSetListOptions options) {
        return api.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeConditionSetRead());
    }

    /**
     * Reads the first page of the condition sets, without those that the API makes itself, as
     * {@link #list(ConditionSetListOptions)} does with the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ConditionSetRead> list() {
        return list(ConditionSetListOptions.builder().build());
    }

    /**
     * Returns all condition sets that match, without those that {@link #list} leaves out. Only
     * reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the condition sets
     */
    public Paged<ConditionSetRead> all(ConditionSetListOptions options) {
        return api.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeConditionSetRead());
    }

    /**
     * Returns all condition sets, without those that the API makes itself, as {@link
     * #all(ConditionSetListOptions)} does with the default options. Only reading them sends
     * requests.
     *
     * @return the condition sets
     */
    public Paged<ConditionSetRead> all() {
        return all(ConditionSetListOptions.builder().build());
    }

    /**
     * Reads a condition set.
     *
     * @param conditionSet the key or ID of the condition set
     * @return the condition set
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such condition set
     * @throws PermitException if the call fails
     */
    public ConditionSetRead get(String conditionSet) {
        return api.call(
                Call.inScope(GET, conditionSet), ModelAccess.codecs().decodeConditionSetRead());
    }

    /**
     * Creates a condition set. To put it under a parent, give the ID of the parent and not its key,
     * which the API answers with an error.
     *
     * <p>The API refuses a condition set that has no conditions. It answers with status 400, so
     * this throws a plain {@link PermitApiException} and not a {@link ValidationException}.
     *
     * <p>The API also stores some conditions that it cannot apply, and this call does not report
     * it. A later {@link #get} can name the problem, in {@link
     * io.permit.client.model.ConditionSetRead#renderIssue()}.
     *
     * @param conditionSet the condition set to create
     * @return the condition set as the API stored it
     * @throws IllegalArgumentException if a user set has a resource. Only a resource set can have
     *     one, and a set without a type is a user set.
     * @throws ConflictException if there is already a condition set or a role with this key
     * @throws NotFoundException if there is no such resource or parent
     * @throws PermitApiException with status 406 if the parent has another type or resource
     * @throws ValidationException if the API does not accept the conditions. {@link
     *     PermitApiException#additionalInfo()} can hold a report for each problem.
     * @throws PermitException if the call fails
     */
    public ConditionSetRead create(ConditionSetCreate conditionSet) {
        String body =
                JsonOutput.write(conditionSet, ModelAccess.codecs().encodeConditionSetCreate());
        Map<String, @Nullable Object> set = JsonInput.parse(body, JsonInput::object);
        String userSet = ConditionSetType.USERSET.value();
        if (set.containsKey("resource_id") && userSet.equals(set.getOrDefault("type", userSet))) {
            throw new IllegalArgumentException(
                    "A user set has no resource. For a resource set, also set the type to"
                            + " RESOURCESET.");
        }
        return api.call(
                Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeConditionSetRead());
    }

    /**
     * Changes a condition set. Fields that the update leaves out stay as they are, and each field
     * that it has replaces the whole old value. A parent is given by its ID and not its key.
     *
     * <p>The API also stores some conditions that it cannot apply, and this call does not report
     * it. Checks then use the conditions from before this update until you correct them. A later
     * {@link #get} can name the problem, in {@link
     * io.permit.client.model.ConditionSetRead#renderIssue()}.
     *
     * <p>So do not empty the conditions to take access away. The API cannot apply an empty map, nor
     * an empty group in a user set without a parent, and the users keep their access. A set with a
     * parent and an empty group matches all that the parent matches. To take access away, delete
     * the rules of the set with {@link ConditionSetRulesService#delete}, or delete the set.
     *
     * @param conditionSet the key or ID of the condition set
     * @param update the changes
     * @return the condition set after the change
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such condition set or parent
     * @throws PermitApiException with status 406 if the parent has another type or resource, or is
     *     the condition set itself or a set below it
     * @throws ValidationException if the API does not accept the conditions. {@link
     *     PermitApiException#additionalInfo()} can hold a report for each problem.
     * @throws PermitException if the call fails
     */
    public ConditionSetRead update(String conditionSet, ConditionSetUpdate update) {
        String body = JsonOutput.write(update, ModelAccess.codecs().encodeConditionSetUpdate());
        return api.call(
                Call.inScope(UPDATE, conditionSet).withBody(body),
                ModelAccess.codecs().decodeConditionSetRead());
    }

    /**
     * Deletes a condition set with its rules. The API also deletes all sets below it, which {@link
     * #descendants} returns, with their rules, so users can lose access.
     *
     * @param conditionSet the key or ID of the condition set
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such condition set, unless an earlier attempt of
     *     this call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void delete(String conditionSet) {
        api.run(Call.inScope(DELETE, conditionSet));
    }

    /**
     * Reads the parent of a condition set, the parent of the parent, and so on. The API gives all
     * of them in one reply.
     *
     * @param conditionSet the key or ID of the condition set
     * @return the condition sets, from the parent up
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such condition set
     * @throws PermitException if the call fails
     */
    public List<ConditionSetRead> ancestors(String conditionSet) {
        return api.call(
                Call.inScope(ANCESTORS, conditionSet),
                JsonInput.list(ModelAccess.codecs().decodeConditionSetRead()));
    }

    /**
     * Reads the condition sets whose parent is a condition set, their own children, and so on. The
     * API gives all of them in one reply.
     *
     * @param conditionSet the key or ID of the condition set
     * @return the condition sets, in the order of the API
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such condition set
     * @throws PermitException if the call fails
     */
    public List<ConditionSetRead> descendants(String conditionSet) {
        return api.call(
                Call.inScope(DESCENDANTS, conditionSet),
                JsonInput.list(ModelAccess.codecs().decodeConditionSetRead()));
    }
}
