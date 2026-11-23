package com.ssafy.apseogage.gateway.savedscenario;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/stores/{storeId}/scenarios")
public class SavedScenarioGatewayController {
    private final GatewayUserContext context;private final RestSavedScenarioClient client;
    public SavedScenarioGatewayController(GatewayUserContext context,RestSavedScenarioClient client){this.context=context;this.client=client;}
    @GetMapping(params="status!=DRAFT")
    public Map<String,Object> list(@PathVariable String businessId,@PathVariable String storeId,@RequestParam String status,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="true") boolean includeEvaluationSummary,@RequestParam(defaultValue="true") boolean includeCardTimeline,
        @RequestParam(required=false) String season,HttpServletRequest request) {
        var permissions=context.permissions(request);long user=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(BusinessException::notFound);
        if(user<=0 || !access.hasInternalMapping())throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        Long store=access.internalStoreIds().get(storeId);
        if(!access.storeIds().contains(storeId)||store==null||store<=0)throw BusinessException.notFound();
        if(!Set.of("SAVED","ACTIVE","ARCHIVED").contains(status)||page<0||size<1||size>100||season!=null)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return client.list(new RestSavedScenarioClient.Scope(user,access.internalBusinessId(),store,GatewayUserContext.requestId(request)),status,page,size,includeEvaluationSummary,includeCardTimeline);
    }
}
