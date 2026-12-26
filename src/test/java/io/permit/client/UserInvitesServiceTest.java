package io.permit.client;

import static io.permit.client.internal.StubServer.reply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.permit.client.model.UserInviteApprove;
import io.permit.client.model.UserInviteCreate;
import io.permit.client.model.UserInviteRead;
import io.permit.client.model.UserInviteStatus;
import io.permit.client.model.UserInviteUpdate;

import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

class UserInvitesServiceTest extends RoleServiceTestBase {
    private static final String INVITES = "/v2/facts/p/e/user_invites";
    private static final String INVITE =
            "{\"email\": \"a@example.com\", \"status\": \"pending\", \"role_id\": \"r\", "
                    + "\"tenant_id\": \"t\", \"key\": null, \"first_name\": null, "
                    + "\"last_name\": null, \"resource_instance_id\": null, "
                    + COMMON
                    + "}";
    private static final String BODY =
            "{\"email\":\"a@example.com\",\"first_name\":null,\"key\":null,"
                    + "\"last_name\":null,\"resource_instance_id\":null,\"role_id\":\"r\","
                    + "\"status\":\"pending\",\"tenant_id\":\"t\"}";

    @Test
    void lists() {
        server.then(reply(200, "{\"data\": [" + INVITE + "], \"total_count\": 1}"));
        UserInviteListOptions options =
                UserInviteListOptions.builder().role("admin").tenant("a b").search("x").build();
        Page<UserInviteRead> page = permit.userInvites().list(options);
        assertEquals("a@example.com", page.items().get(0).email());
        assertSent("GET " + INVITES + "?role=admin&tenant=a%20b&search=x&page=1", "");
    }

    @Test
    void refusesABlankFilter() {
        UserInviteListOptions.Builder options = UserInviteListOptions.builder();
        assertThrows(IllegalArgumentException.class, () -> options.role(""));
        assertThrows(IllegalArgumentException.class, () -> options.tenant(" "));
    }

    @Test
    void readsAll() {
        server.then(
                reply(200, "{\"data\": [" + INVITE + "], \"total_count\": 1}"),
                reply(200, "{\"data\": [], \"total_count\": 1}"));
        List<String> ids =
                permit.userInvites().all(UserInviteListOptions.builder().build()).stream()
                        .map(UserInviteRead::id)
                        .toList();
        assertEquals(List.of("1"), ids);
        assertRequest(0, "GET " + INVITES + "?page=1&per_page=100", "");
    }

    @Test
    void gets() {
        server.then(reply(200, INVITE));
        assertEquals("r", permit.userInvites().get("a b").roleId());
        assertSent("GET " + INVITES + "/a%20b", "");
    }

    @Test
    void creates() {
        server.then(reply(200, INVITE));
        UserInviteCreate invite =
                UserInviteCreate.builder("a@example.com", "r", "t", UserInviteStatus.PENDING)
                        .build();
        assertEquals("1", permit.userInvites().create(invite).id());
        assertSent("POST " + INVITES, BODY);
    }

    @Test
    void updates() {
        server.then(reply(200, INVITE));
        UserInviteUpdate update =
                UserInviteUpdate.builder("a@example.com", "r", "t", UserInviteStatus.PENDING)
                        .clearFirstName()
                        .clearKey()
                        .clearLastName()
                        .clearResourceInstanceId()
                        .build();
        assertEquals("1", permit.userInvites().update("a b", update).id());
        assertSent("PATCH " + INVITES + "/a%20b", BODY);
    }

    @Test
    void deletes() {
        server.then(reply(204, ""));
        permit.userInvites().delete("a b");
        assertSent("DELETE " + INVITES + "/a%20b", "");
    }

    @Test
    void approves() {
        server.then(reply(200, "{\"key\": \"alice\", " + COMMON + "}"));
        UserInviteApprove approval = UserInviteApprove.builder("a@example.com", "alice").build();
        assertEquals("alice", permit.userInvites().approve("a b", approval).key());
        assertSent(
                "POST " + INVITES + "/a%20b/approve",
                "{\"attributes\":null,\"email\":\"a@example.com\",\"key\":\"alice\"}");
    }

    private PermitApiException refusedApproval(int status) {
        server.then(
                reply(
                        status,
                        """
                        {"id": "request-1", "error_code": "INVITE_REFUSED",
                         "message": "The invite is for ann@example.com",
                         "additional_info": {"email": "ann@example.com"}}
                        """));
        UserInviteApprove approval = UserInviteApprove.builder("a@example.com", "alice").build();
        return assertThrows(
                PermitApiException.class, () -> permit.userInvites().approve("1", approval));
    }

    @Test
    void aRefusedApprovalShowsTheTextOfTheReplyOnlyWhenAsked() {
        PermitApiException refused = refusedApproval(400);
        StringWriter trace = new StringWriter();
        refused.printStackTrace(new PrintWriter(trace));
        assertFalse(trace.toString().contains("ann@"), trace.toString());
        assertEquals(
                "approve_user_invite: status 400 INVITE_REFUSED (request request-1). Check that the"
                        + " invite is not approved already, and that the email is that of the"
                        + " invite",
                refused.getMessage());
        assertEquals("The invite is for ann@example.com", refused.detail());
        assertEquals(Map.of("email", "ann@example.com"), refused.additionalInfo());
    }

    @Test
    void anotherErrorOfAnApprovalHasTheTextOfTheReply() {
        String message = refusedApproval(409).getMessage();
        assertTrue(message.contains(": The invite is for ann@example.com ("), message);
    }
}
