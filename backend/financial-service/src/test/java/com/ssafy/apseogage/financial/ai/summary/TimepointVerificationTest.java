package com.ssafy.apseogage.financial.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.financial.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.financial.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.financial.ai.summary.domain.ExtractedDate;
import com.ssafy.apseogage.financial.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryTimepoint;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 시점 검증 — 챗봇에서 가장 흔한 질문이 <b>"언제 부족해져요?"</b> 다.
 *
 * <p>AI 가 시점을 틀리게 말해도 잡지 못하면 사용자가 그 날짜를 믿고 자금을 준비한다.
 * 금액을 틀리는 것과 같은 무게의 피해다 (`FR-AI-010`).
 *
 * <p><b>오탐도 같이 본다.</b> "9월 10일" 의 {@code 10일} 이 일수로 잡히면 정상 답변이
 * 폐기되고, 그게 반복되면 이 기능 자체가 쓸모없어진다.
 */
class TimepointVerificationTest {

	private static final LocalDate FROM = LocalDate.of(2026, 9, 1);
	private static final LocalDate TO = LocalDate.of(2026, 9, 30);

	private final FigureExtractor extractor = new FigureExtractor();
	private final SummaryVerifier verifier = new SummaryVerifier(extractor);

	/** 확정 시점: 2026-09-10 에 자금 부족이 시작된다. */
	private static final List<SummaryTimepoint> TIMEPOINTS = List.of(
			new SummaryTimepoint("FIRST_CASH_GAP_AT", "첫 자금 부족 시점",
					LocalDate.of(2026, 9, 10)));

	private static final List<SummaryMetric> METRICS = List.of(
			SummaryMetric.money("MAXIMUM_SHORTFALL", "최대 부족액", 500_000L, FROM, TO),
			SummaryMetric.days("DATA_COVERAGE_DAYS", "데이터 보유 일수", 45L, FROM, TO));

	private static GeneratedSummary say(String... sentences) {
		return new GeneratedSummary(sentences[0],
				List.of(sentences).subList(1, sentences.length), List.of());
	}

	@Nested
	@DisplayName("날짜 추출 — 일수와 구분한다")
	class Extraction {

		@ParameterizedTest
		@DisplayName("세 표기를 모두 읽는다")
		@ValueSource(strings = {
				"2026-09-10에 자금이 부족해집니다.",
				"2026년 9월 10일에 자금이 부족해집니다.",
				"9월 10일에 자금이 부족해집니다.",
		})
		void readsAllForms(String sentence) {
			List<ExtractedDate> dates = extractor.extractDates(List.of(sentence));

			assertThat(dates).hasSize(1);
			assertThat(dates.get(0).month()).isEqualTo(9);
			assertThat(dates.get(0).day()).isEqualTo(10);
		}

		@Test
		@DisplayName("날짜의 일(日)을 일수로 세지 않는다 — 오탐의 주된 원인")
		void doesNotCountDateAsDays() {
			// "9월 10일" 의 10일이 DAYS 로 잡히면 확정 수치에 없어서 폐기된다.
			assertThat(extractor.extract(List.of("9월 10일에 부족해집니다.")))
					.isEmpty();
		}

		@Test
		@DisplayName("진짜 일수는 여전히 센다")
		void stillCountsRealDays() {
			assertThat(extractor.extract(List.of("데이터는 45일분입니다.")))
					.hasSize(1);
		}

		@Test
		@DisplayName("날짜와 일수가 한 문장에 있어도 구분한다")
		void separatesBoth() {
			List<String> s = List.of("데이터 45일분 기준으로 9월 10일에 부족해집니다.");

			assertThat(extractor.extract(s)).hasSize(1);
			assertThat(extractor.extractDates(s)).hasSize(1);
		}

		@Test
		@DisplayName("날짜가 아닌 표기는 담지 않는다")
		void ignoresNonDates() {
			// 13월 40일은 애초에 날짜가 아니다. 예외를 던지면 검증 자체가 실패한다.
			assertThat(extractor.extractDates(List.of("13월 40일"))).isEmpty();
		}
	}

	@Nested
	@DisplayName("통과")
	class Passing {

		@ParameterizedTest
		@DisplayName("확정 시점과 같은 날이면 통과한다")
		@ValueSource(strings = {
				"9월 10일에 자금이 부족해집니다.",
				"2026-09-10에 자금이 부족해집니다.",
				"2026년 9월 10일에 자금이 부족해집니다.",
		})
		void matchingDatePasses(String sentence) {
			VerificationResult r = verifier.verify(say(sentence), METRICS, TIMEPOINTS);

			assertThat(r.passed()).isTrue();
			assertThat(r.checkedFigures()).isEqualTo(1);
		}

