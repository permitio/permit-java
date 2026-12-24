package io.permit.client;

import io.permit.client.internal.Call;
import io.permit.client.internal.Route;
import io.permit.client.internal.json.JsonInput;
import io.permit.client.internal.json.JsonOutput;
import io.permit.client.internal.json.ModelAccess;
import io.permit.client.model.ConditionSetRuleCreate;
import io.permit.client.model.ConditionSetRuleRead;
import io.permit.client.model.ConditionSetRuleRemove;

import java.util.List;

/**
 * The condition set rules of an environment. A rule gives the users of a user set a permission on
 * the resources of a resource set, see {@link ConditionSetsService}.
 *
 * <p>Get this service from {@link Permit#conditionSetRules()}.
 *
 * @see <a
 *     href="https://github.com/permitio/permit-java/blob/master/src/test/java/example/ConditionSetRulesExample.java">ConditionSetRulesExample</a>
 */
public final class ConditionSetRulesService {
    private static final Route LIST =
            new Route("list_set_permissions", "GET", "/v2/facts/{proj_id}/{env_id}/set_rules");
    private static final Route CREATE =
            new Route("assign_set_permissions", "POST", "/v2/facts/{proj_id}/{env_id}/set_rules");
    private static final Route DELETE =
            new Route(
                    "unassign_set_permissions", "DELETE", "/v2/facts/{proj_id}/{env_id}/set_rules");

    private final Caller api;

    ConditionSetRulesService(Caller api) {
        this.api = api;
    }

    /**
     * Reads one page of the rules.
     *
     * @param options the filters, and which page to read
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ConditionSetRuleRead> list(ConditionSetRuleListOptions options) {
        return api.list(
                Call.inScope(LIST).withQuery(options.query()),
                options.page(),
                ModelAccess.codecs().decodeConditionSetRuleRead());
    }

    /**
     * Reads the first page of the rules, as {@link #list(ConditionSetRuleListOptions)} does with
     * the default options.
     *
     * @return the page
     * @throws PermitException if the call fails
     */
    public Page<ConditionSetRuleRead> list() {
        return list(ConditionSetRuleListOptions.builder().build());
    }

    /**
     * Returns all rules that match. Only reading them sends requests.
     *
     * @param options the filters, the page to start at and the size of a page
     * @return the rules
     */
    public Paged<ConditionSetRuleRead> all(ConditionSetRuleListOptions options) {
        return api.all(
                Call.inScope(LIST).withQuery(options.query()),
                Caller.MAX_PER_PAGE,
                options.page(),
                ModelAccess.codecs().decodeConditionSetRuleRead());
    }

    /**
     * Returns all rules, as {@link #all(ConditionSetRuleListOptions)} does with the default
     * options. Only reading them sends requests.
     *
     * @return the rules
     */
    public Paged<ConditionSetRuleRead> all() {
        return all(ConditionSetRuleListOptions.builder().build());
    }

    /**
     * Creates a rule. After a {@link ServerException} or a {@link PermitConnectionException}, the
     * rule may exist, and {@link #list} tells.
     *
     * @param rule the user set, the permission and the resource set
     * @return the rules that the API created
     * @throws ConflictException if there is already such a rule
     * @throws NotFoundException if there is no such user set, resource set or action
     * @throws PermitException if the call fails
     */
    public List<ConditionSetRuleRead> create(ConditionSetRuleCreate rule) {
        String body = JsonOutput.write(rule, ModelAccess.codecs().encodeConditionSetRuleCreate());
        return api.call(
                Call.inScope(CREATE).withBody(body),
                JsonInput.list(ModelAccess.codecs().decodeConditionSetRuleRead()));
    }

    /**
     * Deletes a rule.
     *
     * @param rule the user set, the permission and the resource set
     * @throws NotFoundException if there is no such rule
     * @throws PermitException if the call fails
     */
    public void delete(ConditionSetRuleRemove rule) {
        String body = JsonOutput.write(rule, ModelAccess.codecs().encodeConditionSetRuleRemove());
        api.run(Call.inScope(DELETE).withBody(body));
    }
}
