package example;

import io.permit.client.Permit;
import io.permit.client.model.PdpConfigRead;
import io.permit.client.model.PdpDataRefreshRequest;

/** Lists the PDPs of the environment, and tells them to read all their data again. */
public final class PdpsExample {
    public static void main(String[] args) {
        try (Permit permit = Permit.fromEnv()) {
            for (PdpConfigRead pdp : permit.pdps().all()) {
                System.out.println("Found the PDP " + pdp.name());
            }

            // Returns at once. The PDPs read their data after that.
            var refresh =
                    permit.pdps()
                            .refresh(
                                    PdpDataRefreshRequest.builder()
                                            .reason("The staff list changed")
                                            .build());
            System.out.println("Told " + refresh.pdpIds().size() + " to refresh");

            // Output:
            // Found the PDP Default PDP config
            // Told 1 to refresh
        }
    }
}
