package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.TimelineMove;
import com.ssafy.apseogage.simulation.card.application.TimelineApprovalService;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.presentation.InternalTimelineController;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * CARD-07 HTTP 경계 (BE-032). 저장·Twin 판정은 각각 {@code CardStorageServiceTest}·
 * {@code TimelineApprovalServiceTest} 가 덮고, 여기서는 <b>계약이 HTTP 로 드러나는 부분</b>만 본다:
 * 월 문자열 파싱, 필수 필드, 범위 헤더 격리, 오류 코드 전달.
 */
class InternalTimelineControllerTest {

	private static final String PATH = "/internal/scenarios/scn_test/timeline";

	private final TimelineApprovalService approval = mock(TimelineApprovalService.class);
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		Clock clock = Clock.fixed(Instant.parse("2026-09-14T03:00:00Z"), ZoneId.of("Asia/Seoul"));
		mvc = MockMvcBuilders.standaloneSetup(new InternalTimelineController(approval))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();
	}

	private MockHttpServletRequestBuilder request(String body) {
		return patch(PATH)
				.header(InternalContextResolver.USER_ID, "7")
				.header(InternalContextResolver.BUSINESS_ID, "77")
				.header(InternalContextResolver.STORE_ID, "42")
				.header(InternalContextResolver.CALLER, "gateway")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body);
	}

	private static Snapshot snapshot() {
		CardSnapshot card = CardSnapshot.builder().cardId("card_1").scheduleMode("USER_SELECTED")
				.runDurationMonths(2).locked(false).status("READY")
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 11),
						"USER_SELECTED", true, OffsetDateTime.parse("2026-09-14T12:00:00+09:00"), null, 0,
						OffsetDateTime.parse("2026-09-14T12:00:00+09:00"))))
				.allowedMonths(List.of()).build();
		return new Snapshot(4, List.of(card), Map.of("card_1", List.of()));
	}

	@Test
	@DisplayName("승인하면 저장된 실행 월과 새 scenarioVersion 을 돌려준다")
	void approvesAndReturnsStoredSchedule() throws Exception {
		when(approval.approve(any(), any(), anyLong(), any(), any(), any())).thenReturn(snapshot());

		mvc.perform(request("""
						{"expectedScenarioVersion":3,
						 "moves":[{"cardId":"card_1","scheduleMode":"USER_SELECTED",
						           "executionMonths":["2026-11","2027-01"],"runDurationMonths":2}]}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.scenarioVersion").value(4))
				.andExpect(jsonPath("$.cards[0].cardId").value("card_1"))
				.andExpect(jsonPath("$.cards[0].executionMonths[0]").value("2026-11"));

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<TimelineMove>> captor = ArgumentCaptor.forClass(List.class);
		verify(approval).approve(any(Scope.class), any(), anyLong(), any(), captor.capture(), any());
		assertThat(captor.getValue().getFirst().executionMonths())
				.containsExactly(YearMonth.of(2026, 11), YearMonth.of(2027, 1));
	}

	@Test
	@DisplayName("source.twinVersion 을 승인 검증으로 그대로 넘긴다")
	void passesTwinVersionThrough() throws Exception {
		when(approval.approve(any(), any(), anyLong(), any(), any(), any())).thenReturn(snapshot());

		mvc.perform(request("""
						{"expectedScenarioVersion":3,
						 "source":{"scenarioVersion":3,"twinVersion":14},
						 "moves":[{"cardId":"card_1","scheduleMode":"USER_SELECTED",
						           "executionMonths":["2026-11"],"runDurationMonths":1}]}
						"""))
				.andExpect(status().isOk());

		verify(approval).approve(any(), any(), anyLong(), org.mockito.ArgumentMatchers.eq(14L), any(), any());
	}

	@Test
	@DisplayName("operatingPolicy 를 도메인 값으로 바꿔 넘긴다")
	void convertsOperatingPolicy() throws Exception {
		when(approval.approve(any(), any(), anyLong(), any(), any(), any())).thenReturn(snapshot());

		mvc.perform(request("""
						{"expectedScenarioVersion":3,"moves":[],
						 "operatingPolicy":{"profileType":"KEEP_RESERVE","reserveRatio":0.30,
						   "basis":"BASELINE_REVENUE","targetMetric":"MONTH_END_CASH_BALANCE",
						   "policyVersion":"V6_20260908"}}
						"""))
				.andExpect(status().isOk());

		ArgumentCaptor<OperatingPolicy> captor = ArgumentCaptor.forClass(OperatingPolicy.class);
		verify(approval).approve(any(), any(), anyLong(), any(), any(), captor.capture());
		assertThat(captor.getValue().profileType()).isEqualTo(OperatingPolicy.ProfileType.KEEP_RESERVE);
		assertThat(captor.getValue().reserveRatio()).isEqualByComparingTo("0.30");
	}

	@Test
	@DisplayName("월 형식이 틀리면 저장에 닿기 전에 400 이다")
	void rejectsMalformedMonth() throws Exception {
		mvc.perform(request("""
						{"expectedScenarioVersion":3,
						 "moves":[{"cardId":"card_1","scheduleMode":"USER_SELECTED",
						           "executionMonths":["2026-13"],"runDurationMonths":1}]}
						"""))
				.andExpect(status().isBadRequest());

		verify(approval, never()).approve(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("계약상 상수가 아닌 basis 는 400 이다 (REVIEW HIGH-1)")
	void rejectsInjectedBasis() throws Exception {
		mvc.perform(request("""
						{"expectedScenarioVersion":3,"moves":[],
						 "operatingPolicy":{"profileType":"MAX_REVENUE","reserveRatio":null,
						   "basis":"BASELINE_REVENUE\\",\\"profileType\\":\\"KEEP_RESERVE",
						   "targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}}
						"""))
				.andExpect(status().isBadRequest());

		verify(approval, never()).approve(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("expectedScenarioVersion 이 없으면 400 이다")
	void rejectsMissingExpectedScenarioVersion() throws Exception {
		mvc.perform(request("""
						{"moves":[{"cardId":"card_1","scheduleMode":"USER_SELECTED",
						           "executionMonths":["2026-11"],"runDurationMonths":1}]}
						"""))
				.andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("매장 범위 헤더가 없으면 404 다 — 존재 여부를 알려주지 않는다")
	void hidesResourceWithoutStoreScope() throws Exception {
		mvc.perform(patch(PATH)
						.header(InternalContextResolver.USER_ID, "7")
						.header(InternalContextResolver.BUSINESS_ID, "77")
						.header(InternalContextResolver.CALLER, "gateway")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"expectedScenarioVersion":3,"moves":[]}
								"""))
				.andExpect(status().isNotFound());

		verify(approval, never()).approve(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("승인 거절(409)은 그대로 전달한다")
	void propagatesVersionConflict() throws Exception {
		when(approval.approve(any(), any(), anyLong(), any(), any(), any()))
				.thenThrow(new BusinessException(ErrorCode.VERSION_CONFLICT));

		mvc.perform(request("""
						{"expectedScenarioVersion":3,"source":{"twinVersion":14},"moves":[]}
						"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
	}
}
