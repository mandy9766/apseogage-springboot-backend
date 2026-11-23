package com.ssafy.apseogage.gateway.simulationresult;

import com.ssafy.apseogage.gateway.twin.RestTwinClient;
import com.ssafy.apseogage.gateway.twin.TwinResponses;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.time.YearMonth;
import java.util.HashMap;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Compose saved results with actual cash aggregates from the SAME immutable Twin version. */
@Component
public class ResultHistoricalActuals {
    private final RestTwinClient twins;
    private final ObjectMapper mapper;
    public ResultHistoricalActuals(RestTwinClient twins,ObjectMapper mapper) { this.twins=twins;this.mapper=mapper; }
    public JsonNode enrich(RestSimulationResultClient.Scope scope,JsonNode report) {
        if (!report.path("historicalActualMonthly").isEmpty()) return report;
        var basis=report.path("basis");
        if(!basis.path("twinVersion").isIntegralNumber() || basis.path("twinVersion").longValue()<=0
                || !basis.path("baseMonth").asText().matches("[0-9]{4}-(0[1-9]|1[0-2])"))
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        long version=basis.path("twinVersion").longValue();
        var out=(ObjectNode)report.deepCopy();
        TwinResponses.Twin twin;
        try {
            twin=twins.twin(new RestTwinClient.Scope(scope.userId(),scope.businessId(),scope.storeId(),scope.requestId()),version);
        } catch (BusinessException failure) {
            var data=out.path("dataBasis").isObject()?(ObjectNode)out.get("dataBasis"):mapper.createObjectNode();
            var limits=mapper.createArrayNode();
            for(var limit:data.path("limitations")) limits.add(limit);
            limits.add("작년 실적을 불러오지 못했어요. 다시 불러오면 재시도해요.");
            data.set("limitations",limits);out.set("dataBasis",data);
            return out;
        }
        if(twin==null || !Long.valueOf(version).equals(twin.twinVersion())) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        if(twin.diagnostic()==null || twin.diagnostic().analyzedMonths()==null) return out;
        var actual=new HashMap<String,TwinResponses.ActualMonth>();
        for(var month:twin.diagnostic().analyzedMonths()) {
            if(actual.putIfAbsent(month.month(),month)!=null) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        var rows=mapper.createArrayNode();var first=YearMonth.parse(basis.path("baseMonth").asText()).minusYears(1);
        for(int i=0;i<12;i++) {
            String month=first.plusMonths(i).toString();var observed=actual.get(month);
            var row=mapper.createObjectNode().put("month",month);
            if(observed!=null && "AVAILABLE".equals(observed.dataStatus()) && observed.netCashFlow()!=null)
                row.put("netCashFlow",observed.netCashFlow());
            else row.putNull("netCashFlow");
            rows.add(row);
        }
        out.set("historicalActualMonthly",rows);return out;
    }
}
