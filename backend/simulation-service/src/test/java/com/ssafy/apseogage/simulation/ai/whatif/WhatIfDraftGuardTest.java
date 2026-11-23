package com.ssafy.apseogage.simulation.ai.whatif;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfDraftGuard;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * AI 가 옮긴 카드 초안에서 사장님이 말한 값만 남는다 (FR-SIM-014, FR-AI-002).
 *
 * <p>여기가 뚫리면 "알바 한 명이면 보통 150만원" 같은 AI 추정치가 Engine 입력이 된다.
 */
class WhatIfDraftGuardTest {

	private static final YearMonth TODAY = YearMonth.of(2026, 9);

	private final WhatIfDraftGuard guard = new WhatIfDraftGuard(new FigureExtractor());

	private Map<String, String> screen(Map<String, String> params, String... utterances) {
		return guard.screen(params, List.of(utterances), TODAY);
	}

	private static Map<String, String> params(String... pairs) {
		Map<String, String> out = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) {
			out.put(pairs[i], pairs[i + 1]);
		}
		return out;
	}

	@Test
	@DisplayName("말하지 않은 금액은 지운다 — AI 가 채운 추정 금액으로 계산하지 않는다")
	void dropsAmountTheOwnerNeverSaid() {
		Map<String, String> out = screen(
				params("presetId", "hire-part-timer", "amount", "1500000", "startMonth", "2026-12"),
				"12월에 알바 한 명 더 뽑으면?");

		assertThat(out).doesNotContainKey("amount");
		assertThat(out).containsEntry("startMonth", "2026-12").containsEntry("presetId", "hire-part-timer");
	}

	@ParameterizedTest(name = "{0} → {1}")
	@CsvSource(delimiter = '|', value = {
			"월 120만원이면?|1200000",
			"월 120만 원이면?|1200000",
			"한 달 120만이면?|1200000",
			"1,200,000원이면|1200000",
			"1억 2천만원짜리 인테리어|120000000",
			"1억2000만 들면|120000000",
			"1000만원짜리 공사|10000000"})
	@DisplayName("말한 금액은 표기가 달라도 같은 값이면 남긴다")
	void keepsAmountInAnyNotation(String utterance, long won) {
		assertThat(screen(params("amount", Long.toString(won)), utterance))
				.containsEntry("amount", Long.toString(won));
	}

	@Test
	@DisplayName("한글 숫자(천만원)는 읽지 않는다 — 잘못 읽을 바에는 되묻는다")
	void doesNotReadKoreanNumerals() {
		assertThat(screen(params("amount", "10000000"), "천만원 정도 들면?")).doesNotContainKey("amount");
	}

	@Test
	@DisplayName("앞에 숫자가 더 붙은 금액은 같은 값이 아니다 — 1120만원 안의 120만을 찾지 않는다")
	void doesNotMatchInsideALargerNumber() {
		assertThat(screen(params("amount", "1200000"), "월 1120만원이면?")).doesNotContainKey("amount");
	}

	@Test
	@DisplayName("앞선 질문에서 말한 값도 사장님 말이다")
	void acceptsValuesFromEarlierQuestions() {
		Map<String, String> out = screen(
				params("presetId", "hire-part-timer", "amount", "1200000", "startMonth", "2026-12"),
				"월 120만원이면?", "12월에 알바 한 명 더 뽑으면?");

		assertThat(out).containsEntry("amount", "1200000").containsEntry("startMonth", "2026-12");
	}

	@ParameterizedTest(name = "{0} / {1} → {2}")
	@CsvSource(delimiter = '|', value = {
			"12월에 알바 뽑으면?|2026-12|true",
			"2026년 12월에 알바 뽑으면?|2026-12|true",
			"2027년 12월에 알바 뽑으면?|2026-12|false",
			"다음 달부터 알바 뽑으면?|2026-10|true",
			"다음달부터 알바 뽑으면?|2026-11|false",
			"이번 달에 커피머신 사면?|2026-09|true",
			"알바 뽑으면?|2026-10|false",
			"3개월만 알바 쓰면?|2026-03|false"})
	@DisplayName("시작 달은 사장님이 말한 달이나 '이번 달·다음 달' 일 때만 남긴다")
	void keepsOnlySaidStartMonth(String utterance, String month, boolean kept) {
		Map<String, String> out = screen(params("startMonth", month), utterance);

		assertThat(out.containsKey("startMonth")).isEqualTo(kept);
	}

	@Test
	@DisplayName("말하지 않은 기간은 지운다 — 12개월 범위 끝까지로 계산하고 그 가정을 밝힌다")
	void dropsUnsaidDuration() {
		assertThat(screen(params("durationMonths", "6"), "12월에 알바 뽑으면?")).doesNotContainKey("durationMonths");
		assertThat(screen(params("durationMonths", "6개월"), "12월부터 6개월만 알바 쓰면?"))
				.containsEntry("durationMonths", "6");
		assertThat(screen(params("durationMonths", "12"), "1년 동안 광고하면?")).containsEntry("durationMonths", "12");
	}

	@Test
	@DisplayName("빈 값과 선언되지 않은 이름은 지운다 — 남기면 질문 전체가 400 이 된다")
	void dropsBlankAndUnknownParameters() {
		Map<String, String> out = screen(
				params("presetId", "hire-part-timer", "title", "  ", "storeId", "99", "guess", "x"),
				"알바 뽑으면?");

		assertThat(out).containsOnlyKeys("presetId");
	}
}
