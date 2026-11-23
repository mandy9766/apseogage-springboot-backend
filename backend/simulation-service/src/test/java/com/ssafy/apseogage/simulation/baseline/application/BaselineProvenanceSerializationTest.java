package com.ssafy.apseogage.simulation.baseline.application;

import static org.assertj.core.api.Assertions.*;
import static com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapterTest.*;
import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository.Row;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class BaselineProvenanceSerializationTest {
    final ObjectMapper mapper=new ObjectMapper();
    Row row(String hash){return new Row(77,42,18,7,"baseline-18","RUNNING",false,1,UUID.randomUUID(),null,hash,null,null);}
    @Test void provenanceIsHashedAndStoredInResultFromFrozenBody() {
        var body=body();
        var origin=Map.of("kinds",List.of("TEST_FIXTURE","USER_FILE"),"testDataBased",true,
            "datasets",List.of(Map.of("datasetVersion","v1","manifestHash","a".repeat(64))));
        object(body,"forecastBasis").put("dataProvenance",origin);
        var frozen=BaselineFrozenInput.validate(body,row(null),mapper);
        var result=BaselineResult.calculate(row(null),frozen.adapted(),mapper);
        BaselineFrozenInput.attachProvenance(result,frozen.json(),mapper);
        object(body,"forecastBasis").put("dataProvenance",Map.of("kinds",List.of("USER_FILE"),"testDataBased",false,"datasets",List.of()));
        assertThatThrownBy(()->BaselineFrozenInput.validate(body,row(frozen.hash()),mapper)).isInstanceOf(IllegalArgumentException.class);
        assertThat(result.get("dataProvenance")).isEqualTo(origin);
        assertThat(result.get("twinVersion")).isEqualTo(18L);
        assertThat((List<?>)result.get("monthly")).hasSize(12);
    }
    @Test void estimateVersionEvidenceAndFirstInputHashArePreserved() {
        var body=com.ssafy.apseogage.simulation.engine.infrastructure.EstimatedBaselineInputAdapterTest.estimated();
        var frozen=BaselineFrozenInput.validate(body,row(null),mapper);
        var result=BaselineResult.calculate(row(null),frozen.adapted(),mapper);
        assertThat(result.get("inputVersion")).isEqualTo(3);
        assertThat(object(result,"estimationProvenance")).containsEntry("origin","SYSTEM_ESTIMATED");
        assertThat(mapper.writeValueAsString(result)).doesNotContain("approvedByUserId","confirmedAt");
        object(body,"estimatedBaseline").put("userId",8L);
        assertThatThrownBy(()->BaselineFrozenInput.validate(body,row(null),mapper)).isInstanceOf(IllegalArgumentException.class);
        object(body,"estimatedBaseline").put("userId",7L);object(body,"estimatedBaseline").put("minimumReserveAmount",1L);
        assertThatThrownBy(()->BaselineFrozenInput.validate(body,row(frozen.hash()),mapper)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void absentLegacyProvenanceRemainsUnknown() {
        var body=body();var frozen=BaselineFrozenInput.validate(body,row(null),mapper);
        var result=new LinkedHashMap<String,Object>();
        BaselineFrozenInput.attachProvenance(result,frozen.json(),mapper);
        assertThat(result.get("dataProvenance")).isEqualTo(Map.of("kinds",List.of("UNKNOWN"),"testDataBased",false,"datasets",List.of()));
    }
}
