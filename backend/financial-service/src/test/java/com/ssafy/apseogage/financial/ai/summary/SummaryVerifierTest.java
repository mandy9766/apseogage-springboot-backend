package com.ssafy.apseogage.financial.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.financial.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.financial.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.financial.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 교차검증 — <b>이 프로젝트에서 AI 를 신뢰하지 않는 지점이다</b> (FR-AI-010).
 *
 * <p>금융 서비스에서 AI 가 틀린 숫자를 말하는 것은 아무 말도 하지 않는 것보다 나쁘다.
 * 사용자는 요약을 읽고 판단을 내린다.
 *
 * <p>Docker 가 필요하지 않다.
 */
class SummaryVerifierTest {

	private static final LocalDate FROM = LocalDate.of(2026, 8, 1);
	private static final LocalDate TO = LocalDate.of(2026, 8, 31);

	private final SummaryVerifier verifier = new SummaryVerifier(new FigureExtractor());

	/** 실제 Twin 값에 가까운 확정 수치. */
	private static final List<SummaryMetric> METRICS = List.of(
			SummaryMetric.money("NET_CASH_FLOW", "순현금흐름", 1_240_000L, FROM, TO),
			SummaryMetric.money("SALES", "매출", 32_400_000L, FROM, TO),
			SummaryMetric.money("MATERIAL_COST", "재료비", 8_262_000L, FROM, TO),
			SummaryMetric.money("CURRENT_CASH_BALANCE", "현재 현금 잔액", 8_700_000L, FROM, TO),
			SummaryMetric.percent("MATERIAL_COST_RATIO", "재료비 비중", 25.5, FROM, TO),
			SummaryMetric.count("UNCLASSIFIED_TRANSACTION_COUNT", "미분류 거래", 3L, FROM, TO));

	private static GeneratedSummary summary(String... sentences) {
		return new GeneratedSummary(sentences[0],
				List.of(sentences).subList(1, sentences.length), List.of());
	}

	@Nested
	@DisplayName("통과")
	class Passing {

		@Test
		@DisplayName("모든 숫자가 확정 수치와 일치하면 통과한다")
		void allMatch() {
			VerificationResult r = verifier.verify(summary(
					"8월은 순현금흐름이 1,240,000원 늘었습니다.",
					"매출은 32,400,000원입니다.",
					"재료비 비중이 25.5%입니다."), METRICS);

			assertThat(r.passed()).isTrue();
			assertThat(r.mismatchCount()).isZero();
			// 숫자 3개 + "8월" 1개. 달도 검사 대상이다 — 확정 수치의 기간(2026-08)을
			// 가리키므로 근거가 있고, 그래서 통과한다.
			assertThat(r.checkedFigures()).isEqualTo(4);
		}

		@ParameterizedTest
		@DisplayName("같은 값의 다른 표기도 통과한다 (Spec 설계 4)")
		@ValueSource(strings = {
				"순현금흐름은 1,240,000원입니다.",
				"순현금흐름은 1240000원입니다.",
				"순현금흐름은 124만원입니다.",
				"순현금흐름은 +1,240,000원입니다.",
		})
		void tolerantToNotation(String sentence) {
			assertThat(verifier.verify(summary(sentence), METRICS).passed()).isTrue();
		}

		@Test
		@DisplayName("같은 값을 두 번 말해도 통과하고 두 번 센다")
		void duplicatesCounted() {
			VerificationResult r = verifier.verify(summary(
					"순현금흐름 1,240,000원.", "즉 1,240,000원이 늘었습니다."), METRICS);

			assertThat(r.passed()).isTrue();
			assertThat(r.checkedFigures()).isEqualTo(2);
		}

