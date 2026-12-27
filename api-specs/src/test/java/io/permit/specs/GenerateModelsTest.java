package io.permit.specs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Plants one change at a time in a copy of the committed files. */
class GenerateModelsTest {
    private static final Path SPECS = Path.of(System.getProperty("specs.dir"));
    private static final String MODELS = "src/main/java/io/permit/client/model/";

    private static final String LIST = "{\"type\": \"array\", \"items\": {\"type\": \"string\"}}";
    private static final String TEXTS =
            "{\"type\": \"object\", \"additionalProperties\": {\"type\": \"string\"}}";

    private final List<String> problems = new ArrayList<>();
    private final JsonObject spec;
    private final JsonObject registry = CheckSpecs.registry(SPECS);
    private final JsonObject behaviour = Json.read(SPECS.resolve("behaviour.json"));
    private final JsonObject models = Json.read(SPECS.resolve("models.json"));

    GenerateModelsTest() throws IOException {
        Map<String, JsonObject> specs = PinnedSpecs.load(SPECS, problems);
        Corrections.apply(Json.read(SPECS.resolve("corrections.json")), specs);
        spec = specs.get(PinnedSpecs.CONTROL_PLANE);
    }

    private Map<String, String> generate() {
        return GenerateModels.generate(spec, registry, behaviour, models, problems);
    }

    private String source(String name) {
        String source = generate().get(MODELS + name + ".java");
        assertEquals(List.of(), problems);
        return source;
    }

    private JsonObject schema(String name) {
        return Schemas.all(spec).getAsJsonObject(name);
    }

    private JsonObject property(String schema, String field) {
        return schema(schema).getAsJsonObject("properties").getAsJsonObject(field);
    }

    private JsonObject row(String key, String value) {
        String list = key.equals("field") ? "fields" : "models";
        for (var row : models.getAsJsonArray(list)) {
            if (value.equals(Json.text(row.getAsJsonObject(), key))) return row.getAsJsonObject();
        }
        throw new AssertionError("No row for " + value);
    }

    private void assertProblem(String expected) {
        assertEquals(Map.of(), generate());
        assertTrue(problems.stream().anyMatch(p -> p.contains(expected)), problems::toString);
    }

    @Test
    void acceptsTheCommittedFilesAndGivesTheSameTextAgain() {
        Map<String, String> files = generate();
        assertEquals(List.of(), problems);
        assertEquals(files, generate());
        assertTrue(files.containsKey(MODELS + "UserRead.java"));
    }

    @Test
    void aRenamedSchemaFailsAndDoesNotRenameTheClass() {
        JsonObject schemas = Schemas.all(spec);
        schemas.add("UserOut", schemas.remove("UserRead"));
        JsonObject renamed =
                Json.parse(spec.toString().replace("schemas/UserRead\"", "schemas/UserOut\""));
        assertEquals(
                Map.of(), GenerateModels.generate(renamed, registry, behaviour, models, problems));
        assertTrue(problems.get(0).contains("The schema UserOut has no row"), problems::toString);
        assertTrue(
                problems.contains("models.json has a row for UserRead, which no model uses."),
                problems::toString);
    }

    @ParameterizedTest
    @ValueSource(strings = {"APIUser", "UserID", "UserIDRead", "PDPs"})
    void aClassNameWritesAnAcronymAsAWord(String name) {
        row("schema", "UserRead").addProperty("class", name);
        assertProblem("write the acronym in " + name + " as a word");
    }

    @Test
    void theClassNameOfAFieldWritesAnAcronymAsAWord() {
        row("field", "MappingRule.url_type").addProperty("class", "MappingRuleURLType");
        assertProblem("write the acronym in MappingRuleURLType as a word");
    }

    @Test
    void aWordOfOneLetterIsNoAcronym() {
        row("schema", "UserRead").addProperty("class", "UserARead");
        assertTrue(source("UserARead").contains("public final class UserARead"));
    }

    @Test
    void aClassNameIsUsedOnce() {
        row("schema", "UserRead").addProperty("class", "UserCreate");
        assertProblem("uses the class UserCreate twice");
    }

    @Test
    void schemasWithTheSameFieldsCanShareAClass() {
        Map<String, String> files = generate();
        assertEquals(List.of(), problems);
        assertTrue(files.containsKey(MODELS + "AccessRequestRead.java"));
        assertFalse(files.containsKey(MODELS + "AccessRequestApproved.java"));
        assertFalse(files.get(MODELS + "GeneratedCodecs.java").contains("AccessRequestApproved"));
    }

