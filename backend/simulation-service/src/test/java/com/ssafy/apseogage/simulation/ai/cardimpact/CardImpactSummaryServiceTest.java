package com.ssafy.apseogage.simulation.ai.cardimpact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactMetricAssembler;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactNarrator;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactSummaryService;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardPeriodGuard;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardRateUnitGuard;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactSummary;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 카드 영향 요약 조립·판정.
 *
 * <p><b>확인하려는 것은 두 가지다.</b> 하나, AI 가 무엇을 하든 카드 편집 경로가 살아
 * 있는가 ({@code FR-AI-013}). 둘, 입력에 없는 숫자를 말한 문장이 통과하지 못하는가
 * ({@code FR-SCN-022}).
 *
 * <p>생성기는 가짜다. 실제 검증기({@code SummaryVerifier}·{@code SafetyPolicyGuard})는
 * 진짜를 쓴다 — 판정이 이 서비스의 존재 이유라 mock 으로 대체하면 아무것도 확인하지 못한다.
 */
class CardImpactSummaryServiceTest {

	@Test
	void decimalSuffixMismatchDiscardsCardNarrative() {
		var direct = new CardEffectInput("DIRECT", "ONE_TIME_EXPENSE", true, "DIRECT",
				BigDecimal.valueOf(50_000), "KRW", "INCREASE", "DELTA", null, "NONE", 0, 1);
		var request = new CardImpactInput("장비 구매", List.of(direct), "USER_SELECTED",
				List.of(OCTOBER), List.of());
		var result = service(FakeNarrator.returning(draft("지출은 1.5만원입니다."))).summarize(request);
		assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
		assertThat(result.summary()).isNull();
	}

	private static final YearMonth OCTOBER = YearMonth.of(2026, 10);

	/** 호출 횟수를 세는 가짜 생성기. 재생성을 하지 않는다는 것도 확인해야 한다. */
	private static final class FakeNarrator implements CardImpactNarrator {

		private final GeneratedSummary result;
		private final RuntimeException error;
		private final AtomicInteger calls = new AtomicInteger();

		private FakeNarrator(GeneratedSummary result, RuntimeException error) {
			this.result = result;
			this.error = error;
		}

		static FakeNarrator returning(GeneratedSummary result) {
			return new FakeNarrator(result, null);
		}

		static FakeNarrator failing(RuntimeException error) {
			return new FakeNarrator(null, error);
		}

		@Override
		public GeneratedSummary narrate(CardSafeContext safe) {
			calls.incrementAndGet();
			if (error != null) {
				throw error;
			}
			return result;
		}
	}

	private static CardImpactSummaryService service(CardImpactNarrator narrator) {
		return new CardImpactSummaryService(
			new CardImpactMetricAssembler(),
			new SummaryVerifier(new FigureExtractor()),
			new SafetyPolicyGuard(),
			new CardPeriodGuard(),
			new CardRateUnitGuard(),
			Optional.ofNullable(narrator));
	}

	private static CardImpactInput input() {
		CardEffectInput direct = new CardEffectInput("DIRECT", "ONE_TIME_EXPENSE", true, "DIRECT",
			BigDecimal.valueOf(1_000_000), "KRW", "INCREASE", "DELTA", null, "NONE", 0, 1);
		CardEffectInput butterfly = new CardEffectInput("BUTTERFLY", "EXPENSE_RATE_CHANGE", true,
			"DIRECT", new BigDecimal("0.1"), "RATE", "INCREASE", "DELTA",
			"BASELINE_OPERATING_EXPENSE", "NONE", 0, 3);

		return new CardImpactInput("직원 채용", List.of(direct, butterfly), "USER_SELECTED",
			List.of(OCTOBER), List.of());
	}

	private static GeneratedSummary draft(String headline) {
		return new GeneratedSummary(headline,
			List.of("실제 잔액과 자금 부족 여부는 시뮬레이션 결과에서 확인합니다."),
			List.of("직접 입력 효과 설명이며 금융 예측 결과가 아닙니다."));
	}

	@Nested
	@DisplayName("AI 가 무엇을 하든 요청은 끝난다")
	class Fallback {

		@Test
		@DisplayName("생성기가 없으면 UNAVAILABLE 이다 — 예외가 아니다")
		void missingNarratorIsUnavailable() {
			CardImpactSummary summary = service(null).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
			assertThat(summary.summary()).isNull();
		}

		@Test
		@DisplayName("생성기가 던져도 UNAVAILABLE 이다")
		void narratorFailureIsUnavailable() {
			FakeNarrator narrator =
				FakeNarrator.failing(new SummaryGenerationException("타임아웃"));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
			assertThat(summary.summary()).isNull();
		}

