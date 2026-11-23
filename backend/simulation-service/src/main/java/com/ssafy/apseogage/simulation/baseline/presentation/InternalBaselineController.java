package com.ssafy.apseogage.simulation.baseline.presentation;

import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.common.error.*;
import com.ssafy.apseogage.simulation.common.web.*;
import com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController @Profile("api") @RequestMapping("/internal/baseline-results")
public class InternalBaselineController {
    private final BaselineCalculationService service;
    public InternalBaselineController(BaselineCalculationService service){this.service=service;}

    @GetMapping
    public JsonNode get(InternalContext context,@RequestParam long storeId,@RequestParam long twinVersion) {
        scope(context,storeId,twinVersion);
        return service.response(service.result(context.businessId(),storeId,twinVersion));
    }

    @PostMapping("/retry")
    public JsonNode retry(InternalContext context,@RequestBody Map<String,Object> body,HttpServletRequest request) {
        long store,version;
        try {
            if(!body.keySet().equals(Set.of("storeId","twinVersion"))) throw new IllegalArgumentException();
            store=ApprovedBaselineInputAdapter.integer(body.get("storeId"));version=ApprovedBaselineInputAdapter.integer(body.get("twinVersion"));
        } catch(IllegalArgumentException malformed) {throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
        scope(context,store,version);
        String requestId=(String)request.getAttribute(RequestIdFilter.ATTRIBUTE);
        return service.response(service.retry(context.businessId(),store,version,context.userId(),requestId));
    }

    private static void scope(InternalContext context,long store,long version) {
        if(store<=0 || version<=0)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        if(!context.matchesStore(store))throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
    }
}
