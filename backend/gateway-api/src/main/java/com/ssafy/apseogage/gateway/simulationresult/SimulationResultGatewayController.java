package com.ssafy.apseogage.gateway.simulationresult;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

/** Read-only SIM-02/03. Authentication and public-to-private scope resolution belong to Gateway. */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/stores/{storeId}/simulation-results")
public class SimulationResultGatewayController {
    private final GatewayUserContext context;
    private final RestSimulationResultClient client;
    private final ResultHistoricalActuals history;
    public SimulationResultGatewayController(GatewayUserContext context, RestSimulationResultClient client, ResultHistoricalActuals history) {
        this.context=context;this.client=client;this.history=history;
    }
    @GetMapping("/{resultId}")
    @Operation(summary="SIM-02 저장된 시뮬레이션 결과 조회")
    public JsonNode report(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String resultId,
            HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);
        return history.enrich(scope,client.report(scope,resultId));
    }
    @GetMapping("/{resultId}/daily")
    @Operation(summary="SIM-03 저장된 30일 일별 결과 조회")
    public JsonNode daily(@PathVariable String businessId,@PathVariable String storeId,@PathVariable String resultId,
            @RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to,HttpServletRequest request) {
        var scope=scope(request,businessId,storeId);
        if((from==null)!=(to==null) || from!=null && from.isAfter(to)) throw new BusinessException(ErrorCode.INVALID_DATE_RANGE);
        return client.daily(scope,resultId,from,to);
    }
    private RestSimulationResultClient.Scope scope(HttpServletRequest request,String businessId,String storeId) {
        var permissions=context.permissions(request);
        long userId=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(BusinessException::notFound);
        if(userId<=0 || !access.hasInternalMapping()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        Long store=access.internalStoreIds().get(storeId);
        if(!access.storeIds().contains(storeId) || store==null || store<=0) throw BusinessException.notFound();
        return new RestSimulationResultClient.Scope(userId,access.internalBusinessId(),store,GatewayUserContext.requestId(request));
    }
}
