package com.ssafy.apseogage.notification.alert;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.notification.alert.domain.RiskPolicy;
import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class RiskPolicyTest {
    @ParameterizedTest
    @CsvSource(value={
        "SAFE,CASH_GAP,10000,-1000,null,2027-01,CRITICAL",
        "RESERVE_BREACH,CASH_GAP,10000,-1000,null,2027-01,CRITICAL",
        "SAFE,RESERVE_BREACH,10000,9999,null,null,WARNING",
        "SAFE,SAFE,10000,7000,null,null,WARNING",
        "SAFE,SAFE,10000,7001,null,null,NONE",
        "SAFE,SAFE,0,-3000,null,null,NONE",
        "SAFE,SAFE,-1000,-3000,null,null,NONE",
        "CASH_GAP,SAFE,-1000,10000,2027-01,null,NONE",
        "CASH_GAP,CASH_GAP,-1000,-1000,2027-04,2027-01,CRITICAL",
        "CASH_GAP,CASH_GAP,-1000,-1000,2027-01,2027-04,NONE"
    },nullValues="null")
    void onlyWorseningAlertsAtInclusiveThreshold(String before,String after,long b,long a,String gapB,String gapA,String severity) {
        var result=RiskPolicy.evaluate(new RiskPolicy.Source("scn_example",1,"res_old","res_new",before,after,b,a,gapB,gapA,"SCENARIO_RISK:scn_example:twin1"),new BigDecimal("0.30"));
        assertThat(result.severity()).isEqualTo(severity);
    }
    @Test void highestSeverityKeepsAllActualChangesAndRuleConditions() {
        var result=RiskPolicy.evaluate(new RiskPolicy.Source("scn_example",1,"res_old","res_new","SAFE","CASH_GAP",10000L,-1000L,null,"2027-01","key"),new BigDecimal("0.30"));
        assertThat(result.severity()).isEqualTo("CRITICAL");
        assertThat(result.changes()).hasSize(3);
        assertThat(result.conditions()).hasSize(3);
    }
    @Test void unknownPriorMetricsRemainNullAndNeverBecomeZero() {
        var result=RiskPolicy.evaluate(new RiskPolicy.Source("scn_example",1,"res_old","res_new",null,"RESERVE_BREACH",null,100L,null,null,"key"),new BigDecimal("0.30"));
        assertThat(result.changeRate()).isNull();
        assertThat(result.changes()).hasSize(2);
    }
}
