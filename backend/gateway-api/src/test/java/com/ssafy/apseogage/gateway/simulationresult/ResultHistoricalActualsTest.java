package com.ssafy.apseogage.gateway.simulationresult;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.gateway.twin.*;
import com.ssafy.apseogage.gateway.common.error.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
class ResultHistoricalActualsTest {
 private final RestTwinClient twins=mock(RestTwinClient.class);
 private final RestSimulationResultClient.Scope scope=new RestSimulationResultClient.Scope(7,31,41,"request");
 private final JsonMapper mapper=JsonMapper.builder().build();
 @Test void usesResultsFrozenVersionAndMatchesLastYearIncludingZeroAndMissingMonths() {
  var twin=mock(TwinResponses.Twin.class); var diagnostic=mock(TwinResponses.Diagnostic.class);
  when(twin.twinVersion()).thenReturn(3L); when(twin.diagnostic()).thenReturn(diagnostic);
  when(diagnostic.analyzedMonths()).thenReturn(List.of(
   new TwinResponses.ActualMonth("2025-09",200L,250L,-50L,"AVAILABLE"),
   new TwinResponses.ActualMonth("2025-10",0L,0L,0L,"AVAILABLE"),
   new TwinResponses.ActualMonth("2025-11",100L,0L,100L,"INCOMPLETE"),
   new TwinResponses.ActualMonth("2026-09",999L,0L,999L,"AVAILABLE")));
  when(twins.twin(new RestTwinClient.Scope(7,31,41L,"request"),3L)).thenReturn(twin);
  var raw=mapper.readTree("{\"basis\":{\"baseMonth\":\"2026-09\",\"twinVersion\":3},\"historicalActualMonthly\":[],\"summary\":{\"endingBalance\":123}}");
  var actual=new ResultHistoricalActuals(twins,mapper).enrich(scope,raw);
  assertThat(actual.path("historicalActualMonthly").size()).isEqualTo(12);
  assertThat(actual.at("/historicalActualMonthly/0/netCashFlow").longValue()).isEqualTo(-50);
  assertThat(actual.at("/historicalActualMonthly/1/netCashFlow").longValue()).isZero();
  assertThat(actual.at("/historicalActualMonthly/2/netCashFlow").isNull()).isTrue();
  assertThat(actual.at("/historicalActualMonthly/11/month").asText()).isEqualTo("2026-08");
  assertThat(actual.at("/summary/endingBalance").longValue()).isEqualTo(123);
  verify(twins).twin(new RestTwinClient.Scope(7,31,41L,"request"),3L);
 }
 @Test void financialOutageKeepsSavedResultAndDisclosesComparisonFailure() {
  when(twins.twin(any(),eq(3L))).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
  var raw=mapper.readTree("{\"basis\":{\"baseMonth\":\"2026-09\",\"twinVersion\":3},\"historicalActualMonthly\":[],\"dataBasis\":{\"limitations\":[]}}");
  var actual=new ResultHistoricalActuals(twins,mapper).enrich(scope,raw);
  assertThat(actual.path("historicalActualMonthly").isEmpty()).isTrue();
  assertThat(actual.at("/dataBasis/limitations").toString()).contains("작년 실적");
 }
}