    @ParameterizedTest
    @CsvSource({
        "added, '{\"type\": \"string\"}'",
        "project_id, '{\"type\": \"integer\"}'",
        "project_id, '{\"anyOf\": [{\"format\": \"uuid\", \"type\": \"string\"}, {\"type\":"
                + " \"null\"}]}'",
    })
    void schemasWithOtherFieldsCannotShareAClass(String field, String definition) {
        schema("AccessRequestApproved")
                .getAsJsonObject("properties")
                .add(field, Json.parse(definition));
        assertProblem("AccessRequestApproved and AccessRequestRead differ in [" + field + "]");
    }

    @Test
    void schemasThatNeedOtherFieldsCannotShareAClass() {
        JsonArray required = schema("AccessRequestApproved").getAsJsonArray("required");
        String field = required.remove(0).getAsString();
        assertProblem("AccessRequestApproved and AccessRequestRead differ in [" + field + "]");
    }

    @Test
    void aDescriptionDoesNotKeepSchemasApart() {
        property("AccessRequestApproved", "project_id").addProperty("description", "Another text");
        assertTrue(source("AccessRequestRead").contains("class AccessRequestRead"));
    }

    @Test
    void aSharedClassCanHaveAFieldThatOnlySomeCallsReturn() {
        String source = source("EnvironmentRead");
        assertTrue(source.contains("public @Nullable String emailConfiguration()"), source);
        String text = source.replaceAll("\\s+\\*? *", " ");
        assertTrue(
                text.contains(
                        "Only {@code permit.environments().all(...)}, {@code"
                                + " permit.environments().get(...)} and {@code"
                                + " permit.environments().list(...)} return it."),
                text);
        assertTrue(
                text.contains(
                        "@return the email configuration, or null if there is none, or the call"
                                + " does not return it"),
                text);
        assertTrue(text.contains("@return the description, or null if there is none /"), text);
        assertFalse(source.contains("requirePresent(\"email_configuration\""), source);
    }

    @Test
    void theFieldThatOnlySomeCallsReturnIsNamed() {
        row("schema", "EnvironmentReadWithEmailConfig").remove("adds");
        assertProblem("differ in [email_configuration]");
    }

    @Test
    void aFieldThatEveryCallReturnsIsNotNamed() {
        schema("EnvironmentRead")
                .getAsJsonObject("properties")
                .add(
                        "email_configuration",
                        property("EnvironmentReadWithEmailConfig", "email_configuration"));
        assertProblem("differ in [email_configuration]");
    }

    @Test
    void aSharedClassNeedsAClass() {
        row("schema", "AccessRequestApproved").addProperty("of", "AccessRequestDenied");
        assertProblem("AccessRequestApproved shares the class of AccessRequestDenied, which has");
    }

    @Test
    void aSharedSchemaThatIsGoneFails() {
        row("schema", "AccessRequestApproved").addProperty("schema", "AccessRequestGone");
        assertProblem("models.json has a row for AccessRequestGone, which no model uses.");
    }

    @Test
    void aNameCanApplyToOneModel() {
        schema("UserRead").getAsJsonObject("properties").add("env", property("UserRead", "key"));
        assertTrue(source("ApiKeyRead").contains("EnvironmentRead environment()"));
        assertTrue(source("UserRead").contains("String env()"));
        assertTrue(source("OperationApprovalRead").contains("Returns the details."));
        assertTrue(source("AuditLogRead").contains("Returns the environment ID."));
    }

    @Test
    void aNoteSaysWhatTheSpecDoesNot() {
        JsonObject notes = models.getAsJsonObject("notes");
        notes.addProperty("UserRead", "Use `key()` here.");
        notes.addProperty("UserRead.key", "A note.");
        property("UserRead", "key").addProperty("description", "The text of the spec.");
        String text = source("UserRead").replaceAll("(\\s+\\*?)+ *", " ");
        assertTrue(text.contains(". Use {@code key()} here. / public final class"), text);
        assertTrue(text.contains("Returns the key. <p>A note. <p>The text of the spec."), text);
    }

    @Test
    void aNoteForAFieldThatIsGoneFails() {
        models.getAsJsonObject("notes").addProperty("UserRead.gone", "A note.");
        assertProblem("models.json has a row for UserRead.gone, which no model uses.");
    }

    @Test
    void theClassOfAnObjectThatTheClientReadsNamesItsCalls() {
        String source = source("ResourceRoleRead").replaceAll("\\s+\\*? *", " ");
        assertTrue(source.contains("{@code permit.resourceRoles().ancestors(...)}"), source);
    }