		@Test
		@DisplayName("한계 문구의 숫자도 검증 대상이고 일치하면 통과한다")
		void limitationsVerified() {
			GeneratedSummary s = new GeneratedSummary(
					"순현금흐름이 1,240,000원 늘었습니다.",
					List.of(),
					List.of("미분류 거래 3건은 요약에 반영되지 않았습니다."));

			VerificationResult r = verifier.verify(s, METRICS);

			assertThat(r.passed()).isTrue();
			assertThat(r.checkedFigures()).isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("폐기 — 값이 다르면 관용하지 않는다")
	class Discarding {

		@Test
		@DisplayName("금액 하나가 다르면 폐기한다")
		void wrongAmount() {
			// 1,240,000 이 아니라 1,250,000 이라고 썼다.
			VerificationResult r = verifier.verify(
					summary("순현금흐름이 1,250,000원 늘었습니다."), METRICS);

			assertThat(r.passed()).isFalse();
			assertThat(r.mismatchCount()).isEqualTo(1);
		}

		@Test
		@DisplayName("1원만 달라도 폐기한다 (금액에 관용 범위가 없다)")
		void offByOne() {
			assertThat(verifier.verify(
					summary("순현금흐름이 1,240,001원 늘었습니다."), METRICS).passed()).isFalse();
		}

		@Test
		@DisplayName("비율이 0.1%p 달라도 폐기한다")
		void wrongRatio() {
			assertThat(verifier.verify(
					summary("재료비 비중이 25.6%입니다."), METRICS).passed()).isFalse();
		}

		@Test
		@DisplayName("반올림 표기를 받아들이지 않는다 (Spec 설계 4)")
		void refusesRoundedNotation() {
			// 재료비는 8,262,000 이다. "826만원" 은 8,260,000 이므로 다른 값이다.
			// 받아들이면 사용자가 본 숫자와 실제 값이 달라진다.
			assertThat(verifier.verify(
					summary("재료비는 826만원입니다."), METRICS).passed()).isFalse();
		}

		@Test
		@DisplayName("문장 여러 개 중 하나만 틀려도 전체를 폐기한다 (부분 수정 없음)")
		void allOrNothing() {
			VerificationResult r = verifier.verify(summary(
					"순현금흐름이 1,240,000원 늘었습니다.",
					"매출은 32,400,000원입니다.",
					"재료비 비중이 99.9%입니다."), METRICS);

			assertThat(r.passed()).isFalse();
			assertThat(r.mismatchCount()).isEqualTo(1);
			assertThat(r.checkedFigures()).isEqualTo(3);
		}

		@Test
		@DisplayName("확정 수치에 없는 단위를 쓰면 폐기한다")
		void unknownUnit() {
			// 일수 지표가 METRICS 에 없다.
			assertThat(verifier.verify(
					summary("데이터는 45일분입니다."), METRICS).passed()).isFalse();
		}
	}

	@Nested
	@DisplayName("예측값은 자동으로 걸러진다 (Spec E2)")
	class Forecast {

		@Test
		@DisplayName("예측 숫자는 확정 수치에 없으므로 폐기된다")
		void forecastDiscarded() {
			VerificationResult r = verifier.verify(summary(
					"순현금흐름이 1,240,000원 늘었습니다.",
					"다음 달 예상 매출은 35,000,000원입니다."), METRICS);

			assertThat(r.passed()).isFalse();
			assertThat(r.mismatchCount()).isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("근거 숫자가 없는 문장도 폐기한다 (Spec 설계 2)")
	class NoFigures {

		@Test
		@DisplayName("숫자가 하나도 없으면 폐기한다")
		void zeroFiguresDiscarded() {
			VerificationResult r = verifier.verify(
					summary("이번 달은 전반적으로 어려운 달이었습니다."), METRICS);

			assertThat(r.checkedFigures()).isZero();
			assertThat(r.mismatchCount()).isZero();
			// 불일치가 0이지만 통과가 아니다 — 검증할 수 없는 문장은 보증할 수 없다.
			assertThat(r.passed()).isFalse();
		}
	}

	@Nested
	@DisplayName("진단 정보에 값을 담지 않는다 (Spec 설계 7)")
	class Logging {

		@Test
		@DisplayName("어긋난 지표 코드는 남고 값은 남지 않는다")
		void codesOnly() {
			VerificationResult r = verifier.verify(
					summary("순현금흐름이 9,999,999원 늘었습니다."), METRICS);

			assertThat(r.mismatchedCodes()).isNotEmpty();
			// 코드만 담긴다. 값이 담기면 로그가 곧 AI 출력 기록이 된다.
			assertThat(r.mismatchedCodes()).allSatisfy(code ->
					assertThat(code).matches("[A-Z_]+"));
			assertThat(r.mismatchedCodes().toString()).doesNotContain("9999999", "9,999,999");
		}
	}
}
