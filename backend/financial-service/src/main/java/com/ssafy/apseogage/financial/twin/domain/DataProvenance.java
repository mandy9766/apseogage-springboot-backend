package com.ssafy.apseogage.financial.twin.domain;

import com.ssafy.apseogage.financial.importfile.domain.ImportProvenance;
import java.util.*;

/** Immutable origin summary of the observations actually used by this version. */
public record DataProvenance(List<String> kinds, boolean testDataBased, List<Dataset> datasets) {
    public record Dataset(String datasetVersion, String manifestHash) {}
    public DataProvenance {
        kinds = kinds == null || kinds.isEmpty() ? List.of("UNKNOWN") : kinds.stream().distinct().sorted().toList();
        datasets = datasets == null ? List.of() : List.copyOf(datasets);
        testDataBased = kinds.contains("TEST_FIXTURE") || kinds.contains("EDUCATIONAL_PROVIDER");
    }
    public static DataProvenance unknown() { return new DataProvenance(List.of("UNKNOWN"), false, List.of()); }
    public static DataProvenance from(Collection<ImportProvenance> origins) {
        return new DataProvenance(origins.stream().map(ImportProvenance::kind).toList(), false,
                origins.stream().filter(p -> "TEST_FIXTURE".equals(p.kind()))
                    .map(p -> new Dataset(p.datasetVersion(), p.manifestHash())).distinct()
                    .sorted(Comparator.comparing(Dataset::datasetVersion).thenComparing(Dataset::manifestHash)).toList());
    }
}