		@Test
		@DisplayName("연도를 안 쓴 표기도 통과한다 — 요구하면 자연스러운 한국어가 다 폐기된다")
		void yearOptional() {
			assertThat(verifier.verify(say("9월 10일입니다."), METRICS, TIMEPOINTS).passed())
					.isTrue();
		}

		@Test
		@DisplayName("숫자와 날짜를 함께 검증한다")
		void bothVerified() {
			VerificationResult r = verifier.verify(
					say("9월 10일에 최대 500,000원이 부족해집니다."), METRICS, TIMEPOINTS);

			assertThat(r.passed()).isTrue();
			// 금액 1 + 날짜 1
			assertThat(r.checkedFigures()).isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("폐기 — 시점을 틀리면 잡는다")
	class Discarding {

		@Test
		@DisplayName("다른 날을 말하면 폐기한다")
		void wrongDay() {
			VerificationResult r = verifier.verify(
					say("9월 20일에 자금이 부족해집니다."), METRICS, TIMEPOINTS);

			assertThat(r.passed()).isFalse();
			assertThat(r.mismatchCount()).isEqualTo(1);
		}

		@Test
		@DisplayName("다른 달을 말하면 폐기한다")
		void wrongMonth() {
			assertThat(verifier.verify(
					say("10월 10일에 부족해집니다."), METRICS, TIMEPOINTS).passed()).isFalse();
		}

		@Test
		@DisplayName("연도를 명시하고 틀리면 폐기한다")
		void wrongYear() {
			assertThat(verifier.verify(
					say("2025년 9월 10일에 부족해집니다."), METRICS, TIMEPOINTS).passed()).isFalse();
		}

		@Test
		@DisplayName("확정 시점이 없는데 날짜를 말하면 폐기한다")
		void noTimepointsAtAll() {
			VerificationResult r = verifier.verify(
					say("9월 10일에 부족해집니다."), METRICS, List.of());

			assertThat(r.passed()).isFalse();
			assertThat(r.mismatchCount()).isEqualTo(1);
		}

		@Test
		@DisplayName("시점이 null(해당 없음)인데 날짜를 말하면 폐기한다")
		void nullTimepointMentioned() {
			// firstCashGapAt 가 null 이면 자금 부족이 발생하지 않는다 (FR-SIM-009).
			// 그런데 AI 가 날짜를 말했다 — 없는 일을 말한 것이다.
			List<SummaryTimepoint> none = List.of(
					new SummaryTimepoint("FIRST_CASH_GAP_AT", "첫 자금 부족 시점", null));

			assertThat(verifier.verify(say("9월 10일에 부족해집니다."), METRICS, none).passed())
					.isFalse();
		}

		@Test
		@DisplayName("숫자는 맞고 날짜만 틀려도 전체를 폐기한다")
		void allOrNothing() {
			VerificationResult r = verifier.verify(
					say("9월 20일에 최대 500,000원이 부족해집니다."), METRICS, TIMEPOINTS);

			assertThat(r.passed()).isFalse();
			assertThat(r.mismatchCount()).isEqualTo(1);
			assertThat(r.checkedFigures()).isEqualTo(2);
		}

		@Test
		@DisplayName("어긋난 시점 코드는 남고 날짜 값은 남지 않는다")
		void codesOnly() {
			VerificationResult r = verifier.verify(
					say("9월 20일에 부족해집니다."), METRICS, TIMEPOINTS);

			assertThat(r.mismatchedCodes()).contains("FIRST_CASH_GAP_AT");
			assertThat(r.mismatchedCodes().toString())
					.doesNotContain("9월", "20", "2026");
		}
	}

	/**
	 * 달까지만 말한 언급 ({@code S15P21A308-457}).
	 *
	 * <p>이것을 검사하지 않던 시절, <b>"2027년 3월에 예비비가 바닥납니다"</b> 는
	 * 대조도 폐기도 되지 않고 그대로 통과했다 — 같은 거짓말을 일까지 붙여 말하면
	 * 잡혔는데 달만 말하면 안 잡혔다. 모델 입장에서는 <b>아무 달이나 말해도</b>
	 * 되는 구멍이었다.
	 *
	 * <p>다만 달은 세 가지로 쓰인다. 시점 주장 · 지표 기간 라벨("8월 매출") ·
	 * 서버가 인용하라고 준 문구 안의 달. 뒤 둘까지 폐기하면 정상 문장이 대량으로
	 * 사라진다 — 그래서 셋을 갈라 본다.
	 */
	@Nested
	@DisplayName("달만 말한 언급")
	class MonthPrecision {

		/** 확정 시점(2026-09-10)과 지표 기간(2026-09) 둘 다에서 먼 달이다. */
		private static final List<SummaryMetric> FAR = List.of(
				SummaryMetric.money("MAXIMUM_SHORTFALL", "최대 부족액", 500_000L,
						LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30)));

		@Test
		@DisplayName("확정 시점에도 지표 기간에도 없는 달은 폐기한다 — 이 구멍이 457이다")
		void inventedMonthDiscarded() {
			VerificationResult r = verifier.verify(
					say("2027년 3월에 예비비가 바닥납니다."), FAR, TIMEPOINTS, List.of());

			assertThat(r.checkedFigures()).isEqualTo(1);
			assertThat(r.mismatchCount()).isEqualTo(1);
			assertThat(r.passed()).isFalse();
		}

		@Test
		@DisplayName("2026-12 처럼 쓴 달도 검사한다")
		void isoMonthChecked() {
			assertThat(verifier.verify(
					say("2027-03 에 바닥납니다."), FAR, TIMEPOINTS, List.of()).passed())
					.isFalse();
		}

		@Test
		@DisplayName("확정 시점과 같은 달이면 통과한다 — 일까지 요구하지 않는다")
		void sameMonthPasses() {
			VerificationResult r = verifier.verify(
					say("9월에 자금이 부족해집니다."), FAR, TIMEPOINTS, List.of());

			assertThat(r.checkedFigures()).isEqualTo(1);
			assertThat(r.passed()).isTrue();
		}

		@Test
		@DisplayName("지표 기간을 가리키는 달은 통과한다 — \"9월 매출\" 은 주장이 아니라 라벨이다")
		void metricPeriodLabelPasses() {
			assertThat(verifier.verify(
					say("9월 최대 부족액은 500,000원입니다."), FAR, TIMEPOINTS, List.of())
					.passed()).isTrue();
		}

		@Test
		@DisplayName("인용하라고 준 문구 안의 달은 통과한다 (BR-013)")
		void quotedMonthPasses() {
			// Engine 이 저장한 개선안 문구다. 모델은 그대로 옮기라는 지시를 따랐을 뿐인데
			// 확정 시점하고만 대조하면 지시를 지킨 문장이 폐기된다.
			List<String> quoted = List.of("장비 구매 실행을 2027-03 로 이동");

			assertThat(verifier.verify(
					say("장비 구매 실행을 2027-03 로 옮기면 여유가 생깁니다."),
					FAR, TIMEPOINTS, quoted).passed()).isTrue();
		}

		@Test
		@DisplayName("인용문에 없는 달까지 덤으로 통과시키지는 않는다")
		void quotedDoesNotWhitelistOtherMonths() {
			List<String> quoted = List.of("장비 구매 실행을 2027-03 로 이동");

			assertThat(verifier.verify(
					say("2027년 5월에 바닥납니다."), FAR, TIMEPOINTS, quoted).passed())
					.isFalse();
		}

		@Test
		@DisplayName("온전한 날짜의 앞부분을 달로 잘라 세지 않는다")
		void fullDateNotDoubleCounted() {
			VerificationResult r = verifier.verify(
					say("2026년 9월 10일에 부족해집니다."), FAR, TIMEPOINTS, List.of());

			assertThat(r.checkedFigures()).isEqualTo(1);
			assertThat(r.passed()).isTrue();
		}
	}

	@Nested
	@DisplayName("기존 동작을 깨지 않는다")
	class BackwardCompatible {

		@Test
		@DisplayName("시점을 넘기지 않는 호출은 그대로 동작한다")
		void twoArgOverload() {
			VerificationResult r = verifier.verify(
					say("최대 500,000원이 부족합니다."), METRICS);

			assertThat(r.passed()).isTrue();
		}

		@Test
		@DisplayName("날짜가 없는 문장은 시점 검증에 영향받지 않는다")
		void noDatesNoEffect() {
			VerificationResult r = verifier.verify(
					say("최대 500,000원이 부족합니다."), METRICS, TIMEPOINTS);

			assertThat(r.passed()).isTrue();
			assertThat(r.checkedFigures()).isEqualTo(1);
		}
	}
}
