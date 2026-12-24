package example;

import io.permit.client.Page;
import io.permit.client.Permit;
import io.permit.client.model.RoleRead;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Reads roles, and handles each value that the SDK marks as possibly null. */
@NullMarked
public final class StrictNullnessSample {
    private StrictNullnessSample() {}

    /**
     * Lists the first page of roles with their descriptions.
     *
     * @param args the API key
     */
    public static void main(String[] args) {
        try (Permit permit = Permit.builder().apiKey(args[0]).build()) {
            Page<RoleRead> page = permit.roles().list();
            Long total = page.totalCount();
            if (total != null) {
                System.out.println(total.longValue() + " roles");
            }
            for (RoleRead role : page.items()) {
                System.out.println(describe(role));
            }
        }
    }

    private static String describe(RoleRead role) {
        String description = role.description();
        List<String> permissions = role.permissions();
        return role.key()
                + ": "
                + length(description)
                + ", "
                + (permissions == null ? 0 : permissions.size());
    }

    private static int length(@Nullable String text) {
        return text == null ? 0 : text.length();
    }
}
