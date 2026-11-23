package com.ssafy.apseogage.simulation.scenario.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.domain.CardInputValidator;
import com.ssafy.apseogage.simulation.card.presentation.CardResponse;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import com.ssafy.apseogage.simulation.common.error.*;
import java.net.URI;import java.time.OffsetDateTime;import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.*;

@RestController @Profile("api") @RequestMapping("/internal/scenarios")
public class InternalScenarioDraftController {
    public record Created(String scenarioId,String name,String status,long scenarioVersion,long baseTwinVersion,
        int horizonMonths,List<CardResponse> cards,OffsetDateTime createdAt) {}
    public record Summary(String scenarioId,String name,String status,long scenarioVersion,boolean active,
        OffsetDateTime updatedAt,OffsetDateTime savedAt,Object savedEvaluation,Object latestReevaluation,boolean stale,
        OffsetDateTime lastReevaluatedAt,List<Object> cardTimeline) {}
    public record PageInfo(int number,int size,long totalElements,long totalPages) {}
    public record Page(List<Summary> content,PageInfo page) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Evaluation(Object saved,Object latest,boolean stale,OffsetDateTime lastReevaluatedAt) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Detail(String scenarioId,String name,String status,long scenarioVersion,long twinVersion,
        int horizonMonths,JsonNode operatingPolicy,List<CardResponse> cards,Evaluation evaluation) {}
    public record CopyRequest(String name,boolean useLatestTwin) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record CopyReceipt(String scenarioId,String status,String sourceScenarioId,long scenarioVersion,
        List<CardResponse> cards,Object evaluation) {}
    private final ScenarioDraftAdmission admission;private final ScenarioDraftWorkspace workspace;private final ObjectMapper mapper;
    public InternalScenarioDraftController(ScenarioDraftAdmission a,ScenarioDraftWorkspace w,ObjectMapper m){admission=a;workspace=w;mapper=m;}
    @PostMapping
    public ResponseEntity<Created> create(InternalContext context,@RequestHeader("Idempotency-Key") String key,
        @RequestBody ScenarioDraftAdmission.Request request){
        var result=admission.create(scope(context),key,request);var c=result.created();
        return ResponseEntity.status(result.reused()?200:201).eTag("\""+c.scenarioVersion()+"\"")
            .location(URI.create("/internal/scenarios/"+c.scenarioId()))
            .body(new Created(c.scenarioId(),c.name(),"DRAFT",c.scenarioVersion(),c.baseTwinVersion(),c.horizonMonths(),List.of(),c.createdAt()));
    }
    @GetMapping(params="status=DRAFT")
    public Page list(InternalContext context,@RequestParam String status,@RequestParam(defaultValue="0") int page,
        @RequestParam(defaultValue="20") int size){
        if(!"DRAFT".equals(status))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var result=workspace.list(scope(context),page,size);
        return new Page(result.content().stream().map(s->new Summary(s.scenarioId(),s.name(),s.status(),s.versionNo(),false,s.updatedAt(),null,null,null,false,null,List.of())).toList(),
            new PageInfo(page,size,result.total(),(result.total()+size-1)/size));
    }
    @GetMapping("/{scenarioId}")
    public ResponseEntity<Detail> read(InternalContext context,@PathVariable String scenarioId){
        var detail=workspace.read(scope(context),scenarioId);var s=detail.snapshot();
        var missing=new HashMap<String,List<String>>();for(var card:s.cards())missing.put(card.cardId(),CardInputValidator.missingFields(card));
        var cards=new CardStorageService.Snapshot(s.input().versionNo(),s.cards(),missing);
        JsonNode policy=null;
        if(s.input().operatingPolicy()!=null)try{policy=mapper.readTree(s.input().operatingPolicy());if(!policy.isObject())throw new IllegalArgumentException();}
            catch(RuntimeException e){throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
        return ResponseEntity.ok().eTag("\""+s.input().versionNo()+"\"").body(new Detail(s.scenarioId(),s.name(),s.status(),s.input().versionNo(),
            detail.twinVersion(),s.input().horizonMonths()==null?12:s.input().horizonMonths(),policy,
            s.cards().stream().map(c->CardResponse.from(cards,c.cardId())).toList(),new Evaluation(null,null,false,null)));
    }
    @DeleteMapping("/{scenarioId}")
    public ResponseEntity<Void> delete(InternalContext context,@PathVariable String scenarioId,
        @RequestHeader(value="If-Match",required=false) String ifMatch){
        workspace.discard(scope(context),scenarioId,version(ifMatch));return ResponseEntity.noContent().build();
    }
    @PostMapping("/{scenarioId}/copy")
    public ResponseEntity<CopyReceipt> copy(InternalContext context,@PathVariable String scenarioId,@RequestBody CopyRequest request){
        if(request.useLatestTwin())throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var copied=workspace.copy(scope(context),scenarioId,request.name(),request.useLatestTwin());
        var missing=new HashMap<String,List<String>>();for(var card:copied.cards())missing.put(card.cardId(),CardInputValidator.missingFields(card));
        var cards=new CardStorageService.Snapshot(copied.input().versionNo(),copied.cards(),missing);
        var receipt=new CopyReceipt(copied.scenarioId(),"DRAFT",scenarioId,copied.input().versionNo(),
            copied.cards().stream().map(c->CardResponse.from(cards,c.cardId())).toList(),null);
        return ResponseEntity.created(URI.create("/internal/scenarios/"+copied.scenarioId())).eTag("\""+copied.input().versionNo()+"\"").body(receipt);
    }
    private static Scope scope(InternalContext c){if(!c.hasStore())throw BusinessException.notFound();return new Scope(c.userId(),c.businessId(),c.storeId());}
    private static Long version(String etag){
        if(etag==null)return null;
        if(!etag.matches("\"[1-9][0-9]*\""))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        try{return Long.valueOf(etag.substring(1,etag.length()-1));}catch(NumberFormatException e){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    }
}
