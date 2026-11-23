package com.ssafy.apseogage.gateway.twin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.ssafy.apseogage.gateway.twin.RestTwinClient.Scope;
import com.ssafy.apseogage.gateway.twin.TwinResponses.*;
import java.time.OffsetDateTime;
import java.util.List;

public interface BaselineCalculationClient {
    Result get(Scope scope,long version);
    Result retry(Scope scope,long version);
    @JsonIgnoreProperties(ignoreUnknown=true)
    record CashMonth(String month,long startingBalance,long cashIn,long cashOut,long endingBalance,String confidence) {}
    /** Private scope remains inside Gateway; controllers never serialize this transport. */
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Result(long businessId,long storeId,long twinVersion,String status,boolean retryable,
        OffsetDateTime asOf,Integer inputVersion,String assumptionVersion,String modelVersion,String engineVersion,
        Long minimumReserveAmount,List<CashMonth> monthly,MonthlyRisk monthlyRisk,List<Daily> daily,DailyRisk dailyRisk,
        List<String> limitations,EstimationProvenance estimationProvenance) {}
}
