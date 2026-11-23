package com.ssafy.apseogage.financial.heldcard.domain;

import java.time.Instant;

/** Persisted source identity: synthetic provenance is not a provider membership. */
public record HeldCardSourceIdentity(String provider, boolean mock, String seedVersion,
        String manifestHash, String bindingPublicId, Instant bindingCreatedAt) {
    public HeldCardSourceIdentity {
        if (mock) {
            if (!"MOCK".equals(provider) || seedVersion == null || !seedVersion.matches("\\d+\\.\\d+\\.\\d+")
                    || manifestHash == null || !manifestHash.matches("[0-9a-f]{64}")
                    || bindingPublicId != null || bindingCreatedAt != null)
                throw new IllegalArgumentException("Invalid seed card identity");
        } else if (!"SSAFY_FINANCE".equals(provider) || bindingPublicId == null || bindingCreatedAt == null
                || seedVersion != null || manifestHash != null) {
            throw new IllegalArgumentException("Invalid provider card identity");
        }
    }
    public String provenance() { return mock ? "TEST_FIXTURE" : "EDUCATIONAL_PROVIDER"; }
    public String publicId() { return bindingPublicId; }
    public Instant createdAt() { return bindingCreatedAt; }
    public String credentialRef() { return mock ? null : "ssafy-business:" + bindingPublicId; }
}
