package com.ssafy.apseogage.simulation.scenario.application;

import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot.Evaluation;
import com.ssafy.apseogage.simulation.scenario.infrastructure.SavedScenarioHistoryFacts;
import com.ssafy.apseogage.simulation.run.application.SimulationResultQuery;
import com.ssafy.apseogage.simulation.common.error.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.NullNode;

/** SCN-01 saved/history projection. It never schedules a Job or recomputes financial metrics. */
@Service
public class SavedScenarioHistoryQuery {
    private final ScenarioStorageService storage; private final SimulationResultQuery reports;
    private final SavedScenarioHistoryFacts facts; private final ObjectMapper mapper;
    public SavedScenarioHistoryQuery(ScenarioStorageService storage,SimulationResultQuery reports,SavedScenarioHistoryFacts facts,ObjectMapper mapper) {
        this.storage=storage;this.reports=reports;this.facts=facts;this.mapper=mapper;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> list(ScenarioStorageService.Scope scope,String status,int page,int size,boolean evaluations,boolean cards) {
        if(status==null || !Set.of("SAVED","ACTIVE","ARCHIVED").contains(status))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var found=storage.list(scope,status,page,size);
        var content=found.content().stream().map(row->project(scope,storage.read(scope,row.scenarioId()),evaluations,cards)).toList();
        return Map.of("content",content,"page",Map.of("number",page,"size",size,"totalElements",found.total(),"totalPages",(found.total()+size-1)/size));
    }
    private Map<String,Object> project(ScenarioStorageService.Scope scope,ScenarioSnapshot snapshot,boolean evaluations,boolean cards) {
        Evaluation saved=snapshot.evaluations().stream().filter(e->"SAVED_SNAPSHOT".equals(e.evaluationType())).findFirst().orElse(null);
        Evaluation latest=snapshot.evaluations().stream().filter(e->e.current()&&"LATEST_REEVALUATION".equals(e.evaluationType())).findFirst().orElse(null);
        var result=new LinkedHashMap<String,Object>();
        result.put("scenarioId",snapshot.scenarioId());result.put("name",snapshot.name());result.put("status",snapshot.status());
        result.put("scenarioVersion",snapshot.input().versionNo());result.put("active","ACTIVE".equals(snapshot.status()));result.put("updatedAt",snapshot.updatedAt());
        result.put("snapshotId",nullable(facts.snapshotId(scope.businessId(),scope.storeId(),snapshot.scenarioId(),snapshot.input().versionNo())));
        result.put("savedAt",nullable(facts.savedAt(scope.businessId(),scope.storeId(),snapshot.scenarioId(),snapshot.input().versionNo())));
        result.put("savedEvaluation",evaluations&&saved!=null?evaluation(scope,saved,false):NullNode.instance);
        result.put("latestReevaluation",evaluations&&latest!=null?evaluation(scope,latest,true):NullNode.instance);
        Evaluation current=latest==null?saved:latest;
        result.put("stale",current!=null && (current.stale() || current.latestTwinVersionId()!=null && current.latestTwinVersionId()!=current.twinVersionId()));
        result.put("lastReevaluatedAt",latest==null?NullNode.instance:latest.evaluatedAt());
        result.put("cardTimeline",cards?snapshot.cards().stream().map(card->{
            var c=new LinkedHashMap<String,Object>();c.put("cardId",card.cardId());c.put("title",card.title());
            c.put("executionMonths",card.distinctExecutionMonths().stream().map(Object::toString).toList());
            // No execution-completion producer exists. Past calendar dates are not proof of execution.
            c.put("completed",NullNode.instance);return c;
        }).toList():List.of());
        return result;
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> evaluation(ScenarioStorageService.Scope scope,Evaluation evaluation,boolean delta) {
        var report=reports.report(scope.businessId(),scope.storeId(),evaluation.resultId());
        var basis=(Map<String,Object>)report.get("basis");var risk=(Map<String,Object>)report.get("monthlyRisk");
        var result=new LinkedHashMap<String,Object>();result.put("resultId",evaluation.resultId());
        result.put("twinVersion",basis.get("twinVersion"));result.put("minimumMonthEndBalance",nullable(risk.get("minimumMonthEndBalance")));
        result.put("firstCashGapMonth",nullable(risk.get("firstCashGapMonth")));
        if(delta) {
            var stored=evaluation.deltaSummary()==null?mapper.createObjectNode():mapper.readTree(evaluation.deltaSummary());
            result.put("minimumMonthEndBalanceDelta",stored.path("minimumMonthEndBalanceDelta").isNumber()?stored.path("minimumMonthEndBalanceDelta").numberValue():NullNode.instance);
            result.put("cashGapChange",stored.path("cashGapChange").isString()?stored.path("cashGapChange").asText():NullNode.instance);
        }
        return result;
    }
    private static Object nullable(Object value) { return value==null?NullNode.instance:value; }
}
