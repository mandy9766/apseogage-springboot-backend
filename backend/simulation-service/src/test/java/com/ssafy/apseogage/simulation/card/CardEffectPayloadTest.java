package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.presentation.CardEffectPayload;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 공개 효과 어휘 ↔ 저장 어휘 매핑표(Spec 결정 ⑥)를 양방향으로 고정한다.
 *
 * <p>표를 바꾸면 이 테스트가 먼저 깨진다. 변환 지점이 하나라는 것 — 같은 입력이 한쪽에서만 통과하는
 * 일이 없다는 것 — 은 라운드트립이 증명한다.
 */
class CardEffectPayloadTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	static Stream<Arguments> vocabulary() {
		return Stream.of(
				Arguments.of("ONE_TIME_EXPENSE", "ONE_TIME", "OUT"),
				Arguments.of("ONE_TIME_INCOME", "ONE_TIME", "IN"),
				Arguments.of("RECURRING_EXPENSE", "RECURRING", "OUT"),
				Arguments.of("RECURRING_INCOME", "RECURRING", "IN"),
				Arguments.of("REVENUE_RATE_CHANGE", "SALES_RATE", "IN"),
				Arguments.of("EXPENSE_RATE_CHANGE", "COST_RATE", "OUT"));
	}

	@ParameterizedTest(name = "[{index}] {0} ↔ {1}/{2}")
	@MethodSource("vocabulary")
	@DisplayName("공개 effectType 은 저장 effectType+direction 으로 가고, 되돌리면 같은 공개 값이다")
	void effectTypeRoundTrips(String publicType, String storedType, String storedDirection) {
		boolean rate = publicType.endsWith("RATE_CHANGE");
		boolean recurring = publicType.startsWith("RECURRING");
		CardEffectPayload in = payload(publicType, rate ? "RATE" : "KRW", rate ? "0.1" : "1000000",
				recurring ? "MONTHLY" : "NONE");

		CardEffectSnapshot stored = toDomain(in, 3);

		assertThat(stored.effectType()).isEqualTo(storedType);
		assertThat(stored.direction()).isEqualTo(storedDirection);
		assertThat(stored.valueDirection()).isEqualTo("INCREASE");
		assertThat(stored.name()).isEqualTo(publicType);
		assertThat(stored.displayOrder()).isEqualTo(3);
		assertThat(stored.effectSource()).isEqualTo("USER");
		assertThat(stored.userConfirmed()).isTrue();

		CardEffectPayload out = from(stored);
		assertThat(out.effectType()).isEqualTo(publicType);
		assertThat(out.direction()).isEqualTo("INCREASE");
		assertThat(out.source()).isEqualTo("USER_INPUT");
		assertThat(out.confirmedByUser()).isTrue();
	}

	@Test
	@DisplayName("KRW 는 unit=AMOUNT·valueType=AMOUNT·amount 로, RATE 는 unit=RATE·valueType=RATE·rate 로 간다")
	void unitsSplitIntoAmountOrRate() {
		CardEffectSnapshot krw = toDomain(payload("ONE_TIME_EXPENSE", "KRW", "1000000", "NONE"), 0);
		assertThat(krw.unit()).isEqualTo("AMOUNT");
		assertThat(krw.valueType()).isEqualTo("AMOUNT");
		assertThat(krw.amount()).isEqualTo(1_000_000L);
		assertThat(krw.rate()).isNull();
		assertThat(from(krw).valueUnit()).isEqualTo("KRW");
		assertThat(from(krw).value()).isEqualByComparingTo("1000000");

		CardEffectSnapshot rate = toDomain(payload("EXPENSE_RATE_CHANGE", "RATE", "0.10", "NONE"), 0);
		assertThat(rate.unit()).isEqualTo("RATE");
		assertThat(rate.valueType()).isEqualTo("RATE");
		assertThat(rate.rate()).isEqualByComparingTo("0.10");
		assertThat(rate.amount()).isNull();
		assertThat(from(rate).valueUnit()).isEqualTo("RATE");
		assertThat(from(rate).value()).isEqualByComparingTo("0.10");
	}

	@Test
	@DisplayName("금액은 원 단위 정수만 받는다 — 소수는 형식 오류(400)다")
	void amountMustBeIntegral() {
		assertThatThrownBy(() -> toDomain(payload("ONE_TIME_EXPENSE", "KRW", "1000000.5", "NONE"), 0))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("SETTLEMENT_DELAY 와 낯선 effectType, DAY 단위는 저장 어휘가 없어 400 이다 — MVP 제외")
	void unmappableVocabularyIsRejected() {
		for (var bad : new String[][] {{"SETTLEMENT_DELAY", "DAY"}, {"UNKNOWN", "KRW"}, {"ONE_TIME_EXPENSE", "DAY"}}) {
			assertThatThrownBy(() -> toDomain(payload(bad[0], bad[1], "3", "NONE"), 0))
					.as(bad[0] + "/" + bad[1])
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}
	}

	@Test
	@DisplayName("RANGE 입력은 minimum/maximum 으로 가고 amount·rate 는 비운다")
	void rangeInputMapsToBounds() {
		CardEffectPayload in = new CardEffectPayload(null, "DIRECT", "ONE_TIME_EXPENSE", true, "RANGE",
				null, "KRW", new BigDecimal("100000"), new BigDecimal("300000"),
				"INCREASE", "DELTA", null, new CardEffectPayload.ScopePayload("STORE", null), "COST_CHANGE", null,
				"EACH_EXECUTION", 0, 1, "NONE", null, "USER_INPUT", true);
		CardEffectSnapshot stored = toDomain(in, 0);
		assertThat(stored.valueType()).isEqualTo("RANGE");
		assertThat(stored.minimumValue()).isEqualByComparingTo("100000");
		assertThat(stored.maximumValue()).isEqualByComparingTo("300000");
		assertThat(stored.amount()).isNull();
		assertThat(stored.rate()).isNull();
		CardEffectPayload out = from(stored);
		assertThat(out.rangeMin()).isEqualByComparingTo("100000");
		assertThat(out.rangeMax()).isEqualByComparingTo("300000");
		assertThat(out.value()).isNull();
	}

	@Test
	@DisplayName("paymentTerms·costLink 는 JSON 문자열로 저장되고 객체로 되돌아온다 — 내용은 건드리지 않는다")
	void nestedObjectsArePassedThroughAsJson() {
		JsonNode terms = JSON.readTree("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}");
		JsonNode link = JSON.readTree("{\"driver\":\"FIXED\"}");
		CardEffectPayload in = new CardEffectPayload(null, "DIRECT", "ONE_TIME_EXPENSE", true, "DIRECT",
				new BigDecimal("1000000"), "KRW", null, null,
				"INCREASE", "DELTA", null, new CardEffectPayload.ScopePayload("STORE", null), "COST_CHANGE", link,
				"EACH_EXECUTION", 0, 1, "NONE", terms, "USER_INPUT", true);

		CardEffectSnapshot stored = toDomain(in, 0);
		assertThat(JSON.readTree(stored.paymentTerms())).isEqualTo(terms);
		assertThat(JSON.readTree(stored.costLink())).isEqualTo(link);
		assertThat(stored.scopeType()).isEqualTo("STORE");
		assertThat(stored.scopeReferenceKey()).isNull();

		CardEffectPayload out = from(stored);
		assertThat(out.paymentTerms()).isEqualTo(terms);
		assertThat(out.costLink()).isEqualTo(link);
		assertThat(out.scope().type()).isEqualTo("STORE");
	}

	@Test
	@DisplayName("recurrence 가 비면 반복 아닌 유형은 NONE 으로 채우고, 반복 유형은 비워 둔다(저장 계층이 400)")
	void recurrenceDefaultsOnlyForNonRecurring() {
		assertThat(toDomain(payload("ONE_TIME_EXPENSE", "KRW", "1000", null), 0).recurrence()).isEqualTo("NONE");
		assertThat(toDomain(payload("RECURRING_EXPENSE", "KRW", "1000", null), 0).recurrence()).isNull();
	}

	@Test
	@DisplayName("읽기는 구형 행의 낯선 저장 값을 그대로 내보내고 던지지 않는다")
	void readingLegacyValuesNeverThrows() {
		CardEffectSnapshot legacy = CardEffectSnapshot.builder().name("old").direction("OUT").effectType("LEGACY_TYPE")
				.inputMode("DIRECT").valueType("AMOUNT").unit("AMOUNT").amount(1L).recurrence("NONE")
				.displayOrder(0).effectSource("IMPORT").userConfirmed(false).paymentTerms("not json").build();
		CardEffectPayload out = from(legacy);
		assertThat(out.effectType()).isEqualTo("LEGACY_TYPE");
		assertThat(out.source()).isEqualTo("IMPORT");
		assertThat(out.paymentTerms()).isNull();
	}

	// ── 어댑터의 패키지 전용 메서드에 닿기 위한 얇은 우회 — 테스트 패키지가 다르다 ──

	private static CardEffectSnapshot toDomain(CardEffectPayload payload, int order) {
		return Adapter.toDomain(payload, order);
	}

	private static CardEffectPayload from(CardEffectSnapshot stored) {
		return Adapter.from(stored);
	}

	private static CardEffectPayload payload(String effectType, String unit, String value, String recurrence) {
		boolean rate = "RATE".equals(unit);
		return new CardEffectPayload(null, rate ? "BUTTERFLY" : "DIRECT", effectType, true, "DIRECT",
				new BigDecimal(value), unit, null, null,
				"INCREASE", "DELTA", rate ? "BASELINE_OPERATING_EXPENSE" : null,
				new CardEffectPayload.ScopePayload("STORE", null), "COST_CHANGE", null,
				rate ? "FIRST_EXECUTION" : "EACH_EXECUTION", 0, 1, recurrence, null, "USER_INPUT", true);
	}
}
