package io.permit.client;

import org.jspecify.annotations.Nullable;

import java.io.Serializable;
import java.util.List;

/** The API or the PDP did not accept a value in the request (status 422). */
public final class ValidationException extends PermitApiException {
    private static final long serialVersionUID = 1L;

    @SuppressWarnings("serial") // List.copyOf returns a serializable list.
    private final List<FieldError> errors;

    ValidationException(Reply reply, List<FieldError> errors) {
        super(reply);
        this.errors = List.copyOf(errors);
    }

    /**
     * Returns the fields that failed.
     *
     * @return the fields, or an empty list if the reply does not list them
     */
    public List<FieldError> errors() {
        return errors;
    }

    /** A request field that failed validation. */
    public static final class FieldError implements Serializable {
        private static final long serialVersionUID = 1L;

        private final String location;
        private final String message;
        private final @Nullable String type;

        FieldError(String location, String message, @Nullable String type) {
            this.location = location;
            this.message = message;
            this.type = type;
        }

        /**
         * Returns where the field is in the request.
         *
         * @return the location, such as {@code body.email}
         */
        public String location() {
            return location;
        }

        /**
         * Returns why the field failed.
         *
         * @return the API's message
         */
        public String message() {
            return message;
        }

        /**
         * Returns the kind of failure.
         *
         * @return the type, such as {@code value_error.missing}, or null if the reply has none
         */
        public @Nullable String type() {
            return type;
        }

        @Override
        public String toString() {
            return location.isEmpty() ? message : location + ": " + message;
        }
    }
}
