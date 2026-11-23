package com.ssafy.apseogage.financial.importfile.domain;

import java.util.Set;

/** User-declared origin, never a certification that uploaded data is real. */
public record ImportProvenance(String kind, String datasetVersion, String manifestHash) {
    public ImportProvenance {
        if (!Set.of("USER_FILE", "TEST_FIXTURE", "UNKNOWN", "EDUCATIONAL_PROVIDER").contains(kind == null ? "" : kind))
            throw new IllegalArgumentException("Invalid provenance kind");
        if ("TEST_FIXTURE".equals(kind)) {
            if (datasetVersion == null || datasetVersion.isBlank() || datasetVersion.length() > 100
                    || manifestHash == null || !manifestHash.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Fixture version and manifest digest are required");
        } else if (datasetVersion != null || manifestHash != null) throw new IllegalArgumentException("Unexpected dataset metadata");
    }
    public static ImportProvenance userFile() { return new ImportProvenance("USER_FILE", null, null); }
    public static ImportProvenance unknown() { return new ImportProvenance("UNKNOWN", null, null); }
    public void requireUploadKind() {
        if (!Set.of("USER_FILE", "TEST_FIXTURE").contains(kind)) throw new IllegalArgumentException("Unsupported upload provenance");
    }
    public void requireSame(ImportProvenance other) {
        if (!equals(other)) throw new IllegalArgumentException("Import provenance cannot change on replay");
    }
    public boolean canShareObservation(ImportProvenance other) {
        return equals(other) || !"TEST_FIXTURE".equals(kind) && !"TEST_FIXTURE".equals(other.kind);
    }
}
