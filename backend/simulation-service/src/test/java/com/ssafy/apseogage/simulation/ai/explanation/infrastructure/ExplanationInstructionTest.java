package com.ssafy.apseogage.simulation.ai.explanation.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.explanation.application.ExplanationFacts;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationBasis;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationSafeContext;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultFacts;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 결과 설명 지시문 (Spec 2026-09-26-ai-answer-polish 3).
 *
 * <p>운영 LLM 이 "자금 부족 시작은 없음, 자금 부족 회복은 없음, 예비비 소진은 없음…" 을 썼다.
 * 지시문이 시점마다 "없음" 을 적어 준 그대로 옮긴 것이다. 여기서는 모델에게 가는 글을 본다 —
 * 문장 자체의 숫자·날짜는 검증기가 따로 본다({@code ResultExplanationServiceTest}).
 */
class ExplanationInstructionTest {

	private final ExplanationFacts facts = new ExplanationFacts();

	private static ResultFacts result(LocalDate gap, LocalDate gapRecovery,
			LocalDate breach, LocalDate breachRecovery) {
		return new ResultFacts(
				"res_01JAV8Q3M7XKPZ9WY2RTBCDEFG", false, "SAFE",
				24_287_552L, LocalDate.of(2026, 10, 12),
				0L, 19_287_552L, 30_000_000L,
				gap, gapRecovery, breach, breachRecovery,
				LocalDate.of(2026, 9, 1), null,
				new ExplanationBasis(18L, 7L, "sim-1.2.0",
						OffsetDateTime.of(2026, 9, 5, 9, 0, 0, 0, ZoneOffset.ofHours(9)), List.of()),
				List.of(), null);
	}

	private String instructionFor(ResultFacts r) {
		return AiServiceExplanationNarrator.instruction(new ExplanationSafeContext(
				r.riskVerdict(), facts.metrics(r), facts.timepoints(r), r.causes(), r.suggestion()));
	}

	@Test
	@DisplayName("부족·미달이 없으면 시점마다 '없음' 을 적지 않고 한 줄로 알린다")
	void calmResultIsOneLine() {
		String text = instructionFor(result(null, null, null, null));

		assertThat(text).doesNotContain(": 없음");
		assertThat(text).contains("가장 빠듯한 날(최저 잔액): 2026-10-12");
		assertThat(text).contains("계산 기간 내내 잔액이 모자라거나 최소 유지 잔액 아래로 내려가는 날이 없다");
		// 화면에 없는 말("예비비")을 모델에게 건네지 않는다.
		assertThat(text).doesNotContain("예비비");
	}

	@Test
	@DisplayName("부족이 있으면 시작·회복 날짜를 싣고, 회복이 없으면 그 사실을 알린다")
	void gapWithoutRecovery() {
		String text = instructionFor(result(
				LocalDate.of(2026, 11, 14), null, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 12, 3)));

		assertThat(text).contains("잔액이 모자라기 시작하는 날: 2026-11-14");
		assertThat(text).contains("최소 유지 잔액 아래로 내려가는 날: 2026-11-02");
		assertThat(text).contains("최소 유지 잔액을 되찾는 날: 2026-12-03");
		assertThat(text).contains("모자란 잔액은 계산 기간 안에 다시 채워지지 않는다");
		assertThat(text).doesNotContain("계산 기간 내내");
	}

	@Test
	@DisplayName("최소 유지 잔액만 깨지면 잔액 부족은 없다고 구분해 준다")
	void breachOnly() {
		String text = instructionFor(result(
				null, null, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 20)));

		assertThat(text).contains("잔액이 모자라는 날은 없다. 최소 유지 잔액 아래로만 내려간다");
		assertThat(text).doesNotContain("다시 채워지지 않는다");
	}

	@Test
	@DisplayName("말투·날짜 표기·나열 금지를 지시한다")
	void writingRules() {
		String text = instructionFor(result(null, null, null, null));

		assertThat(text).contains("~예요/~어요");
		assertThat(text).contains("날짜는 \"10월 12일\" 처럼");
		assertThat(text).contains("항목을 하나씩 나열하지 마라");
	}
}
