package io.permit.sdk;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PermitConfigTest {
    @Test
    @SuppressWarnings("deprecation") // Covers the OPA address, which 3.0 removes.
    void anAddressThatIsNotUsedMayBeNull() {
        PermitConfig config =
                new PermitConfig.Builder("sample-only")
                        .withPdpAddress(null)
                        .withOpaAddress(null)
                        .withApiUrl(null)
                        .build();
        assertNull(config.getPdpAddress());
        assertNull(config.getOpaAddress());
        assertNull(config.getApiUrl());
    }
}
