package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Resend;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.GroupAddRole;
import io.permit.client.model.GroupAssignUser;
import io.permit.client.model.GroupAssignment;
import io.permit.client.model.GroupCreate;
import io.permit.client.model.GroupRead;
import io.permit.client.model.GroupRoleRead;
import io.permit.client.model.GroupUserRead;
import io.permit.client.model.GroupWithMembers;

/**
 * The groups of an environment. The members of a group are users, and they get the roles that the
 * group has on objects. A group can join another group, and its members then get the roles of that
 * group too, see {@link #joinGroup}.
 *
 * <p>A group is an object of a resource type, which is {@code group} unless {@link #create} names
 * another. The methods take a group as {@code support} for the type {@code group}, as {@code
 * team:support} for another type, or by its ID. {@code groupInstanceKey()} of a returned group is
 * the key without the type. The lists of the users, roles, children and parents of a group take the
 * key and not the ID.
 *
 * <p>A group belongs to one tenant, and its users and roles are always assigned in that tenant.
 *
 * <p>In those four lists, name a group with the key {@code direct} as {@code group:direct}. The API
 * reads {@code direct} alone as another operation.
 *
 * <p>The API reads a key in the form of a UUID as an ID. If the key of a group has that form, put
 * {@code group:} in front of it too. Otherwise the API does not find the group, and the list of its
 * users is empty. Only a {@link GroupAssignment} always takes the key alone.
 *
 * <p>Get this service from {@link Permit#groups()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/GroupsExample.java">GroupsExample</a>
 */
