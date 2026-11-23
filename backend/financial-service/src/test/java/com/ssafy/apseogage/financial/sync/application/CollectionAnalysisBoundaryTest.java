package com.ssafy.apseogage.financial.sync.application;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class CollectionAnalysisBoundaryTest {
    @Test void collectionWorkerHasNoAnalysisDependency() {
        assertThat(java.util.Arrays.stream(SyncJobWorker.class.getDeclaredFields())
                .map(field -> field.getType().getSimpleName()))
                .doesNotContain("RecurringDetectionPipeline", "BulkClassificationPass");
    }
}
