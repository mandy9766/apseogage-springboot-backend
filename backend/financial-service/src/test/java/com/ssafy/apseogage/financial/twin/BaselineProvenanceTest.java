package com.ssafy.apseogage.financial.twin;

import com.ssafy.apseogage.financial.importfile.domain.ImportProvenance;
import com.ssafy.apseogage.financial.twin.domain.DataProvenance;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class BaselineProvenanceTest {
    @Test void frozenMixedOriginsRemainTestBasedAndDoNotFollowLaterImports() {
        var origins = new ArrayList<>(List.of(ImportProvenance.userFile(), new ImportProvenance("TEST_FIXTURE", "v1", "a".repeat(64))));
        var frozen = DataProvenance.from(origins);
        origins.clear();
        assertThat(frozen.testDataBased()).isTrue();
        assertThat(frozen.kinds()).containsExactly("TEST_FIXTURE", "USER_FILE");
        assertThat(frozen.datasets()).singleElement().satisfies(d -> assertThat(d.datasetVersion()).isEqualTo("v1"));
    }
    @Test void legacyAndEmptyOriginsStayUnknown() {
        assertThat(DataProvenance.from(List.of()).kinds()).containsExactly("UNKNOWN");
        assertThat(DataProvenance.unknown().testDataBased()).isFalse();
    }
    @Test void serializedForecastRetainsProvenanceAndAbsentHistoricalFieldIsUnknown() {
        var mapper=new tools.jackson.databind.ObjectMapper();
        var origin=DataProvenance.from(List.of(new ImportProvenance("TEST_FIXTURE","v1","a".repeat(64))));
        var basis=new com.ssafy.apseogage.financial.twin.domain.BaselineProjection.ForecastBasis(java.time.Instant.parse("2026-09-18T00:00:00Z"),"2026-09","model","approval",null,"model",List.of(),"reason","POS_ONLY",null,List.of(),origin,List.of());
        var json=mapper.writeValueAsString(basis);
        var frozen=mapper.readValue(json,com.ssafy.apseogage.financial.twin.domain.BaselineProjection.ForecastBasis.class);
        assertThat(frozen.dataProvenance()).isEqualTo(origin);
        var legacy=(tools.jackson.databind.node.ObjectNode)mapper.readTree(json);legacy.remove("dataProvenance");legacy.remove("heldCardEvidence");
        assertThat(mapper.treeToValue(legacy,com.ssafy.apseogage.financial.twin.domain.BaselineProjection.ForecastBasis.class).dataProvenance()).isEqualTo(DataProvenance.unknown());
    }
}
