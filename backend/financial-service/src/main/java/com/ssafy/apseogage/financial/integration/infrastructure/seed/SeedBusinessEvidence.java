package com.ssafy.apseogage.financial.integration.infrastructure.seed;

/** Immutable, hash-verified synthetic source document; not a forecast or user consent. */
public record SeedBusinessEvidence(String manifestHash,String document) {
    public SeedBusinessEvidence {
        if(manifestHash==null || !manifestHash.matches("[a-f0-9]{64}") || document==null || document.isBlank())
            throw new IllegalArgumentException("Invalid source document");
    }
    public String origin(){return "SOURCE_DOCUMENTED";}
    public String provenance(){return "TEST_FIXTURE";}
}
