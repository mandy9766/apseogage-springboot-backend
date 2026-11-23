package com.ssafy.apseogage.simulation.card;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.presentation.InternalCardController;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Malformed CARD-02/CARD-03 payloads must stop at the HTTP validation boundary. */
class CardRequestValidationTest {

	private static final Clock CLOCK = Clock.fixed(
			OffsetDateTime.parse("2026-09-15T12:00:00+09:00").toInstant(),
			ZoneId.of("Asia/Seoul"));
	private static final String CARDS = "/internal/scenarios/scn_1/cards";

	private final CardStorageService cards = mock(CardStorageService.class);
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		when(cards.read(any(), any())).thenReturn(snapshot(3));
		when(cards.update(any(), any(), anyLong(), any(), any())).thenReturn(snapshot(4));
		mvc = MockMvcBuilders.standaloneSetup(new InternalCardController(cards, CLOCK))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(CLOCK))
				.build();
	}

	@Test
	@DisplayName("CARD-02: effects 안의 null은 서버 오류가 아니라 400 VALIDATION_ERROR다")
	void createRejectsNullEffectAsValidationError() throws Exception {
		mvc.perform(scoped(post(CARDS))
					.header("If-Match", "\"3\"")
					.header("Idempotency-Key", "2d66a5b2-6bfb-47ac-b534-3d74658204ef")
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"kind":"DECISION","actionType":"ADVERTISING","title":"review",
							 "scheduleMode":"USER_SELECTED","effects":[null]}
							"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(cards, never()).add(any(), any(), anyLong(), any(), any(), any());
	}

	@ParameterizedTest(name = "[{index}] effects element: {0}")
	@ValueSource(strings = {
			"null",
			"true",
			"42",
			"\"text\"",
			"{\"effectType\":\"ONE_TIME_EXPENSE\",\"valueUnit\":\"KRW\",\"value\":\"not-a-number\"}"
	})
	@DisplayName("CARD-03: null, primitive, malformed effect는 400 VALIDATION_ERROR다")
	void patchRejectsMalformedEffectAsValidationError(String effect) throws Exception {
		mvc.perform(scoped(patch(CARDS + "/card_1"))
					.header("If-Match", "\"3\"")
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"effects\":[" + effect + "]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(cards, never()).update(any(), any(), anyLong(), any(), any());
	}

	@Test
	@DisplayName("CARD-03: int 범위를 넘는 runDurationMonths는 잘라내지 않고 400으로 거절한다")
	void patchRejectsRunDurationOverflow() throws Exception {
		mvc.perform(scoped(patch(CARDS + "/card_1"))
					.header("If-Match", "\"3\"")
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"runDurationMonths\":2147483648}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(cards, never()).update(any(), any(), anyLong(), any(), any());
	}

	private static MockHttpServletRequestBuilder scoped(MockHttpServletRequestBuilder request) {
		return request
				.header(InternalContextResolver.CALLER, "gateway-api")
				.header(InternalContextResolver.USER_ID, "7")
				.header(InternalContextResolver.BUSINESS_ID, "31")
				.header(InternalContextResolver.STORE_ID, "41");
	}

	private static Snapshot snapshot(long version) {
		CardSnapshot card = CardSnapshot.builder()
				.cardId("card_1")
				.scheduleMode("USER_SELECTED")
				.status("INCOMPLETE")
				.build();
		return new Snapshot(version, List.of(card), Map.of("card_1", List.of()));
	}
}
