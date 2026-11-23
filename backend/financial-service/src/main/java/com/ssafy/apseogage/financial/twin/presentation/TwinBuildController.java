package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.application.TwinBuildService;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBuildRepository.Job;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/twin-builds")
public class TwinBuildController {
    private final TwinBuildService service;
    public TwinBuildController(TwinBuildService service){this.service=service;}
    @PostMapping
    public ResponseEntity<?> accept(@RequestBody TwinBuildService.Request request,@RequestHeader("Idempotency-Key") String key,
            @RequestAttribute("apseogage.requestId") String requestId,InternalContext context) {
        var accepted=service.accept(context,request,key,requestId);
        return ResponseEntity.status(accepted.reused()?200:202).body(acceptance(accepted.job()));
    }
    @GetMapping("/jobs/{jobId}")
    public Object job(@PathVariable String jobId,@RequestHeader(value="X-Store-Id",required=false) String store,InternalContext context){
        if(store!=null && !context.hasStore())throw new com.ssafy.apseogage.financial.common.error.BusinessException(
                com.ssafy.apseogage.financial.common.error.ErrorCode.UNAUTHORIZED);
        return wrapper(service.find(context,jobId));
    }
    @GetMapping("/current-job")
    public Object current(InternalContext context){return wrapper(service.current(context));}
    @PostMapping("/jobs/{jobId}/retry")
    public ResponseEntity<?> retry(@PathVariable String jobId,@RequestHeader("Idempotency-Key") String key,
            @RequestAttribute("apseogage.requestId") String requestId,InternalContext context) {
        var accepted=service.retry(context,jobId,key,requestId);
        return ResponseEntity.status(accepted.reused()?200:202).body(Map.of("storeId",accepted.job().storeId(),"job",acceptance(accepted.job())));
    }
    private static Map<String,Object> acceptance(Job job) {
        var result=new NullableFields();result.put("jobId",job.jobId());result.put("type","TWIN_BUILD");
        result.put("status",job.status());result.put("retryOfJobId",job.retryOfJobId());return result;
    }
    private static Object wrapper(Job job) {
        var result=acceptance(job);result.put("stage",job.status().equals("RUNNING")?"CAPTURING":job.status());
        result.put("progressPercent",job.status().equals("SUCCEEDED")?100:null);result.put("retryable",job.retryable());
        result.put("errorCode",job.errorCode());result.put("errorMessage",job.errorCode()==null?null:"분석을 완료하지 못했습니다. 다시 시도해 주세요.");
        result.put("resultRef",job.resultVersion()==null?null:Map.of("twinVersion",job.resultVersion()));
        result.put("requestId",job.requestId());result.put("createdAt",job.createdAt());result.put("startedAt",job.startedAt());result.put("completedAt",job.completedAt());
        result.put("updatedAt",job.updatedAt());
        return Map.of("storeId",job.storeId(),"job",result);
    }
    public static final class NullableFields extends LinkedHashMap<String,Object> {
        @Override public Object put(String key,Object value) {
            return super.put(key,value==null?tools.jackson.databind.node.NullNode.getInstance():value);
        }
    }
}
