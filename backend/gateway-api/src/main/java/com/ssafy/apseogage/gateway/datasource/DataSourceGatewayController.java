package com.ssafy.apseogage.gateway.datasource;

import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.error.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

/** Stored Financial data and explicit data-preserving disconnect. */
@RestController
@RequestMapping("/api/v1/businesses/{businessId}/data-sources")
public class DataSourceGatewayController {
    private final GatewayUserContext context;
    private final RestDataSourceClient client;
    public DataSourceGatewayController(GatewayUserContext context, RestDataSourceClient client) {
        this.context=context; this.client=client;
    }
    @GetMapping
    public DataSourceResponses.SourceList list(@PathVariable String businessId, HttpServletRequest request) {
        return client.list(scope(businessId,request));
    }
    @GetMapping("/{dataSourceId}")
    public DataSourceResponses.Source detail(@PathVariable String businessId, @PathVariable String dataSourceId,
            HttpServletRequest request) {
        var scope=scope(businessId,request);
        try { PublicId.parse(PublicId.Prefix.DATA_SOURCE,dataSourceId); }
        catch(IllegalArgumentException e) { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
        if(!dataSourceId.matches("ds_[A-Za-z0-9]{26}")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return client.detail(scope,dataSourceId);
    }
    private RestDataSourceClient.Scope scope(String businessId,HttpServletRequest request) {
        var permissions=context.permissions(request);
        long userId=GatewayUserContext.requireInternalUserId(permissions);
        var access=permissions.access(businessId).orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_NOT_FOUND));
        // Business-scoped requests do not require a primary store or store mappings.
        if(userId<=0 || access.internalBusinessId()==null || access.internalBusinessId()<=0)
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new RestDataSourceClient.Scope(userId,access.internalBusinessId(),access.businessId(),GatewayUserContext.requestId(request));
    }
    @DeleteMapping("/{dataSourceId}")
    public DataSourceResponses.Disconnected disconnect(@PathVariable String businessId,@PathVariable String dataSourceId,
            @RequestParam(defaultValue="true") boolean keepData,HttpServletRequest request) {
        var scope=scope(businessId,request);
        if(!dataSourceId.matches("ds_[A-Za-z0-9]{26}")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return client.disconnect(scope,dataSourceId,keepData);
    }
}
