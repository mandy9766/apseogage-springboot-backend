package com.ssafy.apseogage.financial.settlement;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.settlement.application.ReconciliationCommandService;
import com.ssafy.apseogage.financial.settlement.application.SettlementQueryService;
import com.ssafy.apseogage.financial.settlement.presentation.ReconciliationController;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 진입점의 매장 범위 검증 (BE-017 · NFR-007).
 *
 * <h2>왜 따로 두는가</h2>
 * 조회 조건은 <b>경로의</b> {@code storeId} 를 쓴다. 헤더가 매장 B 인 호출자가 매장 A
 * 경로로 물으면 조건은 매장 A 로 걸리고 매장 A 의 데이터가 정상 응답으로 나간다 —
 * 서비스까지 내려가면 정상 조회로 보여 {@code ReconciliationIsolationTest} 로는 잡히지
 * 않는다.
 *
 * <p>BE-014 에서 이 구멍이 리뷰에 걸렸고 BE-016 에서 같은 형태의 테스트를 뒀다. 이번에는
 * 핸들러가 넷이라 넷 다 본다.
 *
 * <p>DB 가 필요 없어 standalone 으로 세운다 ({@code SettlementExplanationControllerTest}
 * 와 같은 형태).
 */
class ReconciliationControllerTest {

	private static final String BASE = "/internal/stores/42";