public final class GroupsService {
    private static final Route CREATE =
            new Route("create_group", "POST", "/v2/schema/{proj_id}/{env_id}/groups");
    private static final Route LIST =
            new Route("list_direct_group", "GET", "/v2/schema/{proj_id}/{env_id}/groups/direct");
    private static final Route GET =
            new Route(
                    "get_direct_group",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/groups/direct/{group_instance_key}");
    private static final Route DELETE =
            new Route(
                    "delete_group",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}");
    private static final Route ASSIGN_USER =
            new Route(
                    "assign_user_to_group",
                    "PUT",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/users/{user_id}");
    private static final Route REMOVE_USER =
            new Route(
                    "remove_user_from_group",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/users/{user_id}");
    private static final Route LIST_USERS =
            new Route(
                    "list_group_users",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/users");
    private static final Route ASSIGN_ROLE =
            new Route(
                    "assign_role_to_group",
                    "POST",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/roles",
                    Resend.IF_FAILED);
    private static final Route REMOVE_ROLE =
            new Route(
                    "remove_role_from_group",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/roles");
    private static final Route LIST_ROLES =
            new Route(
                    "list_group_roles",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/roles");

    /** The API answers 409 to a second request, although the first one worked. */
    private static final Route JOIN_GROUP =
            new Route(
                    "assign_group_to_group",
                    "PUT",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/assign_group",
                    Resend.IF_REFUSED);

    private static final Route LEAVE_GROUP =
            new Route(
                    "remove_group_from_group",
                    "DELETE",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/assign_group");
    private static final Route LIST_CHILDREN =
            new Route(
                    "list_group_children",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/children");
    private static final Route LIST_PARENTS =
            new Route(
                    "list_group_parents",
                    "GET",
                    "/v2/schema/{proj_id}/{env_id}/groups/{group_instance_key}/parents");

    private final Caller api;

    GroupsService(Caller api) {
        this.api = api;
    }

    /**
     * Creates a group. If the environment does not have its resource type yet, the API creates it.
     * If the type has no role {@code member}, the API also creates that role, without permissions.
     *
     * @param group the group
     * @return the new group
     * @throws NotFoundException if the tenant does not exist
     * @throws ConflictException if the group exists
     * @throws PermitException if the call fails for another reason
     */
    public GroupWithMembers create(GroupCreate group) {
        String body = JsonOutput.write(group, ModelAccess.codecs().encodeGroupCreate());
        return api.call(
                Call.inScope(CREATE).withBody(body), ModelAccess.codecs().decodeGroupWithMembers());
    }

    /**
     * Reads one page of the groups.
     *
     * @param options the filters and the page
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<GroupRead> list(GroupListOptions options) {
        return api.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeGroupRead());
    }

    /**
     * Reads the first page of the groups, as {@link #list(GroupListOptions)} does with the default
     * options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<GroupRead> list() {
        return list(GroupListOptions.builder().build());
    }

    /**
     * Returns all groups that match the filters. Only reading them sends requests.
     *
     * @param options the filters and the first page
     * @return the groups
     */
    public Paged<GroupRead> all(GroupListOptions options) {
        return api.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeGroupRead());
    }

    /**
     * Returns all groups, as {@link #all(GroupListOptions)} does with the default options. Only
     * reading them sends requests.
     *
     * @return the groups
     */
    public Paged<GroupRead> all() {
        return all(GroupListOptions.builder().build());
    }

    /**
     * Returns a group.
     *
     * @param group the key or ID of the group
     * @return the group
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group
     * @throws PermitException if the call fails for another reason
     */
    public GroupRead get(String group) {
        return api.call(Call.inScope(GET, group), ModelAccess.codecs().decodeGroupRead());
    }

    /**
     * Deletes a group. Its members lose the roles that they had through it.
     *
     * <p>If this was the last object of its resource type, the API also deletes the role {@code
     * member} of the type with the permissions that you gave it. {@link #create} makes the role
     * again, but without permissions.
     *
     * @param group the key or ID of the group
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group, unless an earlier attempt of this call
     *     may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails for another reason
     */
    public void delete(String group) {
        api.run(Call.inScope(DELETE, group));
    }

    /**
     * Makes a user a member of a group.
     *
     * <p>The {@code tenant} of the assignment is the tenant of the group, not one of the user. The
     * API requires it but does not use it: the user is always assigned in the tenant of the group.
     *
     * @param user the key or ID of the user
     * @param group the key or ID of the group
     * @param assignment the tenant of the group
     * @return the group
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group or user
     * @throws PermitException if the call fails for another reason
     */
    public GroupWithMembers assignUserToGroup(
            String user, String group, GroupAssignUser assignment) {
        return api.call(
                Call.inScope(ASSIGN_USER, group, user).withBody(json(assignment)),
                ModelAccess.codecs().decodeGroupWithMembers());
    }

    /**
     * Removes a user from a group. Removing one who is not a member also succeeds. The {@code
     * tenant} of the assignment is the tenant of the group, as in {@link #assignUserToGroup}.
     *
     * @param user the key or ID of the user
     * @param group the key or ID of the group
     * @param assignment the tenant of the group
     * @throws IllegalArgumentException if a key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group or user
     * @throws PermitException if the call fails for another reason
     */
    public void removeUserFromGroup(String user, String group, GroupAssignUser assignment) {
        api.run(Call.inScope(REMOVE_USER, group, user).withBody(json(assignment)));
    }

    /**
     * Reads one page of the users who are members of a group.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the page
     * @return the page, without users if there is no such group
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupUserRead> listUsers(String group, ListOptions options) {
        return api.list(
                Call.inScope(LIST_USERS, group),
                options,
                ModelAccess.codecs().decodeGroupUserRead());
    }

    /**
     * Reads the first page of the users who are members of a group, as {@link #listUsers(String,
     * ListOptions)} does with the default options.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the page, without users if there is no such group
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupUserRead> listUsers(String group) {
        return listUsers(group, ListOptions.DEFAULT);
    }

    /**
     * Returns all users who are members of a group. Only reading them sends requests.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the first page
     * @return the users
     */
    public Paged<GroupUserRead> allUsers(String group, ListOptions options) {
        return api.all(
                Call.inScope(LIST_USERS, group),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeGroupUserRead());
    }

    /**
     * Returns all users who are members of a group, as {@link #allUsers(String, ListOptions)} does
     * with the default options. Only reading them sends requests.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the users
     */
    public Paged<GroupUserRead> allUsers(String group) {
        return allUsers(group, ListOptions.DEFAULT);
    }

    /**
     * Gives a group a role on an object. The members of the group get the role. If the object does
     * not exist, the API creates it in the tenant of the group. Name the object by its key: the API
     * reads an ID here as the key of a new object.
     *
     * <p>The {@code tenant} of the role is the tenant of the group. The API requires it but does
     * not use it: the role is always assigned in the tenant of the group.
     *
     * @param group the key or ID of the group
     * @param role the role, the object and the tenant of the group
     * @return the group
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group, role or resource type
     * @throws ConflictException if the object is in another tenant than the group
     * @throws PermitException if the call fails for another reason
     */
    public GroupWithMembers assignRoleToGroup(String group, GroupAddRole role) {
        return api.call(
                Call.inScope(ASSIGN_ROLE, group).withBody(json(role)),
                ModelAccess.codecs().decodeGroupWithMembers());
    }

    /**
     * Takes a role on an object from a group. The {@code tenant} of the role is the tenant of the
     * group, as in {@link #assignRoleToGroup}.
     *
     * <p>If the group does not have the role, the call either succeeds or throws {@link
     * NotFoundException}, depending on the roles of the other groups.
     *
     * @param group the key or ID of the group
     * @param role the role, the object and the tenant of the group
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group, role or object. It can also mean that
     *     the group does not have the role, for example because an earlier attempt of this call
     *     took it from the group, see {@link RetryPolicy}
     * @throws PermitException if the call fails for another reason
     */
    public void removeRoleFromGroup(String group, GroupAddRole role) {
        api.run(Call.inScope(REMOVE_ROLE, group).withBody(json(role)));
    }

    /**
     * Reads one page of the roles that a group has on objects. To review or remove the access of a
     * group, see {@link #allRoles(String, ListOptions)}.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the page
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupRoleRead> listRoles(String group, ListOptions options) {
        return api.list(
                Call.inScope(LIST_ROLES, group),
                options,
                ModelAccess.codecs().decodeGroupRoleRead());
    }

    /**
     * Reads the first page of the roles that a group has on objects, as {@link #listRoles(String,
     * ListOptions)} does with the default options.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupRoleRead> listRoles(String group) {
        return listRoles(group, ListOptions.DEFAULT);
    }

    /**
     * Returns the roles that a group has on objects. Only reading them sends requests.
     *
     * <p>The groups that this group joined are not in this list, and their roles also count for its
     * members. To review or remove the access of a group, read {@link
     * RelationshipTuplesService#all(RelationshipTupleListOptions)} with the group as the subject,
     * such as {@code group:support}. Each tuple names an object, or a group that this group joined.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the first page
     * @return the roles
     */
    public Paged<GroupRoleRead> allRoles(String group, ListOptions options) {
        return api.all(
                Call.inScope(LIST_ROLES, group),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeGroupRoleRead());
    }

    /**
     * Returns the roles that a group has on objects, as {@link #allRoles(String, ListOptions)} does
     * with the default options. Only reading them sends requests.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the roles
     */
    public Paged<GroupRoleRead> allRoles(String group) {
        return allRoles(group, ListOptions.DEFAULT);
    }

    /**
     * Lets a group join another group of the same resource type, so that its members get the roles
     * of the group that it joins, and not the reverse.
     *
     * <p>For example, if {@code backend} joins {@code engineering}, the members of {@code backend}
     * get the roles of {@code engineering}. The members of {@code engineering} get nothing from
     * {@code backend}. The API calls {@code engineering} a child of {@code backend}, see {@link
     * #listChildren}.
     *
     * <p>If the reply is lost, the SDK does not send the request again, because the API refuses a
     * group that has joined already.
     *
     * @param member the key or ID of the group that joins, such as {@code backend}
     * @param group the group that it joins, such as {@code engineering}, by its ID or by its key
     *     without the resource type
     * @return the group that joins
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if one of the groups does not exist
     * @throws ConflictException if the group has joined the other one already
     * @throws PermitException if the call fails for another reason
     */
    public GroupWithMembers joinGroup(String member, GroupAssignment group) {
        return api.call(
                Call.inScope(JOIN_GROUP, member).withBody(json(group)),
                ModelAccess.codecs().decodeGroupWithMembers());
    }

    /**
     * Lets a group leave a group that it joined with {@link #joinGroup}. Its members lose the roles
     * that they had through that group. Leaving a group that it has not joined also succeeds.
     *
     * @param member the key or ID of the group that leaves
     * @param group the group that it leaves, by its ID or by its key without the resource type
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if one of the groups does not exist, or no group of this resource
     *     type has ever joined another
     * @throws PermitException if the call fails for another reason
     */
    public void leaveGroup(String member, GroupAssignment group) {
        api.run(Call.inScope(LEAVE_GROUP, member).withBody(json(group)));
    }

    /**
     * Reads one page of the children of a group: the groups that it has joined. The members of the
     * group get the roles of its children.
     *
     * <p>Name a group from this list by its type and its key, such as {@code team:support}. Its
     * {@code id()} is the ID of the relationship between the two groups, not of the group.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the page
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupRead> listChildren(String group, ListOptions options) {
        return api.list(
                Call.inScope(LIST_CHILDREN, group),
                options,
                ModelAccess.codecs().decodeGroupRead());
    }

    /**
     * Reads the first page of the children of a group, as {@link #listChildren(String,
     * ListOptions)} does with the default options.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupRead> listChildren(String group) {
        return listChildren(group, ListOptions.DEFAULT);
    }

    /**
     * Returns all children of a group: the groups that it has joined, as in {@link #listChildren}.
     * Only reading them sends requests.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the first page
     * @return the groups
     */
    public Paged<GroupRead> allChildren(String group, ListOptions options) {
        return api.all(
                Call.inScope(LIST_CHILDREN, group),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeGroupRead());
    }

    /**
     * Returns all children of a group, as {@link #allChildren(String, ListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the groups
     */
    public Paged<GroupRead> allChildren(String group) {
        return allChildren(group, ListOptions.DEFAULT);
    }

    /**
     * Reads one page of the parents of a group: the groups that have joined it. The members of the
     * parents get the roles of the group.
     *
     * <p>Name a group from this list by its type and its key, such as {@code team:support}. Its
     * {@code id()} is the ID of the relationship between the two groups, not of the group.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the page
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupRead> listParents(String group, ListOptions options) {
        return api.list(
                Call.inScope(LIST_PARENTS, group), options, ModelAccess.codecs().decodeGroupRead());
    }

    /**
     * Reads the first page of the parents of a group, as {@link #listParents(String, ListOptions)}
     * does with the default options.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a slash
     * @throws NotFoundException if there is no such group
     * @throws PermitException if the call fails for another reason
     */
    public Page<GroupRead> listParents(String group) {
        return listParents(group, ListOptions.DEFAULT);
    }

    /**
     * Returns all parents of a group: the groups that have joined it, as in {@link #listParents}.
     * Only reading them sends requests.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @param options the first page
     * @return the groups
     */
    public Paged<GroupRead> allParents(String group, ListOptions options) {
        return api.all(
                Call.inScope(LIST_PARENTS, group),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodeGroupRead());
    }

    /**
     * Returns all parents of a group, as {@link #allParents(String, ListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * <p>Early access: the API may change, and this client with it, also in a minor release.
     *
     * @param group the key of the group, not its ID
     * @return the groups
     */
    public Paged<GroupRead> allParents(String group) {
        return allParents(group, ListOptions.DEFAULT);
    }

    private static String json(GroupAssignUser body) {
        return JsonOutput.write(body, ModelAccess.codecs().encodeGroupAssignUser());
    }

    private static String json(GroupAddRole body) {
        return JsonOutput.write(body, ModelAccess.codecs().encodeGroupAddRole());
    }

    private static String json(GroupAssignment body) {
        return JsonOutput.write(body, ModelAccess.codecs().encodeGroupAssignment());
    }
}
