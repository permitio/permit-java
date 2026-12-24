package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Query;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.PolicyGuardRuleCreate;
import io.permit.client.model.PolicyGuardRuleItem;
import io.permit.client.model.PolicyGuardRuleRead;
import io.permit.client.model.PolicyGuardScopeAssociate;
import io.permit.client.model.PolicyGuardScopeCreate;
import io.permit.client.model.PolicyGuardScopeRead;
import io.permit.client.model.TaskResultPolicyGuardScopeRead;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * Policy guards, which set permissions for several projects at once and lock them there. A guard
 * scope names the projects, and its rules are the permissions. Get this service from {@link
 * Permit#policyGuards()}.
 *
 * <p>Guards belong to the organization of the API key. The project and the environment of the
 * client do not apply. The calls need an API key of the organization with admin access. With the
 * key of a project or an environment, {@link #listScopes} and {@link #allScopes} give no scopes and
 * no error, also when there is one. The other calls then throw {@link ForbiddenException} or {@link
 * NotFoundException}.
 *
 * <p>Early access: the API may change, and this client with it, also in a minor release.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/PolicyGuardsExample.java">PolicyGuardsExample</a>
 */
public final class PolicyGuardsService {
    private static final Route LIST_SCOPES =
            new Route("list_policy_guard_scopes", "GET", "/v2/policy_guards/scopes");
    private static final Route GET_SCOPE =
            new Route(
                    "get_policy_guard_scope",
                    "GET",
                    "/v2/policy_guards/scopes/{policy_guard_scope_id}");
    private static final Route CREATE_SCOPE =
            new Route("create_policy_guard_scope", "POST", "/v2/policy_guards/scopes");
    private static final Route DELETE_SCOPE =
            new Route(
                    "delete_policy_guard_scope",
                    "DELETE",
                    "/v2/policy_guards/scopes/{policy_guard_scope_id}");
    private static final Route ASSOCIATE =
            new Route(
                    "associate_policy_guard_scope",
                    "POST",
                    "/v2/policy_guards/scopes/{policy_guard_scope_id}/associate");
    private static final Route DISASSOCIATE =
            new Route(
                    "disassociate_policy_guard_scope",
                    "DELETE",
                    "/v2/policy_guards/scopes/{policy_guard_scope_id}/disassociate");
    private static final Route LIST_RULES =
            new Route(
                    "list_policy_guard_rules",
                    "GET",
                    "/v2/policy_guards/scopes/{policy_guard_scope_id}/rules");
    private static final Route CREATE_RULE =
            new Route(
                    "create_policy_guard_rule",
                    "POST",
                    "/v2/policy_guards/scopes/{policy_guard_scope_id}/rules");
    private static final Route DELETE_RULE =
            new Route(
                    "delete_policy_guard_rule",
                    "DELETE",
                    "/v2/policy_guards/scopes/{policy_guard_scope_id}/rules");

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(60);

    private final Caller api;

    PolicyGuardsService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the guard scopes.
     *
     * @param options which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<PolicyGuardScopeRead> listScopes(ListOptions options) {
        return api.list(
                Call.of(LIST_SCOPES), options, ModelAccess.codecs().decodePolicyGuardScopeRead());
    }

    /**
     * Reads the first page of the guard scopes, as {@link #listScopes(ListOptions)} does with the
     * default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<PolicyGuardScopeRead> listScopes() {
        return listScopes(ListOptions.DEFAULT);
    }

    /**
     * Returns all guard scopes. Only reading them sends requests.
     *
     * @param options the page to start at and the size of a page
     * @return the guard scopes
     */
    public Paged<PolicyGuardScopeRead> allScopes(ListOptions options) {
        return api.all(
                Call.of(LIST_SCOPES),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodePolicyGuardScopeRead());
    }

    /**
     * Returns all guard scopes, as {@link #allScopes(ListOptions)} does with the default options.
     * Only reading them sends requests.
     *
     * @return the guard scopes
     */
    public Paged<PolicyGuardScopeRead> allScopes() {
        return allScopes(ListOptions.DEFAULT);
    }

    /**
     * Reads a guard scope.
     *
     * @param scope the key or ID of the guard scope
     * @return the guard scope
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope
     * @throws PermitException if the call fails
     */
    public PolicyGuardScopeRead getScope(String scope) {
        return api.call(
                Call.of(GET_SCOPE, scope), ModelAccess.codecs().decodePolicyGuardScopeRead());
    }

    /**
     * Creates a guard scope. An organization has at most one.
     *
     * @param scope the guard scope to create
     * @return the guard scope as the API stored it
     * @throws NotFoundException if there is no such project
     * @throws ConflictException if the organization already has a guard scope
     * @throws PermitException if the call fails
     */
    public PolicyGuardScopeRead createScope(PolicyGuardScopeCreate scope) {
        String body = JsonOutput.write(scope, ModelAccess.codecs().encodePolicyGuardScopeCreate());
        return api.call(
                Call.of(CREATE_SCOPE).withBody(body),
                ModelAccess.codecs().decodePolicyGuardScopeRead());
    }

    /**
     * Deletes a guard scope. After this, no project of the organization is guarded. The permissions
     * that its rules gave stay in the projects, see {@link #deleteRule}.
     *
     * @param scope the key or ID of the guard scope
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope, unless an earlier attempt of this
     *     call may have deleted it, see {@link RetryPolicy}
     * @throws PermitException if the call fails
     */
    public void deleteScope(String scope) {
        api.run(Call.of(DELETE_SCOPE, scope));
    }

    /**
     * Adds a project to a guard scope. The API does this in a task. Check {@link
     * TaskResultPolicyGuardScopeRead#status()}: a task that failed, or is not done when the wait
     * ends, does not throw.
     *
     * @param scope the key or ID of the guard scope
     * @param project the project to add, by its key or ID
     * @param wait how long the API waits for the task, at most 60 seconds. With {@link
     *     Duration#ZERO} it replies at once. The timeout of the call is longer by this time.
     * @return the task, with the guard scope if it is done. {@link #getScope} gives the projects of
     *     the scope, and this one does not.
     * @throws IllegalArgumentException if the wait is negative or longer than 60 seconds, or if the
     *     key is blank, is {@code .} or {@code ..}, also as a part between backslashes, or holds a
     *     character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope or project
     * @throws ConflictException if the guard scope already has the project
     * @throws PermitException if the call fails
     */
    public TaskResultPolicyGuardScopeRead associateProject(
            String scope, PolicyGuardScopeAssociate project, Duration wait) {
        String body =
                JsonOutput.write(project, ModelAccess.codecs().encodePolicyGuardScopeAssociate());
        return runTask(Call.of(ASSOCIATE, scope).withBody(body), wait);
    }

    /**
     * Removes a project from a guard scope. The permissions that the rules gave stay in the
     * project, see {@link #deleteRule}.
     *
     * @param scope the key or ID of the guard scope
     * @param project the project to remove, by its key or ID
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope or project
     * @throws PermitException if the call fails
     */
    public void disassociateProject(String scope, PolicyGuardScopeAssociate project) {
        String body =
                JsonOutput.write(project, ModelAccess.codecs().encodePolicyGuardScopeAssociate());
        api.run(Call.of(DISASSOCIATE, scope).withBody(body));
    }

    /**
     * Reads one page of the rules of a guard scope.
     *
     * @param scope the key or ID of the guard scope
     * @param options which page to read
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope
     * @throws PermitException if the call fails
     */
    public Page<PolicyGuardRuleRead> listRules(String scope, ListOptions options) {
        return api.list(
                Call.of(LIST_RULES, scope),
                options,
                ModelAccess.codecs().decodePolicyGuardRuleRead());
    }

    /**
     * Reads the first page of the rules of a guard scope, as {@link #listRules(String,
     * ListOptions)} does with the default options.
     *
     * @param scope the key or ID of the guard scope
     * @return the page
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope
     * @throws PermitException if the call fails
     */
    public Page<PolicyGuardRuleRead> listRules(String scope) {
        return listRules(scope, ListOptions.DEFAULT);
    }

    /**
     * Returns all rules of a guard scope. Only reading them sends requests.
     *
     * @param scope the key or ID of the guard scope
     * @param options the page to start at and the size of a page
     * @return the rules
     */
    public Paged<PolicyGuardRuleRead> allRules(String scope, ListOptions options) {
        return api.all(
                Call.of(LIST_RULES, scope),
                Caller.MAX_PER_PAGE,
                options,
                ModelAccess.codecs().decodePolicyGuardRuleRead());
    }

    /**
     * Returns all rules of a guard scope, as {@link #allRules(String, ListOptions)} does with the
     * default options. Only reading them sends requests.
     *
     * @param scope the key or ID of the guard scope
     * @return the rules
     */
    public Paged<PolicyGuardRuleRead> allRules(String scope) {
        return allRules(scope, ListOptions.DEFAULT);
    }

    /**
     * Creates a rule, which allows or denies a permission in every project of the guard scope and
     * locks it there. The API does this in a task. Check {@link
     * TaskResultPolicyGuardScopeRead#status()}: a task that failed, or is not done when the wait
     * ends, does not throw.
     *
     * <p>Permit applies the rule to the environments in a background task, which can end after the
     * reply. Before you rely on the rule, check that the permission is as you want it in each
     * environment of the projects, for example with {@link RolesService#get} for a role or with
     * {@link ConditionSetRulesService#list} for a user set.
     *
     * <p>The rule needs a role or a user set, not both, also if it has a resource set. Use only
     * letters, digits, {@code -} and {@code _} in its keys and in the names of its attributes. Give
     * the name of an attribute alone, without {@code user.} or {@code resource.} before it, as
     * {@link io.permit.client.model.PolicyGuardConditionSet} says.
     *
     * @param scope the key or ID of the guard scope
     * @param rule the rule to create
     * @param wait how long the API waits for the task, at most 60 seconds. With {@link
     *     Duration#ZERO} it replies at once. The timeout of the call is longer by this time.
     * @return the task, with the guard scope if it is done. {@link #getScope} gives the projects of
     *     the scope, and this one does not.
     * @throws IllegalArgumentException if the wait is negative or longer than 60 seconds, or if the
     *     key is blank, is {@code .} or {@code ..}, also as a part between backslashes, or holds a
     *     character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope
     * @throws ConflictException if the scope already has this rule, also with another {@code
     *     isAllowed}, or one that only has a set more. Delete that rule first.
     * @throws PermitException if the call fails
     */
    public TaskResultPolicyGuardScopeRead createRule(
            String scope, PolicyGuardRuleCreate rule, Duration wait) {
        String body = JsonOutput.write(rule, ModelAccess.codecs().encodePolicyGuardRuleCreate());
        return runTask(Call.of(CREATE_RULE, scope).withBody(body), wait);
    }

    /**
     * Deletes the rule for a permission. Name the role, or both the user set and the resource set,
     * as the rule has them. If a set is left out, the API can delete a rule that has one.
     *
     * <p>This does not undo what the rule did. A permission that it gave stays in the projects. To
     * take it away, use {@link RolesService#removePermissions} or {@link
     * ConditionSetRulesService#delete} in each environment.
     *
     * @param scope the key or ID of the guard scope
     * @param rule the permission, with the role or the sets of the rule
     * @throws IllegalArgumentException if the key is blank, is {@code .} or {@code ..}, also as a
     *     part between backslashes, or holds a character that a path cannot hold, such as a slash
     * @throws NotFoundException if there is no such guard scope or rule
     * @throws PermitException if the call fails
     */
    public void deleteRule(String scope, PolicyGuardRuleItem rule) {
        String body = JsonOutput.write(rule, ModelAccess.codecs().encodePolicyGuardRuleItem());
        api.run(Call.of(DELETE_RULE, scope).withBody(body));
    }

    private TaskResultPolicyGuardScopeRead runTask(Call call, Duration wait) {
        if (wait.isNegative() || wait.compareTo(LONGEST_WAIT) > 0) {
            throw new IllegalArgumentException("wait is not between 0 and 60 seconds");
        }
        String seconds =
                wait.isZero()
                        ? null
                        : BigDecimal.valueOf(wait.toMillis(), 3)
                                .stripTrailingZeros()
                                .toPlainString();
        return api.call(
                call.withQuery(new Query().add("wait", seconds)).withSyncWait(wait),
                ModelAccess.codecs().decodeTaskResultPolicyGuardScopeRead());
    }
}