	private final SettlementQueryService query = mock(SettlementQueryService.class);
	private final ReconciliationCommandService command = mock(ReconciliationCommandService.class);
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.standaloneSetup(new ReconciliationController(query, command))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).build();
	}

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
			headers(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b,
					long headerStore) {
		return b.header("X-User-Id", 1).header("X-Business-Id", 7)
				.header("X-Store-Id", headerStore)
				.header(InternalContextResolver.CALLER, "gateway");
	}

	@Test
	@DisplayName("SET-01 — 헤더 매장과 경로 매장이 다르면 404 다 (403 아님)")
	void settlementsRejectStoreMismatch() throws Exception {
		mvc.perform(headers(get(BASE + "/settlements"), 43)).andExpect(status().isNotFound());
		verifyNoInteractions(query);
	}

	@Test
	@DisplayName("SET-02 — 헤더 매장과 경로 매장이 다르면 404 다")
	void reconciliationsRejectStoreMismatch() throws Exception {
		mvc.perform(headers(get(BASE + "/reconciliations"), 43)).andExpect(status().isNotFound());
		verifyNoInteractions(query);
	}

	@Test
	@DisplayName("SET-03 — 헤더 매장과 경로 매장이 다르면 404 다")
	void linkRejectsStoreMismatch() throws Exception {
		mvc.perform(headers(post(BASE + "/reconciliations"), 43)
						.header("Idempotency-Key", java.util.UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"expectedEventId\":\"cfe_1\",\"depositEventId\":\"cfe_2\"}"))
				.andExpect(status().isNotFound());
		verifyNoInteractions(command);
	}

	@Test
	@DisplayName("SET-04 — 헤더 매장과 경로 매장이 다르면 404 다")
	void unlinkRejectsStoreMismatch() throws Exception {
		mvc.perform(headers(delete(BASE + "/reconciliations/rcn_1"), 43))
				.andExpect(status().isNotFound());
		verifyNoInteractions(command);
	}

	@Test
	@DisplayName("헤더 매장과 경로 매장이 같으면 조회된다 — 위 404 가 다른 이유로 난 것이 아니다")
	void matchingStoreIsServed() throws Exception {
		when(query.settlements(anyLong(), anyLong(), any(), any(), any()))
				.thenReturn(new SettlementQueryService.Settlements(List.of(),
						new SettlementQueryService.Summary(0, 0, 0, null)));

		mvc.perform(headers(get(BASE + "/settlements"), 42)).andExpect(status().isOk());
	}

	@Test
	@DisplayName("값이 null 이어도 키가 남는다 — set.md §7 (tx.md §6 인용)")
	void nullValuesKeepTheirKeys() throws Exception {
		when(query.settlements(anyLong(), anyLong(), any(), any(), any()))
				.thenReturn(new SettlementQueryService.Settlements(
						List.of(new SettlementQueryService.Settlement(
								"sch_1", "CARD", null, 100_000L, 0L, 2_500L, 97_500L, null,
								null, null, null, null, "PENDING", "EXPECTED")),
						new SettlementQueryService.Summary(97_500L, 0L, 1L, null)));

		mvc.perform(headers(get(BASE + "/settlements"), 42))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].actualDepositAmount").doesNotExist())
				.andExpect(jsonPath("$.content[0]").value(
						org.hamcrest.Matchers.hasKey("actualDepositAmount")))
				.andExpect(jsonPath("$.content[0]").value(
						org.hamcrest.Matchers.hasKey("settlementDiffAmount")))
				.andExpect(jsonPath("$.content[0]").value(
						org.hamcrest.Matchers.hasKey("settlementLagDays")))
				.andExpect(jsonPath("$.summary").value(
						org.hamcrest.Matchers.hasKey("averageLagDays")));
	}

	@Test
	@DisplayName("SET-03 이 201 과 Location 을 낸다")
	void linkReturnsCreatedWithLocation() throws Exception {
		when(command.linkIdempotent(anyLong(), anyLong(), anyString(), anyString(), any(), anyLong(), any(), any()))
				.thenReturn(new ReconciliationCommandService.LinkResult(new ReconciliationCommandService.Linked("rcn_9", "MATCHED", 0L, 2L, true), false));

		mvc.perform(headers(post(BASE + "/reconciliations"), 42)
						.header("Idempotency-Key", java.util.UUID.randomUUID())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"expectedEventId\":\"cfe_1\",\"depositEventId\":\"cfe_2\"}"))
				.andExpect(status().isCreated())
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
						.header().string("Location", "/internal/stores/42/reconciliations/rcn_9"))
				.andExpect(jsonPath("$.reconciliationId").value("rcn_9"))
				.andExpect(jsonPath("$.twinRebuildRequired").value(true));
	}

	@Test
	@DisplayName("SET-04 가 204 를 내고 본문이 없다")
	void unlinkReturnsNoContent() throws Exception {
		mvc.perform(headers(delete(BASE + "/reconciliations/rcn_9"), 42))
				.andExpect(status().isNoContent());
	}

	@Test
	void idempotentReplayReturnsOk() throws Exception {
		when(command.linkIdempotent(anyLong(), anyLong(), anyString(), anyString(), any(), anyLong(), any(), any()))
				.thenReturn(new ReconciliationCommandService.LinkResult(
						new ReconciliationCommandService.Linked("rcn_9", "MATCHED", 0L, 2L, true), true));
		mvc.perform(headers(post(BASE + "/reconciliations"), 42)
				.header("Idempotency-Key", java.util.UUID.randomUUID())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"expectedEventId\":\"cfe_1\",\"depositEventId\":\"cfe_2\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.reconciliationId").value("rcn_9"));
	}

	@Test
	void malformedKeyIsRejectedBeforeCommand() throws Exception {
		mvc.perform(headers(post(BASE + "/reconciliations"), 42)
				.header("Idempotency-Key", "not-a-uuid")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"expectedEventId\":\"cfe_1\",\"depositEventId\":\"cfe_2\"}"))
				.andExpect(status().isBadRequest());
		verifyNoInteractions(command);
	}

	@Test
	void linkRequiresIdempotencyKey() throws Exception {
		when(command.link(anyLong(), anyLong(), anyString(), anyString(), any(), anyLong(), any()))
				.thenReturn(new ReconciliationCommandService.Linked("rcn_9", "MATCHED", 0L, 2L, true));
		mvc.perform(headers(post(BASE + "/reconciliations"), 42)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"expectedEventId\":\"cfe_1\",\"depositEventId\":\"cfe_2\"}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("응답에 내부 PK 가 없다 — 공개 식별자만 나간다")
	void noInternalPrimaryKeyLeaks() throws Exception {
		when(query.settlements(anyLong(), anyLong(), any(), any(), any()))
				.thenReturn(new SettlementQueryService.Settlements(
						List.of(new SettlementQueryService.Settlement(
								"sch_1", "CARD", null, 100_000L, 0L, 2_500L, 97_500L, null,
								97_500L, null, 0L, 2, "MATCHED", "EXPECTED")),
						new SettlementQueryService.Summary(97_500L, 97_500L, 0L,
								new BigDecimal("2.0"))));

		String body = mvc.perform(headers(get(BASE + "/settlements"), 42))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		org.assertj.core.api.Assertions.assertThat(body)
				.doesNotContain("settlementExpectationId")
				.doesNotContain("cashFlowEventId")
				.doesNotContain("settlementMatchId");
	}
}
