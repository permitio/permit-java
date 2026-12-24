package io.permit.client.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.Permit;
import io.permit.client.Resource;
import io.permit.client.User;
import io.permit.client.internal.Program;
import io.permit.client.internal.StubServer;
import io.permit.client.model.ActionBlockEditable;
import io.permit.client.model.AttributeType;
import io.permit.client.model.ConditionSetCreate;
import io.permit.client.model.ConditionSetType;
import io.permit.client.model.ElementsConfigCreate;
import io.permit.client.model.ElementsType;
import io.permit.client.model.EnvironmentCreate;
import io.permit.client.model.ProjectCreate;
import io.permit.client.model.RelationCreate;
import io.permit.client.model.ResourceAttributeCreate;
import io.permit.client.model.ResourceCreate;
import io.permit.client.model.ResourceInstanceCreate;
import io.permit.client.model.ResourceRoleCreate;
import io.permit.client.model.RoleCreate;
import io.permit.client.model.TenantCreate;
import io.permit.client.model.UserCreate;
import io.permit.client.model.UserRoleCreate;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The programs in src/test/java/example, one for each service of the client. Each runs as an
 * application does, against {@link StandIn}, and prints what the comment at its end says.
 */
@Timeout(60)
class ExamplesTest {
    private static final Path EXAMPLES = Path.of("src/test/java/example");
    private static final Path SERVICES = Path.of("src/main/java/io/permit/client");
    private static final String PAGES =
            "https://github.com/permitio/permit-java/blob/master/src/test/java/example/";
    private static final String OUTPUT = "// Output:";

    /** The services for which the API key of an environment is not enough. */
    private static final Set<String> OF_A_PROJECT =
            Set.of("ApiKeys", "Environments", "PolicyGuards", "Projects");

    static List<String> services() {
        return Arrays.stream(Permit.class.getMethods())
                .map(method -> method.getReturnType().getSimpleName())
                .filter(type -> type.endsWith("Service"))
                .map(type -> type.substring(0, type.length() - "Service".length()))
                .sorted()
                .toList();
    }

    @ParameterizedTest
    @MethodSource("services")
    void theDocsLinkTheExample(String service) throws IOException {
        String file = service + "Example.java";
        assertTrue(Files.exists(EXAMPLES.resolve(file)), file);
        String javadoc = Files.readString(SERVICES.resolve(service + "Service.java"));
        assertTrue(javadoc.contains("href=\"" + PAGES + file + "\">"), "the Javadoc");
        String readme = Files.readString(Path.of("README.md"));
        assertTrue(readme.contains("](src/test/java/example/" + file + ")"), "the README");
    }

    @ParameterizedTest
    @MethodSource("services")
    void theExamplePrintsWhatItSays(String service) throws Exception {
        String example = service + "Example";
        String source = Files.readString(EXAMPLES.resolve(example + ".java"));
        String output =
                source.substring(source.lastIndexOf(OUTPUT) + OUTPUT.length())
                        .lines()
                        .map(String::strip)
                        .filter(line -> line.startsWith("// "))
                        .map(line -> line.substring("// ".length()))
                        .collect(Collectors.joining("\n"));
        assertFalse(output.isEmpty(), "The example does not say what it prints");

        try (var server =
                new StubServer(new StandIn(Path.of("api-specs/specs/control-plane.json")))) {
            createData(server.url());
            String apiKey =
                    OF_A_PROJECT.contains(service) ? StandIn.PROJECT_API_KEY : StandIn.API_KEY;
            Map<String, String> environment =
                    Map.of(
                            "PERMIT_API_KEY",
                            apiKey,
                            "PERMIT_API_URL",
                            server.url(),
                            "PERMIT_PDP_URL",
                            server.url(),
                            "REPORTS_TOKEN",
                            "a-token");
            assertEquals(output, Program.run("example." + example, environment));
        }
    }

    /** Creates what the examples say they need. */
    private static void createData(String url) {
        try (Permit permit = client(url, StandIn.PROJECT_API_KEY)) {
            permit.projects().create(ProjectCreate.builder("shop", "Shop").build());
            permit.environments()
                    .create("shop", EnvironmentCreate.builder("staging", "Staging").build());
        }
        try (Permit permit = client(url, StandIn.API_KEY)) {
            createPolicy(permit);
            createFacts(permit);
        }
    }

    private static Permit client(String url, String apiKey) {
        return Permit.builder().apiKey(apiKey).apiUrl(url).pdpUrl(url).build();
    }

    private static void createPolicy(Permit permit) {
        ActionBlockEditable action = ActionBlockEditable.builder().build();
        var actions = Map.of("read", action, "write", action);
        for (String key : List.of("document", "folder", "comment")) {
            permit.resources().create(ResourceCreate.builder(key, key, actions).build());
        }
        permit.resourceAttributes()
                .create(
                        "document",
                        ResourceAttributeCreate.builder("confidential", AttributeType.BOOL)
                                .build());
        permit.resourceRelations()
                .create("document", RelationCreate.builder("parent", "Parent", "folder").build());
        permit.resourceRoles()
                .create("folder", ResourceRoleCreate.builder("owner", "Owner").build());
        permit.resourceRoles()
                .create(
                        "document",
                        ResourceRoleCreate.builder("reviewer", "Reviewer")
                                .permissions(List.of("read"))
                                .build());
        createRole(permit, "viewer", "document:read");
        createRole(permit, "editor", "document:read", "document:write");
        createRole(permit, "admin", "document:read", "document:write");
        permit.conditionSets()
                .create(
                        ConditionSetCreate.builder("employees", "Employees")
                                .type(ConditionSetType.USERSET)
                                .conditions(where("user.email", "contains", "@example.com"))
                                .build());
        permit.conditionSets()
                .create(
                        ConditionSetCreate.builder("public_documents", "Public documents")
                                .type(ConditionSetType.RESOURCESET)
                                .resourceId(permit.resources().get("document").id())
                                .conditions(where("resource.confidential", "equals", false))
                                .build());
        permit.elementsConfigs()
                .create(
                        ElementsConfigCreate.builder(
                                        "document-access",
                                        "Document access",
                                        ElementsType.APPROVAL_FLOW,
                                        Map.of(),
                                        Map.of(
                                                "LEVEL_1",
                                                List.of("admin"),
                                                "LEVEL_3",
                                                List.of("editor")))
                                .build());
    }

    private static Map<String, Object> where(String attribute, String test, Object value) {
        return Map.of("allOf", List.of(Map.of(attribute, Map.of(test, value))));
    }

    private static void createRole(Permit permit, String key, String... permissions) {
        permit.roles()
                .create(RoleCreate.builder(key, key).permissions(List.of(permissions)).build());
    }

    private static void createFacts(Permit permit) {
        permit.tenants().create(TenantCreate.builder("engineering", "Engineering").build());
        for (String user : List.of("alice", "bob", "dana")) {
            permit.users().create(UserCreate.builder(user).build());
        }
        permit.users()
                .assignRole(
                        "alice", UserRoleCreate.builder("viewer").tenant("engineering").build());
        permit.users()
                .assignRole("dana", UserRoleCreate.builder("admin").tenant("engineering").build());
        for (String type : List.of("document", "folder")) {
            String key = type.equals("folder") ? "reports" : "report-7";
            permit.resourceInstances()
                    .create(ResourceInstanceCreate.builder(key, type, "engineering").build());
        }
        permit.check(User.of("bob"), "write", Resource.of("document").inTenant("engineering"));
    }
}