    @ParameterizedTest
    @ValueSource(strings = {"client_token", "api_key", "session_cookie", "password", "auth_url"})
    void aFieldThatCanHoldACredentialNeedsADecision(String field) {
        schema("UserRead").getAsJsonObject("properties").add(field, property("UserRead", "key"));
        assertProblem("UserRead." + field + " can hold a credential");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "contact_email",
                "invited_by_first_name",
                "full_name",
                "nickname",
                "username",
                "member_name",
                "phone",
                "avatar",
                "picture",
                "address",
                "birth_date",
                "name"
            })
    void aFieldThatCanHoldPersonalDataNeedsADecision(String field) {
        schema("UserRead").getAsJsonObject("properties").add(field, property("UserRead", "key"));
        assertProblem("UserRead." + field + " can hold personal data. Give *." + field + " a row");
    }

    @Test
    void theNameOfAThingIsNotPersonalData() {
        assertTrue(source("TenantRead").contains(".add(\"name\", name)"));
        assertTrue(source("RoleRead").contains(".add(\"name\", name)"));
        assertEquals(List.of(), problems);
    }

    @Test
    void theDecisionAboutPersonalDataAppliesToTheNameInEveryModel() {
        JsonObject email = property("UserRead", "email");
        schema("TenantRead").getAsJsonObject("properties").add("email", email);
        assertTrue(source("TenantRead").contains(".redact(\"email\", email)"));
        assertEquals(List.of(), problems);
    }

    @ParameterizedTest
    @CsvSource({
        "UserRead, first_name, false",
        "ApiKeyRead, secret, true",
        "ElementsLogin, token, true",
    })
    void aCredentialHasItsOwnType(String schema, String field, boolean secret) {
        String accessor = source(schema).split("public @Nullable ")[0];
        assertEquals(secret, accessor.contains("@Nullable Secret " + field));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"type\": \"object\"}",
                "{\"type\": \"array\", \"items\": {\"type\": \"object\"}}",
                "{\"anyOf\": [{\"type\": \"object\"}, {\"type\": \"null\"}]}"
            })
    void aFieldWithAnyContentNeedsADecision(String definition) {
        schema("UserRead").getAsJsonObject("properties").add("extras", Json.parse(definition));
        assertProblem("UserRead.extras can hold any content");
    }

    @Test
    void theDecisionAboutAnyContentAppliesToTheNameInEveryModel() {
        schema("UserRead")
                .getAsJsonObject("properties")
                .add("settings", Json.parse("{\"type\": \"object\"}"));
        assertTrue(source("UserRead").contains(".redact(\"settings\", settings)"));
        assertTrue(source("ConditionSetRead").contains(".add(\"conditions\", conditions)"));
    }

    @Test
    void theDecisionAboutAnyContentIsToPrintOrToRedact() {
        row("field", "*.settings").addProperty("as", "omitted");
        assertProblem("models.json has an invalid field");
    }

    @Test
    void aDecisionAboutAnyContentThatNoFieldNeedsFails() {
        row("field", "*.settings").addProperty("field", "*.setting");
        assertProblem("models.json has a row for *.setting, which no model uses.");
    }

    @Test
    void anOmittedFieldBringsNoClass() {
        Map<String, String> files = generate();
        assertFalse(files.get(MODELS + "ApiKeyRead.java").contains("createdByMember"));
        assertFalse(files.get(MODELS + "PdpConfigRead.java").contains("client_secret"));
        assertFalse(files.containsKey(MODELS + "OrgMemberRead.java"));
    }

    @Test
    void anEnumThatOnlyAQueryParameterUsesGetsAClass() {
        String source = source("AuditLogQueryType");
        assertTrue(source.contains("Sent by {@code permit.auditLogs().list(...)}."), source);
        assertTrue(source.contains("new AuditLogQueryType(\"get_user_permissions\")"), source);
    }

    @Test
    void aSchemaOfAQueryParameterNeedsADecision() {
        models.getAsJsonArray("models").remove(row("schema", "AuditLogQueryType"));
        assertProblem("The schema AuditLogQueryType has no row");
    }

    @Test
    void anOmittedSchemaHasAReasonAndNoClass() {
        assertFalse(generate().containsKey(MODELS + "AuditLogSortKey.java"));
        assertEquals(List.of(), problems);
        row("schema", "AuditLogSortKey").remove("reason");
        assertProblem("AuditLogSortKey needs a reason");
    }

    @Test
    void aBodyCannotHoldAnOmittedSchema() {
        JsonObject row = row("schema", "UserRead");
        row.remove("class");
        row.addProperty("as", "omitted");
        row.addProperty("reason", "a test");
        assertProblem("UserRead is omitted, and a request or a reply holds it");
    }

    @Test
    void aBuilderNamesTheLimitsOfAnyContent() {
        String limits = "or a number is outside -2^63 to 2^64-1";
        String[] user = source("UserCreate").split("public ");
        for (int i = 1; i < user.length; i++) {
            boolean attributes = user[i].startsWith("Builder attributes(");
            assertEquals(attributes, user[i - 1].contains(limits), user[i]);
        }
        assertTrue(source("Jwks").split("static Builder builder")[0].contains(limits));
    }

    @Test
    void aBuilderRefusesABlankKey() {
        String source = source("UserRoleRemove").replaceAll("\\s+\\*? *", " ");
        for (String expected :
                List.of(
                        "this.tenant = JsonValues.notBlank(\"tenant\", tenant);",
                        "@return a builder @throws IllegalArgumentException if the tenant is blank",
                        "this.resourceInstance = JsonValues.notBlank(\"resourceInstance\",",
                        "@return this builder @throws IllegalArgumentException if the resource",
                        "this.role = Objects.requireNonNull(role, \"role\");")) {
            assertTrue(source.contains(expected), expected);
        }
    }

    @Test
    void aBuilderAcceptsABlankTenantThatTheApiDoesNotUse() {
        String source = source("GroupAddRole").replaceAll("\\s+\\*? *", " ");
        for (String expected :
                List.of(
                        "this.tenant = Objects.requireNonNull(tenant, \"tenant\");",
                        "this.resourceInstance = JsonValues.notBlank(\"resourceInstance\",",
                        "@throws IllegalArgumentException if the resource instance is blank")) {
            assertTrue(source.contains(expected), expected);
        }
    }

    @Test
    void theJavadocNamesEachKeyThatABuilderRefuses() {
        models.getAsJsonArray("notBlank").add("UserRoleRemove.role");
        assertTrue(source("UserRoleRemove").contains("if the role or the tenant is blank"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"UserRead.key", "UserCreate.attributes"})
    void onlyATextOfARequestCanBeABlankKey(String field) {
        models.getAsJsonArray("notBlank").add(field);
        assertProblem(field + " is in notBlank of models.json, and is no text of a request.");
    }

    @Test
    void aBlankKeyOfAFieldThatIsGoneFails() {
        models.getAsJsonArray("notBlank").add("UserRoleRemove.gone");
        assertProblem("models.json has a row for UserRoleRemove.gone, which no model uses.");
    }

    @Test
    void aBodyWithOneListGetsAnEncoderAndNoClass() {
        Map<String, String> files = generate();
        assertEquals(List.of(), problems);
        assertFalse(files.containsKey(MODELS + "UserCreateBulkOperation.java"));
        String codecs = files.get(MODELS + "GeneratedCodecs.java");
        assertTrue(
                codecs.contains(
                        "JsonOutput.Encoder<List<UserCreate>> encodeUserCreateBulkOperation()"),
                codecs);
        assertTrue(codecs.contains("out.field(\"operations\", JsonValues.copy(items)"), codecs);
        String item = files.get(MODELS + "RoleCreateBulk.java");
        assertTrue(item.contains("Sent by {@code permit.roles().bulkReplace(...)}."), item);
    }

    @Test
    void aBodyWithOneListCannotGetAnotherField() {
        schema("UserCreateBulkOperation")
                .getAsJsonObject("properties")
                .add("dry_run", property("UserRead", "key"));
        assertProblem("UserCreateBulkOperation is not a request body with one list");
    }

    @Test
    void aBodyWithOneListCannotMakeItOptional() {
        schema("UserCreateBulkOperation").remove("required");
        assertProblem("UserCreateBulkOperation is not a request body with one list");
    }

    @Test
    void aReplyCannotBeABodyWithOneList() {
        JsonObject row = row("schema", "UserRead");
        row.remove("class");
        row.addProperty("as", "list");
        assertProblem("UserRead is not a request body with one list");
    }

    @Test
    void aSchemaThatTheClientHandlesHasAReasonAndNoClass() {
        Map<String, String> files = generate();
        assertEquals(List.of(), problems);
        assertFalse(files.containsKey(MODELS + "UserLoginRequestInput.java"));
        assertFalse(files.get(MODELS + "GeneratedCodecs.java").contains("UserLoginRequestInput"));
        row("schema", "UserLoginRequestInput").remove("reason");
        assertProblem("UserLoginRequestInput needs a reason");
    }

    @ParameterizedTest
    @ValueSource(strings = {"UserLoginRequestInput", "APIKeyScopeRead"})
    void aSchemaThatTheClientHandlesKeepsItsFields(String name) {
        schema(name).getAsJsonObject("properties").add("extra", property("UserRead", "key"));
        assertProblem(name + " has other fields now");
    }

    @Test
    void theOrderOfRequiredValuesIsDecidedHere() {
        JsonArray required = schema("ResourceCreate").getAsJsonArray("required");
        String before = source("ResourceCreate");
        required.add(required.remove(0));
        assertEquals(before, source("ResourceCreate"));
        required.add("description");
        schema("ResourceCreate")
                .getAsJsonObject("properties")
                .add("description", property("UserRead", "key"));
        assertProblem("required of ResourceCreate must list [actions, description, key, name]");
    }

    @Test
    void onlyAFieldThatNullClearsCanBeCleared() {
        assertTrue(source("UserUpdate").contains("clearEmail()"));
        assertFalse(source("UserCreate").contains("clear"));
        for (var row : behaviour.getAsJsonArray("nulls")) {
            if (Json.text(row.getAsJsonObject(), "field").equals("UserUpdate.email")) {
                row.getAsJsonObject().addProperty("null", "ignored");
            }
        }
        assertFalse(source("UserUpdate").contains("clearEmail()"));
    }

    @ParameterizedTest
    @CsvSource({
        "GroupRoleRead, true", // only the group routes whose summary says EAP
        "GroupUserRead, true",
        "ElementsConfigRead, true",
        "PolicyGuardScopeRead, true",
        "GroupRead, false", // also the reply of a released route
        "UserRead, false",
    })
    void marksWhatOnlyEarlyAccessOperationsUse(String schema, boolean earlyAccess) {
        String text = source(schema).replaceAll("\\s+\\*? *", " ");
        assertEquals(
                earlyAccess,
                text.contains(
                        "<p>Early access: the API may change, and this client with it, also in a"
                                + " minor release."));
    }

    @Test
    void theFourGroupMemberRoutesAreEarlyAccess() {
        List<String> found =
                Operation.of(spec).stream()
                        .filter(o -> o.route().matches("GET .*/groups/\\{[a-z_]+}/[a-z]+"))
                        .map(o -> o.id() + " " + o.stage())
                        .sorted()
                        .toList();
        assertEquals(
                List.of(
                        "list_group_children early-access",
                        "list_group_parents early-access",
                        "list_group_roles early-access",
                        "list_group_users early-access"),
                found);
    }

    @Test
    void escapesTheTextOfTheSpec() {
        property("UserRead", "key")
                .addProperty("description", "a <b> & `c<d>` @see */ {@link X}\n\nnext `e`");
        assertTrue(
                source("UserRead")
                        .contains(
                                " * <p>A &lt;b&gt; &amp; {@code c<d>} &#64;see *&#47; {&#64;link"
                                        + " X}.\n *\n * <p>Next {@code e}.\n"));
    }

    @Test
    void describesTheRequiredValuesOfABuilder() {
        property("TenantCreate", "key").addProperty("description", "a <b>\n\nnext `e`");
        property("TenantCreate", "name").remove("description");
        String source = source("TenantCreate");
        assertTrue(source.contains(" * @param key the key. A &lt;b&gt;. Next {@code e}.\n"));
        assertTrue(source.contains(" * @param name the name\n"));
    }

    @Test
    void correctsTheSpellingUntilTheSpecDoes() {
        assertTrue(source("TenantRead").contains("<p>Arbitrary tenant attributes"));
        models.getAsJsonObject("spelling").addProperty("corrected upstream", "");
        assertProblem("a row for corrected upstream, which no model uses");
    }

    @Test
    void anEmptyResultThatGetsFieldsNeedsAClass() {
        JsonObject properties = new JsonObject();
        properties.add("created", property("RoleCreateBulkOperationResult", "created"));
        schema("UserCreateBulkOperationResult").add("properties", properties);
        assertProblem("UserCreateBulkOperationResult has fields now");
    }

    @Test
    void aFormThatTheGeneratorDoesNotKnowFails() {
        JsonObject forms =
                Json.parse("{\"anyOf\": [{\"type\": \"integer\"}, {\"type\": \"string\"}]}");
        schema("UserRead").getAsJsonObject("properties").add("key", forms);
        assertProblem("UserRead.key has several forms");
        problems.clear();
        schema("UserRead")
                .getAsJsonObject("properties")
                .add("key", Json.parse("{\"type\": \"number\"}"));
        assertProblem("UserRead.key has a type that the generator does not know: number");
    }

    @Test
    void aFieldRowNeedsAUseAndAReason() {
        row("field", "PDPConfigRead.client_secret").remove("reason");
        assertProblem("PDPConfigRead.client_secret needs a reason");
        problems.clear();
        schema("APIKeyRead").getAsJsonObject("properties").remove("secret");
        assertProblem("a row for APIKeyRead.secret, which no model uses");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"oneOf\": [{\"type\": \"string\"}, {\"type\": \"integer\"}]}",
                "{\"allOf\": [{\"$ref\": \"#/components/schemas/UserRole\"}]}",
                "{\"const\": \"a\"}"
            })
    void aFormWithAnotherKeywordIsNotAnyContent(String definition) {
        // The name has a row for any content, which must not hide the new form.
        schema("UserRead").getAsJsonObject("properties").add("settings", Json.parse(definition));
        assertProblem("UserRead.settings has a form that the generator does not know");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"type\": \"string\"}",
                "{\"type\": \"array\", \"items\": {\"type\": \"string\"}}",
                "{\"anyOf\": [{\"type\": \"object\"}, {\"type\": \"object\"}]}",
                "{\"type\": \"object\", \"additionalProperties\": {\"type\": \"string\"}}",
                "{\"type\": \"object\", \"oneOf\": []}",
                "{\"type\": \"object\", \"allOf\": []}",
                "{\"type\": \"object\", \"anyOf\": []}",
                "{\"type\": \"object\", \"patternProperties\": {}}"
            })
    void aSchemaThatIsNoObjectWithFieldsFails(String definition) {
        Schemas.all(spec).add("UserRole", Json.parse(definition));
        assertProblem("UserRole is not an object with fixed fields");
    }

    @Test
    void anEmptyResultThatBecomesAListFails() {
        Schemas.all(spec)
                .add(
                        "UserCreateBulkOperationResult",
                        Json.parse("{\"type\": \"array\", \"items\": {\"type\": \"string\"}}"));
        assertProblem("UserCreateBulkOperationResult is not an object with fixed fields");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"type\": \"array\", \"items\": {\"anyOf\": [{\"type\": \"string\"}, {\"type\":"
                        + " \"null\"}]}}",
                "{\"type\": \"object\", \"patternProperties\": {\"^a$\": {\"anyOf\": [{\"type\":"
                        + " \"string\"}, {\"type\": \"null\"}]}, \"^b$\": {\"type\": \"string\"}}}"
            })
    void aListOrMapThatTheGeneratorCannotReadFails(String definition) {
        schema("UserRead").getAsJsonObject("properties").add("parts", Json.parse(definition));
        assertProblem(
                definition.contains("patternProperties")
                        ? "UserRead.parts is a map with several kinds of keys"
                        : "UserRead.parts holds values that can be null");
    }

    @Test
    void aListInPlaceOfATextHoldsTexts() {
        property("JwksConfig", "audience")
                .add(
                        "anyOf",
                        Json.parse(
                                        "{\"a\": [{\"type\": \"string\"}, {\"type\": \"array\","
                                                + " \"items\": {\"type\": \"integer\"}}]}")
                                .get("a"));
        assertProblem("JwksConfig.audience has several forms");
    }

    @Test
    void aDecisionAboutTheTypeOfAFieldStopsWhenTheFieldChanges() {
        JsonObject text = Json.parse("{\"type\": \"string\"}");
        JsonObject properties = schema("AuditLogObjectsModel").getAsJsonObject("properties");
        properties.add("project_object", text);
        assertProblem("AuditLogObjectsModel.project_object is not an object any more");
        problems.clear();
        schema("APIKeyRead")
                .getAsJsonObject("properties")
                .add("secret", Json.parse("{\"type\": \"object\"}"));
        assertProblem("APIKeyRead.secret is not a text any more");
    }

    @Test
    void aRequiredFieldWithAnyContentMustBeThere() {
        schema("AuditLogModel").getAsJsonArray("required").add("context");
        String source = source("AuditLogRead");
        assertTrue(source.contains("requirePresent(\"context\", foundContext)"), source);
    }

    @Test
    void aRequestCannotLeaveOutWhatTheApiRequires() {
        property("UserCreate", "email").addProperty("hidden_from_schema", true);
        schema("UserCreate").getAsJsonArray("required").add("email");
        assertProblem("UserCreate requires [email], which the model does not have");
    }

    @ParameterizedTest
    @ValueSource(strings = {"clientSecret", "accessToken", "authURL"})
    void theLettersOfANameDoNotHideACredential(String field) {
        schema("UserRead").getAsJsonObject("properties").add(field, property("UserRead", "key"));
        assertProblem("UserRead." + field + " can hold a credential");
    }

    @ParameterizedTest
    @ValueSource(strings = {"firstName", "lastname", "workEmail", "surname"})
    void theLettersOfANameDoNotHidePersonalData(String field) {
        schema("UserRead").getAsJsonObject("properties").add(field, property("UserRead", "key"));
        assertProblem("UserRead." + field + " can hold personal data");
    }

    @Test
    void aMapOfTextsNeedsADecision() {
        schema("UserRead")
                .getAsJsonObject("properties")
                .add(
                        "labels",
                        Json.parse(
                                "{\"type\": \"object\", \"additionalProperties\": {\"type\":"
                                        + " \"string\"}}"));
        assertProblem("UserRead.labels can hold any content");
    }

    private void plant(String schema, String field, String definition) {
        schema(schema).getAsJsonObject("properties").add(field, Json.parse(definition));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"type\": \"array\", \"items\": " + TEXTS + "}",
                "{\"type\": \"object\", \"additionalProperties\": " + TEXTS + "}",
                "{\"type\": \"object\", \"additionalProperties\": " + LIST + "}",
                "{\"type\": \"array\", \"items\": " + LIST + "}",
                "{\"type\": \"array\", \"items\": {\"type\": \"array\", \"items\": " + TEXTS + "}}"
            })
    void nestedTextsNeedADecision(String definition) {
        plant("UserRead", "labels", definition);
        assertProblem("UserRead.labels can hold any content");
    }

    @Test
    void aListOfTextsNeedsNoDecision() {
        plant("UserRead", "labels", LIST);
        assertTrue(source("UserRead").contains(".add(\"labels\", labels)"));
    }

    @ParameterizedTest
    @CsvSource({
        "MappingRule, url",
        "ProxyConfigRead, auth_mechanism",
        "JwksConfig, url",
        "ConditionSetRead, conditions"
    })
    void aFieldIsShownOnlyInTheFormOfItsRow(String schema, String field) {
        plant(schema, field, TEXTS);
        assertProblem(schema + "." + field + " is {string} now");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"format\": \"password\"", "\"writeOnly\": true"})
    void aFieldIsNotShownOnceTheSpecCallsItAPassword(String mark) {
        plant("MappingRule", "url", "{\"type\": \"string\", " + mark + "}");
        assertProblem("MappingRule.url is password now");
    }

    @Test
    void aRowThatShowsAFieldHasItsForm() {
        row("field", "MappingRule.url").remove("form");
        assertProblem("models.json has an invalid field");
    }

    @ParameterizedTest
    @ValueSource(strings = {"relations", "conditions", "keys", "type_attributes"})
    void aFieldIsShownOnlyInTheModelOfItsRow(String field) {
        plant("UserRead", field, "{\"type\": \"object\"}");
        assertProblem("UserRead." + field + " can hold any content");
    }

    @Test
    void aRowForEveryModelCannotShowAField() {
        row("field", "*.settings").addProperty("as", "shown");
        assertProblem("models.json has an invalid field");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "signing_key",
                "encryptionKey",
                "ssh_keys",
                "connection_string",
                "dsn",
                "jwt",
                "passphrase",
                "db_pwd",
                "otp",
                "recovery_codes",
                "webhook",
                "redirectUri"
            })
    void aWholeWordCanNameACredential(String field) {
        plant("UserRead", field, "{\"type\": \"string\"}");
        assertProblem("UserRead." + field + " can hold a credential");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ssn",
                "national_id",
                "passport_number",
                "dob",
                "tel",
                "street1",
                "city",
                "clientIP",
                "contacts"
            })
    void aWholeWordCanNamePersonalData(String field) {
        plant("ResourceRead", field, "{\"type\": \"string\"}");
        assertProblem("ResourceRead." + field + " can hold personal data");
    }

    @Test
    void aPartOfAWordIsNoName() {
        for (String field : List.of("zip", "hotel", "capacity", "adsnap", "contacted")) {
            plant("ResourceRead", field, "{\"type\": \"string\"}");
        }
        assertTrue(source("ResourceRead").contains(".add(\"hotel\", hotel)"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"type\": \"string\", \"format\": \"password\"}",
                "{\"type\": \"string\", \"writeOnly\": true}",
                "{\"anyOf\": [{\"type\": \"string\", \"format\": \"password\"}, {\"type\":"
                        + " \"null\"}]}",
                "{\"type\": \"array\", \"items\": {\"type\": \"string\", \"writeOnly\": true}}"
            })
    void theSpecCanSayThatAFieldIsACredential(String definition) {
        plant("UserRead", "code", definition);
        assertProblem("UserRead.code can hold a credential");
    }

    @Test
    void aBooleanNeedsNoDecision() {
        plant("ResourceRead", "email_verified", "{\"type\": \"boolean\"}");
        plant(
                "ResourceRead",
                "has_password",
                "{\"anyOf\": [{\"type\": \"boolean\"}, {\"type\": \"null\"}]}");
        String source = source("ResourceRead");
        assertTrue(source.contains(".add(\"emailVerified\", emailVerified)"), source);
        assertTrue(source.contains(".add(\"hasPassword\", hasPassword)"), source);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UserRead", "UserCreate"})
    void aFieldWithAListOfTypesIsNamed(String schema) {
        plant(schema, "key", "{\"type\": [\"string\", \"null\"]}");
        assertProblem(schema + ".key has a type that the generator does not know: [\"string\",");
    }

    @ParameterizedTest
    @CsvSource({
        "next_token, '{\"type\": \"string\"}'",
        "data, '{\"type\": \"object\"}'",
        "total_count, '{\"type\": \"string\"}'"
    })
    void aPageHasOnlyItsItemsAndCounts(String field, String definition) {
        plant("PaginatedResult_UserRead_", field, definition);
        assertProblem("PaginatedResult_UserRead_ is not a list with its counts any more");
    }

    @ParameterizedTest
    @CsvSource({"APIKeyScopeRead, environment_id", "RoleList, roles"})
    void aSchemaThatTheClientHandlesKeepsTheFormOfItsFields(String schema, String field) {
        plant(schema, field, TEXTS);
        assertProblem(schema + " has other fields now");
    }

    @Test
    void enumsWithOtherValuesCannotShareAClass() {
        JsonObject row = row("schema", "UserInviteStatus");
        row.remove("class");
        row.addProperty("as", "same");
        row.addProperty("of", "UserStatus");
        schema("UserInviteStatus").add("enum", schema("UserStatus").get("enum").deepCopy());
        assertTrue(source("UserInviteRead").contains("UserStatus status()"));
        schema("UserInviteStatus").getAsJsonArray("enum").add("added");
        assertProblem("UserInviteStatus and UserStatus differ in [enum]");
    }

    @Test
    void aFieldThatOnlySomeCallsReturnHasNoDefault() {
        row("field", "EnvironmentRead.email_configuration").addProperty("form", "string");
        schema("EnvironmentReadWithEmailConfig")
                .getAsJsonObject("properties")
                .add(
                        "email_configuration",
                        Json.parse("{\"type\": \"string\", \"default\": \"none\"}"));
        assertFalse(source("EnvironmentRead").contains("\"none\""));
    }

    @Test
    void theClassOfAFieldIsNotThatOfASchema() {
        for (String field : List.of("MappingRule.url_type", "MappingRuleUpdate.url_type")) {
            row("field", field).addProperty("class", "UserRole");
        }
        assertProblem("models.json uses the class UserRole twice");
    }

    @Test
    void comparesWithTheCommittedFiles(@TempDir Path repository) throws IOException {
        String header = ModelWriter.HEADER;
        Map<String, String> files =
                new TreeMap<>(Map.of(MODELS + "A.java", header + "a", MODELS + "B.java", "b"));
        GenerateModels.write(repository, files);
        assertEquals(List.of(), GenerateModels.compare(repository, files));

        Path models = repository.resolve(MODELS);
        Files.writeString(models.resolve("A.java"), header + "changed");
        Files.delete(models.resolve("B.java"));
        Files.writeString(models.resolve("Old.java"), header);
        Files.writeString(models.resolve("Handwritten.java"), "class Handwritten {}");
        assertEquals(
                List.of(
                        MODELS + "Old.java is not generated any more.",
                        MODELS + "A.java differs from what the generator writes.",
                        MODELS + "B.java is missing.",
                        "Run ./gradlew :api-specs:generateModels."),
                GenerateModels.compare(repository, files));

        GenerateModels.write(repository, files);
        assertEquals(List.of(), GenerateModels.compare(repository, files));
        assertTrue(Files.exists(models.resolve("Handwritten.java")));
        assertFalse(Files.exists(models.resolve("Old.java")));
    }
}
