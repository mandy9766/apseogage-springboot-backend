package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.application.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.*;

@RestController
@RequestMapping("/internal/twin-views/current/assumptions")
public class TwinAssumptionController {
    private final TwinAssumptionService service;
    private final ObjectMapper json;
    public TwinAssumptionController(TwinAssumptionService service,ObjectMapper mapper) {
        this.service=service;
        this.json=mapper.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
    }
    record Trend(String type,BigDecimal monthlyGrowthRate) {}
    record Season(Integer month,BigDecimal revenueRate) {}
    record Request(Long expectedVersion,UUID idempotencyKey,Long minimumReserveAmount,Boolean userConfirmed,
            ApprovedBaselineAssumptions baselineAssumptions,Trend revenueTrend,BigDecimal materialCostRate,List<Season> seasonality) {}
    @PutMapping
    public TwinAssumptionService.Saved save(@RequestBody String body,InternalContext context,
            @RequestAttribute("apseogage.requestId") String requestId) {
        TwinBuildService.requireStore(context);
        Request request;
        try {request=json.readValue(body,Request.class);}
        catch(RuntimeException e){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
        if(request==null || !Boolean.TRUE.equals(request.userConfirmed()) || request.baselineAssumptions()==null)
            throw new BusinessException(ErrorCode.ASSUMPTION_NOT_CONFIRMED);
        if(request.expectedVersion()==null || request.idempotencyKey()==null || request.minimumReserveAmount()==null)
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        aliases(request);
        return service.save(new TwinScope(context.businessId(),context.storeId()),context.userId(),request.expectedVersion(),
                request.idempotencyKey(),request.minimumReserveAmount(),request.baselineAssumptions(),requestId);
    }
    private static void aliases(Request r) {
        var a=r.baselineAssumptions();
        if(r.revenueTrend()!=null) {
            var t=r.revenueTrend();var growth=t.monthlyGrowthRate();
            if("FLAT".equals(t.type()) && growth==null)growth=BigDecimal.ZERO;
            if(growth==null || a.revenue().monthlyGrowthRate()==null || growth.compareTo(a.revenue().monthlyGrowthRate())!=0
                    || !("GROWTH".equals(t.type()) && growth.signum()>0 || "DECLINE".equals(t.type()) && growth.signum()<0
                    || "FLAT".equals(t.type()) && growth.signum()==0)) invalid();
        }
        if(r.materialCostRate()!=null) {
            var material=a.costs().stream().filter(c->"MATERIAL_COST".equals(c.category()) && c.driver()==BaselineInput.Driver.REVENUE).toList();
            if(material.isEmpty() || material.stream().anyMatch(c->c.rate().compareTo(r.materialCostRate())!=0))invalid();
        }
        if(r.seasonality()!=null) {
            var normalized=new TreeMap<Integer,BigDecimal>();
            for(var s:r.seasonality()) {
                if(s==null || s.month()==null || s.revenueRate()==null || s.month()<1 || s.month()>12
                        || normalized.put(s.month(),BigDecimal.ONE.add(s.revenueRate()))!=null)invalid();
            }
            if(!normalized.keySet().equals(a.revenue().seasonality().keySet()) || normalized.entrySet().stream()
                    .anyMatch(e->e.getValue().compareTo(a.revenue().seasonality().get(e.getKey()))!=0))invalid();
        }
    }
    private static void invalid(){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
}
