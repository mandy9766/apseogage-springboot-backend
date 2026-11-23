package com.ssafy.apseogage.simulation.scenario;

import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.scenario.infrastructure.SavedScenarioHistoryFacts;
import com.ssafy.apseogage.simulation.run.application.SimulationResultQuery;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import tools.jackson.databind.json.JsonMapper;

class SavedScenarioHistoryQueryTest {
    @Test void projectsStoredMonthlyMetricsAndSavedTimeWithoutPrivateTwinPkOrInventedDelta() {
        var storage=mock(ScenarioStorageService.class);var reports=mock(SimulationResultQuery.class);
        var facts=mock(SavedScenarioHistoryFacts.class);
        var scope=new ScenarioStorageService.Scope(3,7,9);var savedAt=OffsetDateTime.parse("2026-09-15T12:00:00Z");
        var saved=new ScenarioSnapshot.Evaluation("eval_saved",7,"res_saved",999,"SAVED_SNAPSHOT","USER",false,true,savedAt.minusDays(2),1000L,null);
        var latest=new ScenarioSnapshot.Evaluation("eval_latest",7,"res_latest",1000,"LATEST_REEVALUATION","USER",true,false,savedAt.plusDays(1),1000L,"{\"minimumMonthEndBalanceDelta\":-200,\"cashGapChange\":\"NONE\"}");
        var historyOnly=new ScenarioSnapshot.Evaluation("eval_history",7,"res_history",999,"LATEST_REEVALUATION","DATA_SYNC",false,true,savedAt.plusDays(2),1000L,null);
        var input=new ScenarioSnapshot.VersionInput(7,999,"plan",12,null,null,null,null,null,null,null,null,savedAt,3);
        var snapshot=ScenarioSnapshot.builder().scenarioId("scn_plan").name("plan").status("SAVED").createdAt(savedAt).updatedAt(savedAt).input(input).evaluations(List.of(historyOnly,latest,saved)).build();
        when(storage.list(scope,"SAVED",0,20)).thenReturn(new ScenarioStorageService.Page(List.of(new ScenarioStorageService.Summary("scn_plan","plan","SAVED",7,savedAt)),1,0,20));
        when(storage.read(scope,"scn_plan")).thenReturn(snapshot);
        when(facts.savedAt(7,9,"scn_plan",7)).thenReturn(savedAt);
        when(reports.report(7,9,"res_saved")).thenReturn(report(12,1000));
        when(reports.report(7,9,"res_latest")).thenReturn(report(13,800));
        when(reports.report(7,9,"res_history")).thenReturn(report(12,900));
        var result=new SavedScenarioHistoryQuery(storage,reports,facts,JsonMapper.builder().build()).list(scope,"SAVED",0,20,true,true);
        var item=(Map<?,?>)((List<?>)result.get("content")).getFirst();
        assertThat(item.get("savedAt")).isEqualTo(savedAt);
        assertThat(item.get("stale")).isEqualTo(false);
        assertThat(((Map<?,?>)item.get("savedEvaluation")).get("twinVersion")).isEqualTo(12);
        assertThat(((Map<?,?>)item.get("latestReevaluation")).get("minimumMonthEndBalanceDelta")).isEqualTo(-200);
        assertThat(item.toString()).doesNotContain("999","1000L","baseTwinVersionId","evaluationId");
        verify(reports).report(7,9,"res_saved"); verify(reports).report(7,9,"res_latest"); verifyNoMoreInteractions(reports);
    }
    @Test void draftDoesNotFallThroughIntoHistory() {
        var storage=mock(ScenarioStorageService.class);
        var query=new SavedScenarioHistoryQuery(storage,mock(SimulationResultQuery.class),mock(SavedScenarioHistoryFacts.class),JsonMapper.builder().build());
        assertThatThrownBy(()->query.list(new ScenarioStorageService.Scope(3,7,9),"DRAFT",0,20,true,true)).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        verifyNoInteractions(storage);
    }
    private static Map<String,Object> report(int twin,int minimum) {
        return Map.of("basis",Map.of("twinVersion",twin),"monthlyRisk",Map.of("minimumMonthEndBalance",minimum));
    }
}
