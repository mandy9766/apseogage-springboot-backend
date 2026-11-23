package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.FrozenEstimatedBaseline.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class FrozenEstimatedBaselineTest {
    static CalculationBaselineAssumptions assumptions() {
        return new CalculationBaselineAssumptions(1,LocalDate.of(2026,9,1),LocalDate.of(2027,8,31),
                new CalculationBaselineAssumptions.Revenue(ApprovedBaselineAssumptions.SourceScope.POS_ONLY,null,Map.of(),List.of(),null),
                List.of(),List.of(),List.of(),null);
    }
    static FrozenEstimatedBaseline frozen(int version,String hash,Instant observedAt,long actor) {
        return new FrozenEstimatedBaseline(version,assumptions(),hash,"estimate-v1",Instant.parse("2026-09-17T00:00:00Z"),
                Origin.SYSTEM_ESTIMATED,actor,"real-analysis",123,new ApprovedBaselineProjection.Readiness(false,false,List.of("UNKNOWN_TAX")),
                List.of(),List.of(new ItemEvidence("revenue",Origin.SYSTEM_ESTIMATED,"RECENT_OBSERVATIONS",
                        List.of(new SourceReference("public_source",observedAt)),List.of("ESTIMATE"))));
    }
    @Test void roundTripsWithoutApprovalAndKeepsUnavailableInputsUnknown() {
        var value=frozen(3,"a".repeat(64),Instant.parse("2026-09-16T00:00:00Z"),7);var mapper=new ObjectMapper();
        String json=mapper.writeValueAsString(value);
        assertThat(json).doesNotContain("approvedByUserId","confirmedAt","confirmations","CONFIRMED");
        assertThat(mapper.readValue(json,FrozenEstimatedBaseline.class)).isEqualTo(value);
        assertThat(value.assumptions().taxReserveAmount()).isNull();assertThat(value.readiness().monthly()).isFalse();
    }
    @Test void invalidVersionsHashesFutureEvidenceAndInventedActorsAreRejected() {
        var date=Instant.parse("2026-09-16T00:00:00Z");
        assertThatThrownBy(()->frozen(2,"a".repeat(64),date,7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->frozen(3,"fake",date,7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->frozen(3,"a".repeat(64),date.plusSeconds(172800),7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->frozen(3,"a".repeat(64),date,0)).isInstanceOf(IllegalArgumentException.class);
    }
}
