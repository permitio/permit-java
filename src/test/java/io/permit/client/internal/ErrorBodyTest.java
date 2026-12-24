package io.permit.client.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import java.util.List;

class ErrorBodyTest {
    @Test
    void leavesOutAFieldOfAnotherType() {
        ErrorBody body =
                ErrorBody.parse("{\"message\": 5, \"additional_info\": null, \"title\": \"t\"}");
        assertNull(body.message());
        assertEquals("t", body.title());
    }

    @Test
    void readsAFieldErrorWhoseLocationIsNoList() {
        ErrorBody body = ErrorBody.parse("{\"detail\": [{\"loc\": \"body\", \"msg\": \"bad\"}]}");
        assertEquals(List.of(new ErrorBody.Field("", "bad", null)), body.fields());
    }

    @Test
    void readsWhatFollowsTheNamedErrors() {
        ErrorBody body =
                ErrorBody.parse(
                        """
                        {"detail": {"errors": {"count": {"message": "none"},
                                               "error-0": {"message": "bad"}},
                                    "error": "why"},
                         "title": "t"}
                        """);
        assertEquals(List.of(new ErrorBody.Field("", "bad", null)), body.fields());
        assertEquals("why", body.message());
        assertEquals("t", body.title());
    }

    @Test
    void readsNothingFromABodyThatIsNotStrictJson() {
        assertNull(ErrorBody.parse("{\"other\": TRUE, \"message\": \"m\"}").message());
    }
}
