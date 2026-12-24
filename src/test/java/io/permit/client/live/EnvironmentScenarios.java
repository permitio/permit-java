package io.permit.client.live;

import static io.permit.client.live.LiveEnvironment.LIVE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.ListOptions;
import io.permit.client.Scope;
import io.permit.client.model.EnvironmentCopy;
import io.permit.client.model.EnvironmentCopyTarget;
import io.permit.client.model.EnvironmentCreate;
import io.permit.client.model.EnvironmentRead;
import io.permit.client.model.EnvironmentUpdate;
import io.permit.client.model.PdpConfigRead;
import io.permit.client.model.PdpDataRefreshRequest;
import io.permit.client.model.TaskStatus;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

/**
 * A key of an environment is never used twice, because Permit can find a deleted environment by its
 * key for a while. CI deletes each environment whose key starts with that of the scratch
 * environment.
 */
class EnvironmentScenarios {
    private static final ListOptions ANY = ListOptions.builder().build();

    @Test
    void scopeOfAnEnvironmentKey() {
        Scope scope = LIVE.permit.getScope();
        assertEquals(LIVE.project, scope.project());
        assertEquals(LIVE.id, scope.environment());
    }

    @Test
    void projectAndItsApiKey() {
        assertEquals(LIVE.project, LIVE.projectPermit.projects().get(LIVE.project).id());
        var apiKey = LIVE.projectPermit.apiKeys().getEnvironmentKey(LIVE.project, LIVE.id);
        assertFalse(apiKey.secret().reveal().isEmpty());
    }

    @Test
    void environments() {
        var environments = LIVE.projectPermit.environments();
        EnvironmentRead created = environments.create(LIVE.project, child("plain"));
        assertEquals(LIVE.project, created.projectId());
        assertEquals(created.key(), environments.get(LIVE.project, created.id()).key());
        assertTrue(
                environments
                        .list(LIVE.project, ListOptions.builder().perPage(100).build())
                        .items()
                        .stream()
                        .anyMatch(environment -> environment.projectId().equals(LIVE.project)));
        assertTrue(
                environments.all(LIVE.project, ANY).stream()
                        .anyMatch(environment -> environment.id().equals(created.id())));
        var update = EnvironmentUpdate.builder().description("Of a live test").build();
        assertEquals(
                "Of a live test",
                environments.update(LIVE.project, created.id(), update).description());

        environments.delete(LIVE.project, created.id());
        LIVE.awaitGone(created.key(), () -> environments.get(LIVE.project, created.id()));
    }

    @Test
    void copies() {
        var environments = LIVE.projectPermit.environments();
        EnvironmentRead copied = environments.copy(LIVE.project, LIVE.id, copyTo("copy"));
        assertEquals(LIVE.key + "-copy", copied.key());

        String task = environments.startCopy(LIVE.project, LIVE.id, copyTo("async-copy")).taskId();
        var result =
                LIVE.await(
                        "the copy",
                        () ->
                                environments.getCopyResult(
                                        LIVE.project, LIVE.id, task, Duration.ofSeconds(5)),
                        found -> !found.status().equals(TaskStatus.PROCESSING));
        assertEquals(TaskStatus.SUCCESS, result.status(), () -> "error: " + result.error());
        assertEquals(LIVE.key + "-async-copy", result.result().key());

        environments.delete(LIVE.project, copied.id());
        environments.delete(LIVE.project, result.result().id());
    }

    @Test
    void pdps() {
        List<String> ids =
                LIVE.projectPermit.environments().stats(LIVE.project, LIVE.id).pdpConfigs().stream()
                        .map(PdpConfigRead::id)
                        .toList();
        assertFalse(ids.isEmpty());
        var pdps = LIVE.permit.pdps();
        assertTrue(idsOf(pdps.list(ANY).items()).containsAll(ids));
        assertTrue(idsOf(pdps.all(ANY).stream().toList()).containsAll(ids));

        var refresh = PdpDataRefreshRequest.builder().reason("A live test").build();
        assertFalse(pdps.refresh(refresh).pdpIds().isEmpty());
        assertFalse(pdps.refreshPdp(ids.get(0), refresh).pdpIds().isEmpty());
    }

    private static List<String> idsOf(List<PdpConfigRead> configs) {
        return configs.stream().map(PdpConfigRead::id).toList();
    }

    private static EnvironmentCreate child(String name) {
        return EnvironmentCreate.builder(LIVE.key + "-" + name, LIVE.key + "-" + name).build();
    }

    private static EnvironmentCopy copyTo(String name) {
        var target = EnvironmentCopyTarget.builder().newEnvironment(child(name)).build();
        return EnvironmentCopy.builder(target).build();
    }
}