		@Test
		@DisplayName("빈 문장은 정상으로 취급하지 않는다")
		void blankDraftIsUnavailable() {
			FakeNarrator narrator = FakeNarrator.returning(
				new GeneratedSummary("  ", List.of(" "), List.of()));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}

		@Test
		@DisplayName("생성기가 null 을 돌려줘도 UNAVAILABLE 이다")
		void nullDraftIsUnavailable() {
			CardImpactSummary summary = service(FakeNarrator.returning(null)).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}
	}

	@Nested
	@DisplayName("입력에 없는 숫자는 통과하지 못한다")
	class Verification {

		@Test
		@DisplayName("입력값을 그대로 쓴 문장은 VERIFIED 다")
		void inputFiguresAreVerified() {
			FakeNarrator narrator = FakeNarrator.returning(
				draft("입력하신 1,000,000원 지출과 운영비 10% 증가가 함께 반영됩니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(summary.available()).isTrue();
			assertThat(summary.limitations()).isNotEmpty();
		}

		@Test
		@DisplayName("요약은 headline 과 body 를 한 문자열로 잇는다")
		void summaryJoinsHeadlineAndBody() {
			FakeNarrator narrator = FakeNarrator.returning(
				draft("입력하신 1,000,000원 지출과 운영비 10% 증가가 함께 반영됩니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.summary())
				.startsWith("입력하신 1,000,000원")
				.endsWith("시뮬레이션 결과에서 확인합니다.");
		}

		@Test
		@DisplayName("입력에 없는 금액을 말하면 폐기한다")
		void unknownAmountIsDiscarded() {
			FakeNarrator narrator =
				FakeNarrator.returning(draft("1,200,000원이 나갑니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(summary.summary()).isNull();
			// 폐기된 문장의 한계 문구는 근거가 없다. 함께 버린다.
			assertThat(summary.limitations()).isEmpty();
		}

		@Test
		@DisplayName("입력에 없는 날짜를 말하면 폐기한다")
		void unknownDateIsDiscarded() {
			FakeNarrator narrator = FakeNarrator.returning(
				draft("2026-12-01 부터 1,000,000원이 나갑니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		/**
		 * 기간 주장이 서비스 경로에서도 폐기되는지.
		 *
		 * <p>가드 단위 테스트와 별개로 둔다 — 가드를 만들어도 서비스에 결선하지 않으면
		 * 아무것도 막지 못하고, 그 실수는 가드 테스트로는 드러나지 않는다.
		 */
		@Test
		@DisplayName("콤마 없는 네 자리 개월 수를 말하면 폐기한다")
		void commaLessDurationIsDiscarded() {
			FakeNarrator narrator = FakeNarrator.returning(
				draft("1,000,000원 지출이 1000개월간 이어집니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("잘못된 자리 구분의 개월 수도 폐기한다")
		void malformedDurationIsDiscarded() {
			FakeNarrator narrator = FakeNarrator.returning(
				draft("1,000,000원 지출이 1,0000개월간 이어집니다."));

			assertThat(service(narrator).summarize(input()).status())
				.isEqualTo(SummaryStatus.DISCARDED);
		}

		/**
		 * 단위를 바꿔 말한 문장이 서비스 경로에서 폐기되는지.
		 *
		 * <p>숫자는 확정 수치와 같아 공유 검증기는 통과시킨다. 그래서 이 케이스는
		 * {@code CardRateUnitGuard} 가 결선돼 있을 때만 폐기된다.
		 */
		@Test
		@DisplayName("비율을 %p 로 바꿔 말하면 폐기한다")
		void swappedRateUnitIsDiscarded() {
			FakeNarrator narrator = FakeNarrator.returning(
				draft("1,000,000원 지출과 운영비 10%p 증가가 반영됩니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		/**
		 * 두 비율 효과의 크기가 같으면 단위 연결을 판정할 수 없다.
		 *
		 * <p>문장의 {@code 10%} 가 비율 효과를 옳게 쓴 것인지 퍼센트포인트 효과를 틀리게
		 * 쓴 것인지 숫자만으로는 알 수 없다. 통과시키면 단위를 바꿔 말한 문장이 검증을
		 * 지나므로 폐기한다 — 정상 문장까지 폐기되는 대가를 안다.
		 */
		@Test
		@DisplayName("같은 수치의 비율·퍼센트포인트가 함께 있으면 폐기한다")
		void sameMagnitudeAcrossRateUnitsIsDiscarded() {
			CardEffectInput direct = new CardEffectInput("DIRECT", "ONE_TIME_EXPENSE", true,
				"DIRECT", BigDecimal.valueOf(1_000_000), "KRW", "INCREASE", "DELTA", null,
				"NONE", 0, 1);
			CardEffectInput rate = new CardEffectInput("BUTTERFLY", "EXPENSE_RATE_CHANGE", true,
				"DIRECT", new BigDecimal("0.1"), "RATE", "INCREASE", "DELTA",
				"BASELINE_OPERATING_EXPENSE", "NONE", 0, 3);
			CardEffectInput point = new CardEffectInput("BUTTERFLY", "COST_RATE_CHANGE", true,
				"DIRECT", new BigDecimal("0.1"), "RATE_POINT", "INCREASE", "DELTA",
				"BASELINE_COST_ITEM", "NONE", 0, 3);

			CardImpactInput ambiguous = new CardImpactInput("직원 채용",
				List.of(direct, rate, point), "USER_SELECTED", List.of(OCTOBER), List.of());

			FakeNarrator narrator = FakeNarrator.returning(
				draft("1,000,000원 지출과 원가율 10% 증가가 반영됩니다."));

			assertThat(service(narrator).summarize(ambiguous).status())
				.isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("같은 문장을 % 로 쓰면 통과한다 — 단위만이 차이다")
		void correctRateUnitPasses() {
			FakeNarrator narrator = FakeNarrator.returning(
				draft("1,000,000원 지출과 운영비 10% 증가가 반영됩니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.VERIFIED);
		}

		@Test
		@DisplayName("근거 숫자가 하나도 없는 문장도 폐기한다")
		void figurelessDraftIsDiscarded() {
			FakeNarrator narrator =
				FakeNarrator.returning(draft("비용이 조금 늘어나는 계획입니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("입력에 없는 적용 개월을 말하면 폐기한다")
		void unknownDurationIsDiscarded() {
			// 공용 검증기는 "개월" 을 뽑지 못한다. 용도 전용 가드가 막는다.
			FakeNarrator narrator = FakeNarrator.returning(
					draft("입력하신 1,000,000원 지출이 5개월간 이어집니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(summary.summary()).isNull();
		}

		@Test
		@DisplayName("입력에 없는 연월을 말하면 폐기한다")
		void unknownYearMonthIsDiscarded() {
			// 공용 날짜 패턴은 일(日)을 요구해 "2026-12" 를 잡지 못한다.
			FakeNarrator narrator = FakeNarrator.returning(
					draft("2026-12부터 1,000,000원이 나갑니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("입력에 있는 기간을 쓴 문장은 통과한다")
		void inputPeriodsAreVerified() {
			FakeNarrator narrator = FakeNarrator.returning(
					draft("2026-10부터 3개월간 운영비가 10% 늘고 1,000,000원이 나갑니다."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.VERIFIED);
		}

		@Test
		@DisplayName("불일치해도 다시 만들지 않는다 — 무상태 동기 요청이다")
		void mismatchDoesNotRegenerate() {
			FakeNarrator narrator =
				FakeNarrator.returning(draft("1,200,000원이 나갑니다."));

			service(narrator).summarize(input());

			assertThat(narrator.calls).hasValue(1);
		}
	}

	@Nested
	@DisplayName("숫자가 맞아도 해서는 안 되는 말이 있다")
	class Safety {

		@Test
		@DisplayName("금융상품 권유는 폐기한다")
		void productSolicitationIsDiscarded() {
			FakeNarrator narrator = FakeNarrator.returning(draft(
				"입력하신 1,000,000원 지출이 반영됩니다. 사업자대출을 알아보세요."));

			CardImpactSummary summary = service(narrator).summarize(input());

			assertThat(summary.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(summary.summary()).isNull();
		}
	}

	@Nested
	@DisplayName("AI 를 부르기 전 단계의 실패는 예외다")
	class BeforeAi {

		@Test
		@DisplayName("형식 위반은 VALIDATION_ERROR 로 던진다")
		void invalidInputThrows() {
			CardImpactInput broken = new CardImpactInput("직원 채용", List.of(), "USER_SELECTED",
				List.of(OCTOBER), List.of());

			Throwable thrown = catchThrowable(() -> service(null).summarize(broken));

			assertThat(thrown).isInstanceOf(BusinessException.class);
			assertThat(((BusinessException) thrown).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}

		@Test
		@DisplayName("형식이 틀리면 생성기를 부르지 않는다")
		void invalidInputDoesNotCallAi() {
			FakeNarrator narrator = FakeNarrator.returning(draft("무엇이든"));
			CardImpactInput broken = new CardImpactInput("직원 채용", List.of(), "USER_SELECTED",
				List.of(OCTOBER), List.of());

			catchThrowable(() -> service(narrator).summarize(broken));

			assertThat(narrator.calls).hasValue(0);
		}
	}
}
