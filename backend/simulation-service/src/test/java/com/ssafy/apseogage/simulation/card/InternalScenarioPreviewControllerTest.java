package com.ssafy.apseogage.simulation.card;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService.Diff;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService.Month;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService.Preview;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService.Summary;
import com.ssafy.apseogage.simulation.card.presentation.InternalScenarioPreviewController;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * CARD-08 HTTP 경계 (BE-044). 계산·결정론은 {@code ScenarioPreviewServiceTest} 가 덮고,
 * 여기서는 <b>계약이 HTTP 로 드러나는 부분</b>만 본다: 필수 필드, 범위 헤더 격리, 오류 코드 전달,
 * 그리고 <b>응답에 {@code resultId} 가 없다</b>는 것(BR-016, OQ-046 ②).
 */
class InternalScenarioPreviewControllerTest {

	private static final String PATH = "/internal/scenarios/scn_test/preview";

	private final ScenarioPreviewService service = mock(ScenarioPreviewService.class);
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		Clock clock = Clock.fixed(Instant.parse("2026-09-14T03:00:00Z"), ZoneId.of("Asia/Seoul"));
		mvc = MockMvcBuilders.standaloneSetup(new InternalScenarioPreviewController(service))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();
	}

	private MockHttpServletRequestBuilder request(String body) {
		return post(PATH)
				.header(InternalContextResolver.USER_ID, "7")
				.header(InternalContextResolver.BUSINESS_ID, "77")
				.header(InternalContextResolver.STORE_ID, "42")
				.header(InternalContextResolver.CALLER, "gateway")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body);
	}

	private static Preview preview(String previewStatus) {
		return new Preview("PREVIEW", previewStatus, 7L,
				List.of(new Month("2026-09", 4_120_000L, -320_000L)),
				6L, 18L, "1.0.0", null, null,
				new Summary(null, null, -840_000L, -840_000L, null, 4_120_000L),
				new Diff(-3_250_000L, -4_000_000L), "미리보기 결과입니다.",
				OffsetDateTime.parse("2026-09-14T12:00:00+09:00"));
	}

	@Test
	@DisplayName("200 응답에 resultKind=PREVIEW·요청 inputVersion·12개월 배열이 실리고 resultId 는 없다")
	void returnsPreviewWithoutResultId() throws Exception {
		when(service.preview(any(), eq("scn_test"), eq(18L), eq(6L), eq(7L), any(), anyString()))
				.thenReturn(preview("READY"));

		mvc.perform(request("""
						{"inputVersion":7,"scenarioVersion":6,"twinVersion":18}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.resultKind").value("PREVIEW"))
				.andExpect(jsonPath("$.previewStatus").value("READY"))
				.andExpect(jsonPath("$.inputVersion").value(7))
				.andExpect(jsonPath("$.monthly[0].endingBalance").value(4_120_000L))
				.andExpect(jsonPath("$.monthly[0].netCashFlow").value(-320_000L))
				// 저장하지 않으므로 발급할 ID 자체가 없다 (OQ-046 ②).
				.andExpect(jsonPath("$.resultId").doesNotExist());
	}

	@Test
	@DisplayName("일별 축을 계산하지 않아 날짜형 지표는 응답에서 빠진다 (non_null 직렬화)")
	void dateFieldsAreOmitted() throws Exception {
		when(service.preview(any(), anyString(), any(), any(), anyLong(), any(), anyString()))
				.thenReturn(preview("READY"));

		mvc.perform(request("""
						{"inputVersion":7}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.minimumBalance").value(-840_000L))
				.andExpect(jsonPath("$.summary.firstCashGapAt").doesNotExist());
	}

	@Test
	@DisplayName("twinVersion·scenarioVersion 은 생략할 수 있고 그대로 null 로 전달된다")
	void optionalVersionsArePassedThrough() throws Exception {
		when(service.preview(any(), anyString(), any(), any(), anyLong(), any(), anyString()))
				.thenReturn(preview("READY"));

		mvc.perform(request("""
						{"inputVersion":0}"""))
				.andExpect(status().isOk());

		verify(service).preview(any(), eq("scn_test"), eq(null), eq(null), eq(0L), eq(List.of()), anyString());
	}

	@Test
	@DisplayName("placements 는 카드 ID·YearMonth 로 바뀌어 서비스에 그대로 전달된다 (B-1)")
	void placementsArePassedToService() throws Exception {
		when(service.preview(any(), anyString(), any(), any(), anyLong(), any(), anyString()))
				.thenReturn(preview("READY"));

		mvc.perform(request("""
						{"inputVersion":3,"placements":[{"cardId":"card_a","executionMonth":"2026-11"}]}"""))
				.andExpect(status().isOk());

		verify(service).preview(any(), eq("scn_test"), eq(null), eq(null), eq(3L),
				eq(List.of(new ScenarioPreviewService.PlacementOverride("card_a", java.time.YearMonth.of(2026, 11)))),
				anyString());
	}

	@Test
	@DisplayName("placements 의 월 형식이 틀리거나 카드 ID 가 비면 400 이다")
	void malformedPlacementIsBadRequest() throws Exception {
		for (String body : List.of(
				"{\"inputVersion\":3,\"placements\":[{\"cardId\":\"card_a\",\"executionMonth\":\"2026-13\"}]}",
				"{\"inputVersion\":3,\"placements\":[{\"cardId\":\"\",\"executionMonth\":\"2026-11\"}]}")) {
			mvc.perform(request(body)).andExpect(status().isBadRequest());
		}
		verify(service, never()).preview(any(), anyString(), any(), any(), anyLong(), any(), anyString());
	}

	@Test
	@DisplayName("inputVersion 이 없으면 400 이다 — 응답이 돌려줄 값의 출처가 없다")
	void inputVersionIsRequired() throws Exception {
		mvc.perform(request("""
						{"twinVersion":18}"""))
				.andExpect(status().isBadRequest());

		verify(service, never()).preview(any(), anyString(), any(), any(), anyLong(), any(), anyString());
	}

	@Test
	@DisplayName("매장 범위 헤더가 없으면 404 다 — 존재 여부를 알려주지 않는다")
	void withoutStoreScopeIsNotFound() throws Exception {
		mvc.perform(post(PATH)
						.header(InternalContextResolver.USER_ID, "7")
						.header(InternalContextResolver.BUSINESS_ID, "77")
						.header(InternalContextResolver.CALLER, "gateway")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"inputVersion":7}"""))
				.andExpect(status().isNotFound());

		verify(service, never()).preview(any(), anyString(), any(), any(), anyLong(), any(), anyString());
	}

	@Test
	@DisplayName("불완전한 카드는 422 INCOMPLETE_CARD_EXISTS 로 그대로 나간다")
	void incompleteCardsAre422() throws Exception {
		when(service.preview(any(), anyString(), any(), any(), anyLong(), any(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.INCOMPLETE_CARD_EXISTS));

		mvc.perform(request("""
						{"inputVersion":7}"""))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("INCOMPLETE_CARD_EXISTS"));
	}

	@Test
	@DisplayName("계산 불가는 503 ENGINE_UNAVAILABLE 이다")
	void engineFailureIs503() throws Exception {
		when(service.preview(any(), anyString(), any(), any(), anyLong(), any(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.ENGINE_UNAVAILABLE));

		mvc.perform(request("""
						{"inputVersion":7}"""))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("ENGINE_UNAVAILABLE"));
	}
}
