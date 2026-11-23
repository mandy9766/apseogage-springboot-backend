package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Creation;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardPatch;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.presentation.InternalCardController;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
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
 * CARD-02·03·04 HTTP 경계 (S15P21A308-300). 저장 규칙은 {@code CardStorageServiceTest} 가 덮고, 여기서는
 * <b>계약이 HTTP 로 드러나는 부분</b>만 본다 — 공개 어휘가 저장 어휘로 바뀌어 저장 계층에 닿는지,
 * {@code If-Match}·{@code ETag}·상태 코드, 범위 헤더 격리, 그리고 일정 규칙이 {@code 422} 로 나오는지.
 */
class InternalCardControllerTest {

	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-09-15T12:00:00+09:00");
	private static final Clock CLOCK = Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Seoul"));
	private static final String CARDS = "/internal/scenarios/scn_1/cards";

	private final CardStorageService cards = mock(CardStorageService.class);
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.standaloneSetup(new InternalCardController(cards, CLOCK))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(CLOCK))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@Test
	@DisplayName("CARD-02: 공개 어휘가 저장 어휘로 바뀌어 저장 계층에 닿고, 201 + ETag(새 버전) + 새 카드만 돌려준다")
	void addTranslatesVocabularyAndAnswersCreated() throws Exception {
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3, card("card_old", "READY", 1)));
		when(cards.add(any(), eq("scn_1"), eq(3L), any(), any(), any())).thenReturn(new Creation(
				snapshot(4, card("card_old", "READY", 1), card("card_new", "INCOMPLETE", null)), "card_new", false));

		mvc.perform(scoped(post(CARDS)).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isCreated())
				.andExpect(header().string("ETag", "\"4\""))
				.andExpect(jsonPath("$.cardId").value("card_new"))
				.andExpect(jsonPath("$.status").value("INCOMPLETE"))
				.andExpect(jsonPath("$.scenarioVersion").value(4))
				.andExpect(jsonPath("$.effects[0].effectType").value("ONE_TIME_EXPENSE"))
				.andExpect(jsonPath("$.effects[0].valueUnit").value("KRW"))
				.andExpect(jsonPath("$.effects[0].value").value(1000000))
				.andExpect(jsonPath("$.executionMonths[0]").value("2026-10"))
				.andExpect(jsonPath("$.missingFields[0]").value("runDurationMonths"))
				.andExpect(jsonPath("$.effects[0].name").doesNotExist());

		ArgumentCaptor<CardSnapshot> stored = ArgumentCaptor.forClass(CardSnapshot.class);
		verify(cards).add(any(), eq("scn_1"), eq(3L), stored.capture(), any(), any());
		CardSnapshot input = stored.getValue();
		assertThat(input.source()).isEqualTo("USER_INPUT");
		assertThat(input.creationMethod()).isEqualTo("DIRECT");
		assertThat(input.userConfirmed()).as("켠 효과가 전부 확인됐으면 카드도 확인 (결정 ⑦)").isTrue();
		assertThat(input.executionMonths()).hasSize(1);
		assertThat(input.executionMonths().get(0).month()).isEqualTo(YearMonth.of(2026, 10));
		CardEffectSnapshot effect = input.effects().get(0);
		assertThat(effect.effectType()).isEqualTo("ONE_TIME");
		assertThat(effect.direction()).isEqualTo("OUT");
		assertThat(effect.unit()).isEqualTo("AMOUNT");
		assertThat(effect.amount()).isEqualTo(1_000_000L);
		assertThat(effect.effectSource()).isEqualTo("USER");
		assertThat(effect.name()).isEqualTo("ONE_TIME_EXPENSE");
	}

	@Test
	@DisplayName("약한 ETag(W/\"3\") 도 expectedVersion 3 으로 읽는다")
	void weakIfMatchIsParsed() throws Exception {
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3));
		when(cards.add(any(), eq("scn_1"), eq(3L), any(), any(), any()))
				.thenReturn(new Creation(snapshot(4, card("card_new", "READY", 1)), "card_new", false));

		mvc.perform(scoped(post(CARDS)).header("If-Match", "W/\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isCreated());

		verify(cards).add(any(), eq("scn_1"), eq(3L), any(), any(), any());
	}

	@Test
	@DisplayName("If-Match 가 없으면 400 이고 저장 계층을 부르지 않는다 — 버전 불일치(409)와 다르다")
	void missingIfMatchIsBadRequestBeforeStorage() throws Exception {
		mvc.perform(scoped(post(CARDS))
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		verify(cards, never()).add(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("CARD-02: Idempotency-Key 가 없으면 400 이고 저장 계층을 부르지 않는다 (결정 ⑧)")
	void missingIdempotencyKeyIsBadRequestBeforeStorage() throws Exception {
		mvc.perform(post(CARDS)
						.header(InternalContextResolver.USER_ID, "7")
						.header(InternalContextResolver.BUSINESS_ID, "31")
						.header(InternalContextResolver.STORE_ID, "41")
						.header(InternalContextResolver.CALLER, "gateway-api")
						.header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		verify(cards, never()).add(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("CARD-02: 재사용이면 201 이 아니라 200 이고, 기존 카드와 현재 ETag 를 돌려준다 (결정 ⑧)")
	void replayAnswersOkWithExistingCard() throws Exception {
		when(cards.add(any(), eq("scn_1"), eq(3L), any(), any(), any()))
				.thenReturn(new Creation(snapshot(9, card("card_old", "READY", 1)), "card_old", true));

		mvc.perform(scoped(post(CARDS)).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isOk())
				.andExpect(header().string("ETag", "\"9\""))
				.andExpect(jsonPath("$.cardId").value("card_old"))
				.andExpect(jsonPath("$.scenarioVersion").value(9));
	}

	@Test
	@DisplayName("CARD-02: 요청 해시는 본문에서만 나온다 — If-Match 가 달라도 같은 해시다 (결정 ⑧)")
	void requestHashIgnoresIfMatch() throws Exception {
		when(cards.add(any(), eq("scn_1"), eq(3L), any(), any(), any()))
				.thenReturn(new Creation(snapshot(4, card("card_new", "READY", 1)), "card_new", false));
		when(cards.add(any(), eq("scn_1"), eq(8L), any(), any(), any()))
				.thenReturn(new Creation(snapshot(9, card("card_new", "READY", 1)), "card_new", true));
		String body = createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW");

		mvc.perform(scoped(post(CARDS)).header("If-Match", "\"3\"")
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
		mvc.perform(scoped(post(CARDS)).header("If-Match", "\"8\"")
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());

		ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
		verify(cards, org.mockito.Mockito.times(2))
				.add(any(), eq("scn_1"), anyLong(), any(), any(), hash.capture());
		assertThat(hash.getAllValues().get(0))
				.as("If-Match 가 3 → 8 로 바뀌어도 본문이 같으면 해시가 같아야 한다")
				.isEqualTo(hash.getAllValues().get(1));
	}

	@Test
	@DisplayName("X-Business-Id 가 없으면 401 이다 — 내부 문맥은 클라이언트 입력이 아니라 Gateway 의 판정 결과다")
	void missingBusinessHeaderIsUnauthorized() throws Exception {
		mvc.perform(post(CARDS)
						.header(InternalContextResolver.USER_ID, "7")
						.header(InternalContextResolver.STORE_ID, "41")
						.header(InternalContextResolver.CALLER, "gateway-api")
						.header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		verify(cards, never()).add(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("매장 범위가 없는 호출은 404 다 — 존재 여부를 알려주지 않는다")
	void missingStoreScopeIsNotFound() throws Exception {
		mvc.perform(post(CARDS)
						.header(InternalContextResolver.USER_ID, "7")
						.header(InternalContextResolver.BUSINESS_ID, "31")
						.header(InternalContextResolver.CALLER, "gateway-api")
						.header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isNotFound());
		verify(cards, never()).add(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("실행 월 중복은 422 INVALID_EXECUTION_MONTHS 다 — CARD-07 승인과 같은 판정을 받는다")
	void duplicateExecutionMonthsAreUnprocessable() throws Exception {
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3));

		mvc.perform(scoped(post(CARDS)).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("\"2026-10\",\"2026-10\"", "ONE_TIME_EXPENSE", "KRW")))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("INVALID_EXECUTION_MONTHS"));
		verify(cards, never()).add(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("SETTLEMENT_DELAY 는 저장 어휘가 없어 400 이다 — 미완성(INCOMPLETE)이 아니라 형식 오류")
	void settlementDelayEffectIsBadRequest() throws Exception {
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3));

		mvc.perform(scoped(post(CARDS)).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content(createBody("\"2026-10\"", "SETTLEMENT_DELAY", "DAY")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		verify(cards, never()).add(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("CARD-03: status→enabled 로 옮기고, runDurationMonths:null 은 지우기, 부재 필드는 건드리지 않는다")
	void patchMapsStatusToEnabledAndKeepsAbsentFields() throws Exception {
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3, card("card_old", "READY", 1)));
		when(cards.update(any(), eq("scn_1"), eq(3L), eq("card_old"), any()))
				.thenReturn(snapshot(4, card("card_old", "INACTIVE", null)));

		mvc.perform(scoped(patch(CARDS + "/card_old")).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INACTIVE\",\"runDurationMonths\":null}"))
				.andExpect(status().isOk())
				.andExpect(header().string("ETag", "\"4\""))
				.andExpect(jsonPath("$.cardId").value("card_old"))
				.andExpect(jsonPath("$.status").value("INACTIVE"))
				.andExpect(jsonPath("$.scenarioVersion").value(4));

		ArgumentCaptor<CardPatch> patch = ArgumentCaptor.forClass(CardPatch.class);
		verify(cards).update(any(), eq("scn_1"), eq(3L), eq("card_old"), patch.capture());
		CardPatch p = patch.getValue();
		assertThat(p.enabled()).isNotNull();
		assertThat(p.enabled().value()).isFalse();
		assertThat(p.runDurationMonths()).as("null 은 지우기 — Change 는 있고 값은 null").isNotNull();
		assertThat(p.runDurationMonths().value()).isNull();
		assertThat(p.title()).as("부재 필드는 Change 자체가 없다").isNull();
		assertThat(p.effects()).isNull();
		assertThat(p.executionMonths()).isNull();
	}

	@Test
	@DisplayName("CARD-03: 잠긴 후보 카드는 후보 밖 달로 옮길 수 있고, 잠금을 풀 때는 후보 안이어야 한다 (BR-041, 2026-09-25)")
	void lockedCandidateCardMayStartOutsideCandidatesUntilUnlocked() throws Exception {
		CardSnapshot candidates = card("card_old", "READY", 2).toBuilder().scheduleMode("AUTO_PLACED").locked(true)
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(YearMonth.of(2027, 1), "AUTO_PLACED", true, NOW, null, 0, NOW)))
				.allowedMonths(List.of(new CardSnapshot.AllowedMonth(YearMonth.of(2027, 1), NOW),
						new CardSnapshot.AllowedMonth(YearMonth.of(2027, 2), NOW)))
				.build();
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3, candidates));
		when(cards.update(any(), eq("scn_1"), eq(3L), eq("card_old"), any())).thenReturn(snapshot(4, candidates));

		mvc.perform(scoped(patch(CARDS + "/card_old")).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content("{\"executionMonths\":[\"2027-03\"],\"locked\":true}"))
				.andExpect(status().isOk());

		// 풀면서 후보 밖에 두면 거부, 가장 가까운 후보로 함께 옮기면 통과
		mvc.perform(scoped(patch(CARDS + "/card_old")).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content("{\"executionMonths\":[\"2027-03\"],\"locked\":false}"))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("INVALID_EXECUTION_MONTHS"));
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3, candidates.toBuilder()
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(YearMonth.of(2027, 3), "AUTO_PLACED", true, NOW, null, 0, NOW)))
				.build()));
		mvc.perform(scoped(patch(CARDS + "/card_old")).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content("{\"locked\":false}"))
				.andExpect(status().isUnprocessableEntity());
		mvc.perform(scoped(patch(CARDS + "/card_old")).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content("{\"executionMonths\":[\"2027-02\"],\"locked\":false}"))
				.andExpect(status().isOk());
		verify(cards, org.mockito.Mockito.times(2)).update(any(), eq("scn_1"), eq(3L), eq("card_old"), any());
	}

	@Test
	@DisplayName("CARD-03: 모르는 status 값은 400 이다")
	void unknownStatusIsBadRequest() throws Exception {
		when(cards.read(any(), eq("scn_1"))).thenReturn(snapshot(3, card("card_old", "READY", 1)));

		mvc.perform(scoped(patch(CARDS + "/card_old")).header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ARCHIVED\"}"))
				.andExpect(status().isBadRequest());
		verify(cards, never()).update(any(), any(), anyLong(), any(), any());
	}

	@Test
	@DisplayName("CARD-04: 204 + ETag(새 버전)")
	void deleteAnswersNoContentWithEtag() throws Exception {
		when(cards.delete(any(), eq("scn_1"), eq(3L), eq("card_old"))).thenReturn(snapshot(4));

		mvc.perform(scoped(delete(CARDS + "/card_old")).header("If-Match", "\"3\""))
				.andExpect(status().isNoContent())
				.andExpect(header().string("ETag", "\"4\""));
	}

	// ── 픽스처 ──

	private static MockHttpServletRequestBuilder scoped(MockHttpServletRequestBuilder request) {
		return request
				.header(InternalContextResolver.USER_ID, "7")
				.header(InternalContextResolver.BUSINESS_ID, "31")
				.header(InternalContextResolver.STORE_ID, "41")
				.header(InternalContextResolver.CALLER, "gateway-api")
				// CARD-02 만 요구하지만(결정 ⑧) 다른 메서드에서는 무시되므로 한 곳에 둔다.
				.header("Idempotency-Key", "4e2b8c1a-0000-4000-8000-000000000001");
	}

	/** {@code card.md} CARD-02 §1 예시 모양 그대로의 요청 본문. */
	private static String createBody(String executionMonths, String effectType, String valueUnit) {
		return "{"
				+ "\"kind\":\"DECISION\",\"actionType\":\"MARKETING_CAMPAIGN\",\"title\":\"겨울 광고 집행\","
				+ "\"effects\":[{"
				+ "\"effectRole\":\"DIRECT\",\"effectType\":\"" + effectType + "\",\"enabled\":true,\"inputMode\":\"DIRECT\","
				+ "\"value\":1000000,\"valueUnit\":\"" + valueUnit + "\",\"direction\":\"INCREASE\",\"valueOperation\":\"DELTA\","
				+ "\"rateBasis\":null,\"scope\":{\"type\":\"STORE\",\"referenceKey\":null},\"changeCause\":\"COST_CHANGE\","
				+ "\"costLink\":{\"driver\":\"FIXED\"},\"periodAnchor\":\"EACH_EXECUTION\",\"startOffsetMonths\":0,"
				+ "\"durationMonths\":1,\"recurrence\":\"NONE\","
				+ "\"paymentTerms\":{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0},"
				+ "\"source\":\"USER_INPUT\",\"confirmedByUser\":true}],"
				+ "\"scheduleMode\":\"USER_SELECTED\",\"executionMonths\":[" + executionMonths + "],"
				+ "\"allowedMonths\":[],\"locked\":false,\"runDurationMonths\":null}";
	}

	private static CardEffectSnapshot storedEffect() {
		return CardEffectSnapshot.builder().effectId("effect_1").name("ONE_TIME_EXPENSE").direction("OUT").effectType("ONE_TIME")
				.inputMode("DIRECT").valueType("AMOUNT").unit("AMOUNT").amount(1_000_000L).recurrence("NONE")
				.paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}")
				.startOffsetMonth(0).durationMonths(1).displayOrder(0).effectSource("USER").userConfirmed(true)
				.periodAnchor("EACH_EXECUTION").effectRole("DIRECT").enabled(true).valueDirection("INCREASE")
				.valueOperation("DELTA").scopeType("STORE").changeCause("COST_CHANGE").costLink("{\"driver\":\"FIXED\"}")
				.createdAt(NOW).build();
	}

	private static CardSnapshot card(String id, String status, Integer runDurationMonths) {
		return CardSnapshot.builder().cardId(id).kind("DECISION").actionType("MARKETING_CAMPAIGN").title("겨울 광고 집행")
				.status(status).source("USER_INPUT").locked(false).enabled(!"INACTIVE".equals(status)).userConfirmed(true)
				.scheduleMode("USER_SELECTED").creationMethod("DIRECT").runDurationMonths(runDurationMonths)
				.effects(List.of(storedEffect()))
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 10), "USER_SELECTED", true, NOW, null, 0, NOW)))
				.allowedMonths(List.of()).createdAt(NOW).updatedAt(NOW).build();
	}

	private static Snapshot snapshot(long version, CardSnapshot... cards) {
		Map<String, List<String>> missing = new LinkedHashMap<>();
		for (CardSnapshot c : cards) {
			missing.put(c.cardId(), c.runDurationMonths() == null ? List.of("runDurationMonths") : List.of());
		}
		return new Snapshot(version, List.of(cards), missing);
	}
}
