package com.ssafy.apseogage.financial.ai.basis;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.ai.basis.infrastructure.TwinBasisReader;
import com.ssafy.apseogage.financial.ai.basis.presentation.TwinBasisController;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code FIN-I04} HTTP 경계.
 *
 * <p>{@code FIN-I02}·{@code FIN-I03} 이 세운 {@code /internal} 규약을 그대로 따르는지
 * 본다 — fail-closed {@code 401}, 매장 불일치 {@code 404}(403 아님), 확정 Twin 없음
 * {@code 409}.
 *
 * <p><b>응답에 금액이 없다는 것을 특히 본다.</b> 이 계약이 숫자를 담기 시작하면
 * {@code FIN-I01}·{@code FIN-I02} 와 책임이 겹치고, "어느 계약으로 무엇을 받는가" 가
 * 다시 흐려진다.
 */
class TwinBasisControllerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	private static final String PATH = "/internal/stores/{storeId}/twin-basis";

	private static final OffsetDateTime AS_OF =
			OffsetDateTime.of(2026, 9, 2, 10, 0, 0, 0, ZoneOffset.ofHours(9));

	private TwinBasisReader reader;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
		reader = Mockito.mock(TwinBasisReader.class);
		Clock clock = Clock.fixed(Instant.parse("2026-09-10T03:00:00Z"), ZoneId.of("Asia/Seoul"));

		mvc = MockMvcBuilders
				.standaloneSetup(new TwinBasisController(reader))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(clock))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@AfterEach
	void cleanUpMdc() {
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	private static MockHttpServletRequestBuilder ok() {
		return get(PATH, STORE_ID)
				.header(InternalContextResolver.USER_ID, USER_ID)
				.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
				.header(InternalContextResolver.STORE_ID, STORE_ID)
				.header(InternalContextResolver.CALLER, "simulation");
	}

	private void latestIs(long versionNo) {
		when(reader.latest(anyLong(), anyLong()))
				.thenReturn(new TwinBasisReader.Version(versionNo, AS_OF, AS_OF.minusMinutes(5)));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("정상 응답")
	class Success {

		@Test
		@DisplayName("versionId 없이 부르면 latest 만 온다")
		void latestOnly() throws Exception {
			latestIs(14L);

			mvc.perform(ok())
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.latest.twinVersion").value(14))
					.andExpect(jsonPath("$.latest.asOf").value("2026-09-02T10:00:00+09:00"))
					.andExpect(jsonPath("$.latest.sourceSyncedAt").value("2026-09-02T09:55:00+09:00"))
					.andExpect(jsonPath("$.requested").doesNotExist());
		}

		@Test
		@DisplayName("versionId 를 주면 그 버전의 번호를 함께 준다 (OQ-014 변환)")
		void withRequested() throws Exception {
			latestIs(14L);
			when(reader.byId(anyLong(), anyLong(), Mockito.eq(900L)))
					.thenReturn(Optional.of(new TwinBasisReader.Version(
							12L, AS_OF.minusDays(14), null)));

			mvc.perform(ok().param("versionId", "900"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.latest.twinVersion").value(14))
					.andExpect(jsonPath("$.requested.twinVersion").value(12));
		}

		@Test
		@DisplayName("응답에 금액 필드와 내부 PK 가 없다")
		void noMoneyNoPk() throws Exception {
			latestIs(14L);

			String json = mvc.perform(ok()).andReturn().getResponse().getContentAsString();

			org.assertj.core.api.Assertions.assertThat(json)
					.doesNotContain("currentCashBalance")
					.doesNotContain("balance")
					.doesNotContain("twinVersionId")
					.doesNotContain("financialTwinId");
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("인가와 오류")
	class Failures {

		@Test
		@DisplayName("필수 헤더가 없으면 401 이다 (fail-closed)")
		void missingHeaders() throws Exception {
			mvc.perform(get(PATH, STORE_ID)).andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("X-Internal-Caller 가 없으면 401 이다")
		void missingCaller() throws Exception {
			mvc.perform(get(PATH, STORE_ID)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID))
					.andExpect(status().isUnauthorized());
		}

		@Test
		@DisplayName("경로와 X-Store-Id 가 다르면 404 다 (403 아님)")
		void storeMismatch() throws Exception {
			mvc.perform(get(PATH, 999L)
							.header(InternalContextResolver.USER_ID, USER_ID)
							.header(InternalContextResolver.BUSINESS_ID, BUSINESS_ID)
							.header(InternalContextResolver.STORE_ID, STORE_ID)
							.header(InternalContextResolver.CALLER, "simulation"))
					.andExpect(status().isNotFound());
		}

		@Test
		@DisplayName("확정 Twin 이 없으면 409 TWIN_NOT_READY 다")
		void twinNotReady() throws Exception {
			when(reader.latest(anyLong(), anyLong()))
					.thenThrow(new BusinessException(ErrorCode.TWIN_NOT_READY));

			mvc.perform(ok())
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("TWIN_NOT_READY"));
		}

		@Test
		@DisplayName("남의 매장 versionId 는 404 다 — 존재 여부를 알려주지 않는다")
		void foreignVersionId() throws Exception {
			latestIs(14L);
			when(reader.byId(anyLong(), anyLong(), anyLong())).thenReturn(Optional.empty());

			mvc.perform(ok().param("versionId", "4300"))
					.andExpect(status().isNotFound());
		}

		@Test
		@DisplayName("versionId 가 0 이나 음수면 400 이다")
		void nonPositiveVersionId() throws Exception {
			latestIs(14L);

			mvc.perform(ok().param("versionId", "0")).andExpect(status().isBadRequest());
			mvc.perform(ok().param("versionId", "-1")).andExpect(status().isBadRequest());
		}

		@Test
		@DisplayName("versionId 가 숫자가 아니면 400 이다 (500 아님)")
		void nonNumericVersionId() throws Exception {
			latestIs(14L);

			mvc.perform(ok().param("versionId", "abc")).andExpect(status().isBadRequest());
		}
	}
}
