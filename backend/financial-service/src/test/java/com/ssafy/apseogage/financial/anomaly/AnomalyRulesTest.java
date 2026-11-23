package com.ssafy.apseogage.financial.anomaly;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.anomaly.domain.AnomalyRules;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;

class AnomalyRulesTest {
    @Test void salesBoundaryAndInsufficientSamples() {
        assertThat(AnomalyRules.sales(List.of(100L,100L,100L),85,new BigDecimal("-0.15"))).isTrue();
        assertThat(AnomalyRules.sales(List.of(100L,100L,100L),86,new BigDecimal("-0.15"))).isFalse();
        assertThat(AnomalyRules.sales(List.of(100L,100L),50,new BigDecimal("-0.15"))).isFalse();
        assertThat(AnomalyRules.sales(List.of(0L,0L,0L),0,new BigDecimal("-0.15"))).isFalse();
    }
    @Test void materialRatioUsesPercentagePointsNotPercent() {
        assertThat(AnomalyRules.material(20,100,23,100,new BigDecimal("0.03"))).isTrue();
        assertThat(AnomalyRules.material(20,100,22,100,new BigDecimal("0.03"))).isFalse();
        assertThat(AnomalyRules.material(20,0,23,100,new BigDecimal("0.03"))).isFalse();
    }
    @Test void largeExpenseRequiresAllThreeGuardsAndExactMedian() {
        assertThat(AnomalyRules.large(Collections.nCopies(10,30000L),100000,new BigDecimal("3"))).isTrue();
        assertThat(AnomalyRules.large(Collections.nCopies(10,30000L),99999,new BigDecimal("3"))).isFalse();
        assertThat(AnomalyRules.large(Collections.nCopies(9,30000L),100000,new BigDecimal("3"))).isFalse();
        assertThat(AnomalyRules.large(List.of(1L,1L,1L,1L,30000L,40000L,40000L,40000L,40000L,40000L),104999,new BigDecimal("3"))).isFalse();
    }
    @Test void increaseAndForecastRequireNonzeroBaselineAndAdverseDirection() {
        assertThat(AnomalyRules.increased(100,105,new BigDecimal("0.05"))).isTrue();
        assertThat(AnomalyRules.increased(0,100,new BigDecimal("0.05"))).isFalse();
        assertThat(AnomalyRules.forecast(100,70,new BigDecimal("0.30"))).isTrue();
        assertThat(AnomalyRules.forecast(-100,-130,new BigDecimal("0.30"))).isTrue();
        assertThat(AnomalyRules.forecast(-100,-70,new BigDecimal("0.30"))).isFalse();
        assertThat(AnomalyRules.forecast(0,-100,new BigDecimal("0.30"))).isFalse();
    }
    @Test void subtractionAndMeanDoNotOverflowAtSafeMoneyLimit() {
        long safe=9007199254740991L;
        assertThat(AnomalyRules.sales(Collections.nCopies(4,safe),1,new BigDecimal("-0.15"))).isTrue();
        assertThat(AnomalyRules.forecast(safe,-safe,new BigDecimal("0.30"))).isTrue();
    }
}
