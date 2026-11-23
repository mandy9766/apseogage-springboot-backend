package com.ssafy.apseogage.gateway.twin;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class EstimatedMetadataContractTest {
    @Test void explicitZeroHorizonIsRejectedWhileLegacyNullKeepsOneMonth() {
        assertThatThrownBy(()->new TwinResponses.ModelValidation("RECENT_LEVEL",List.of(),null,null,0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new TwinResponses.ModelValidation("RECENT_LEVEL",List.of(),null,null,null).horizonMonths()).isEqualTo(1);
    }
    @Test void absentScheduleEvidenceCannotClaimDocumentedRules() {
        var json=JsonMapper.builder().build();
        var result=json.readValue("{\"inputVersion\":3,\"origin\":\"SYSTEM_ESTIMATED\",\"evidence\":[]}",TwinResponses.EstimationProvenance.class);
        assertThat(json.valueToTree(result).path("scheduleMode").asText()).isEqualTo("UNKNOWN");
    }
}
