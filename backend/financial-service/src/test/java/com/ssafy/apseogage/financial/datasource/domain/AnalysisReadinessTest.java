package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link AnalysisReadiness} 경계 고정.
 *
 * <p>12/3개월 경계는 계약이 준 값이 아니라 <b>우리가 고른 값</b>이다 (OI-026).
 * 그래서 경계 바로 양쪽(2·3, 11·12)을 전부 고정한다 — 누가 부등호를 {@code >} 와
 * {@code >=} 사이에서 바꾸면 여기서 걸린다.
 */
class AnalysisReadinessTest {

	@ParameterizedTest(name = "{0}개월 → {1}")
	@CsvSource({
			// 경계 네 개 — 지시대로 전부 고정한다
			"2,  LOW",
			"3,  MEDIUM",
			"11, MEDIUM",
			"12, HIGH",
			// 경계 밖 확인용
			"0,  LOW",
			"36, HIGH",
	})
	@DisplayName("확보 개월 수가 신뢰 수준을 정한다")
	void confidenceBoundaries(long months, ConfidenceLevel expected) {
		AnalysisReadiness readiness = AnalysisReadiness.evaluate(months, true, List.of());
		assertThat(readiness.confidenceLevel()).isEqualTo(expected);
	}

	@Test
	@DisplayName("음수 개월은 0으로 본다 — 유도 버그가 HIGH 로 뒤집히지 않게")
	void negativeMonthsClampToZero() {
		assertThat(AnalysisReadiness.evaluate(-5, true, List.of()).confidenceLevel())
				.isEqualTo(ConfidenceLevel.LOW);
	}

	@Test
	@DisplayName("쓸 수 있는 계좌가 없으면 ready 는 false 다 — 현금 잔액 기준선이 없다")
	void notReadyWithoutUsableAccount() {
		AnalysisReadiness readiness = AnalysisReadiness.evaluate(36, false, List.of());

		assertThat(readiness.ready()).isFalse();
		// 개월 수가 아무리 많아도 계좌가 없다는 사실이 근거 문장에 드러나야 한다.
		assertThat(readiness.reason()).contains("계좌");
	}

	@Test
	@DisplayName("계좌가 있으면 ready 다")
	void readyWithUsableAccount() {
		assertThat(AnalysisReadiness.evaluate(1, true, List.of()).ready()).isTrue();
	}

	@Test
	@DisplayName("missing 은 null 을 받아도 빈 배열이다 — 계약이 필수 O 다")
	void missingIsNeverNull() {
		assertThat(AnalysisReadiness.evaluate(12, true, null).missing()).isEmpty();
	}

	@Test
	@DisplayName("missing 목록은 근거 문장에도 나온다")
	void missingAppearsInReason() {
		AnalysisReadiness readiness =
				AnalysisReadiness.evaluate(12, true, List.of("배달 정산 자료"));

		assertThat(readiness.missing()).containsExactly("배달 정산 자료");
		assertThat(readiness.reason()).contains("배달 정산 자료");
	}

	@Test
	@DisplayName("missing 은 불변이다")
	void missingIsImmutable() {
		AnalysisReadiness readiness =
				AnalysisReadiness.evaluate(12, true, new java.util.ArrayList<>(List.of("POS 자료")));

		assertThat(readiness.missing()).isUnmodifiable();
	}

	@ParameterizedTest(name = "{0}개월 근거 문장에 개월 수가 들어간다")
	@CsvSource({"2", "3", "11", "12"})
	@DisplayName("근거 문장은 확보 개월을 숫자로 밝힌다")
	void reasonStatesMonths(long months) {
		assertThat(AnalysisReadiness.evaluate(months, true, List.of()).reason())
				.contains(String.valueOf(months));
	}

	@Test
	@DisplayName("LOW 근거 문장은 단정하지 말라는 뜻을 담는다 (FR-TWIN-008)")
	void lowReasonWarnsAgainstCertainty() {
		assertThat(AnalysisReadiness.evaluate(2, true, List.of()).reason())
				.contains("3개월");
	}
}
