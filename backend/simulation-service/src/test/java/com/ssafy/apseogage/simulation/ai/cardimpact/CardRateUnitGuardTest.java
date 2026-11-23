package com.ssafy.apseogage.simulation.ai.cardimpact;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactMetricAssembler;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardRateUnitGuard;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code %} 와 {@code %p} 의 뜻이 전달·검증 과정에서 살아 있는지 본다.
 *
 * <p>공유 {@code FigureExtractor} 의 퍼센트 패턴은 {@code %p} 를 같은 단위로 잡고
 * (`([+-]?\d+(?:\.\d+)?)\s*%p?`), 조립기는 {@code RATE} 와 {@code RATE_POINT} 를 같은
 * {@code PERCENT} 지표로 만든다. 그래서 교차검증만으로는 원가율 {@code 2%p} 인상을
 * {@code 2%} 인상으로 쓴 문장을 잡을 수 없다 — 숫자는 맞고 뜻만 틀렸다.
 */
class CardRateUnitGuardTest {

	private static final YearMonth OCTOBER = YearMonth.of(2026, 10);

	private final CardRateUnitGuard guard = new CardRateUnitGuard();
	private final CardImpactMetricAssembler assembler = new CardImpactMetricAssembler();

	/** 운영비 비율 {@code 10%} 인상. */
	private static CardEffectInput rate(String value) {
		return new CardEffectInput("BUTTERFLY", "EXPENSE_RATE_CHANGE", true, "DIRECT",
				new BigDecimal(value), "RATE", "INCREASE", "DELTA",
				"BASELINE_OPERATING_EXPENSE", "NONE", 0, 3);
	}

	/** 원가율 {@code 2%p} 인상. */
	private static CardEffectInput ratePoint(String value) {
		return new CardEffectInput("BUTTERFLY", "COST_RATE_CHANGE", true, "DIRECT",
				new BigDecimal(value), "RATE_POINT", "INCREASE", "DELTA",
				"BASELINE_COST_ITEM", "NONE", 0, 3);
	}

	private static CardEffectInput won() {
		return new CardEffectInput("DIRECT", "ONE_TIME_EXPENSE", true, "DIRECT",
				BigDecimal.valueOf(1_000_000), "KRW", "INCREASE", "DELTA", null, "NONE", 0, 1);
	}

	private CardSafeContext context(CardEffectInput... effects) {
		return assembler.assemble(new CardImpactInput("직원 채용", List.of(effects),
				"USER_SELECTED", List.of(OCTOBER), List.of()));
	}

	private CardRateUnitGuard.Verdict inspect(CardSafeContext safe, String sentence) {
		return guard.inspect(safe, List.of(sentence));
	}

	@Nested
	@DisplayName("입력 단위대로 쓰면 통과한다")
	class Allowed {

		@Test
		@DisplayName("퍼센트포인트 효과를 %p 로 쓴다")
		void pointWrittenAsPoint() {
			CardRateUnitGuard.Verdict verdict =
					inspect(context(ratePoint("0.02")), "원가율이 2%p 오릅니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("비율 효과를 % 로 쓴다")
		void rateWrittenAsPercent() {
			CardRateUnitGuard.Verdict verdict =
					inspect(context(rate("0.1")), "운영비가 10% 오릅니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("두 단위가 한 문장에 있어도 각자 맞으면 통과한다")
		void bothUnitsInOneSentence() {
			CardRateUnitGuard.Verdict verdict = inspect(
					context(rate("0.1"), ratePoint("0.02")),
					"운영비가 10% 오르고 원가율이 2%p 오릅니다.");

			assertThat(verdict.checked()).isEqualTo(2);
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("자릿수 표기가 달라도 같은 값이면 통과한다")
		void scaleDoesNotMatter() {
			assertThat(inspect(context(ratePoint("0.02")), "원가율이 2.0%p 오릅니다.").passed())
					.isTrue();
		}

		@Test
		@DisplayName("비율 효과가 없으면 판정하지 않는다 — 공유 검증기의 영역이다")
		void noRateEffectMeansNoCheck() {
			CardRateUnitGuard.Verdict verdict = inspect(context(won()), "5% 가 어쩌고 합니다.");

			assertThat(verdict.checked()).isZero();
			assertThat(verdict.passed()).isTrue();
		}
	}

	@Nested
	@DisplayName("단위를 바꿔 쓰면 폐기한다")
	class Rejected {

		/** 이 케이스가 이 클래스의 존재 이유다. 숫자는 맞고 뜻만 틀렸다. */
		@Test
		@DisplayName("퍼센트포인트를 % 로 쓰면 폐기한다")
		void pointWrittenAsPercentIsRejected() {
			CardRateUnitGuard.Verdict verdict =
					inspect(context(ratePoint("0.02")), "원가율이 2% 오릅니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons())
					.containsExactly(CardRateUnitGuard.Reason.POINT_AS_PERCENT);
		}

		@Test
		@DisplayName("비율을 %p 로 쓰면 폐기한다")
		void rateWrittenAsPointIsRejected() {
			CardRateUnitGuard.Verdict verdict =
					inspect(context(rate("0.1")), "운영비가 10%p 오릅니다.");

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons())
					.containsExactly(CardRateUnitGuard.Reason.PERCENT_AS_POINT);
		}

		/**
		 * 두 단위에 같은 수치가 있으면 연결을 판정할 수 없다.
		 *
		 * <p>운영비 {@code 2%} 와 원가율 {@code 2%p} 를 입력하면 양쪽 허용 집합에 {@code 2}
		 * 가 들어간다. 문장의 {@code 2%} 는 비율 효과를 옳게 쓴 것일 수도, 퍼센트포인트
		 * 효과를 틀리게 쓴 것일 수도 있다 — <b>숫자만으로는 어느 쪽인지 알 수 없다.</b>
		 * 가드는 한국어 명사("원가율")를 읽지 않으므로 효과에 이을 수단이 없다.
		 *
		 * <p>판정할 수 없으면 불일치로 본다 (`FR-AI-010`). 통과시키면 단위를 바꿔 말한
		 * 문장이 검증을 지난다.
		 */
		@Test
		@DisplayName("같은 수치가 두 단위에 있으면 연결을 판정할 수 없어 폐기한다")
		void sameMagnitudeInBothUnitsIsAmbiguous() {
			CardSafeContext safe = context(rate("0.02"), ratePoint("0.02"));

			assertThat(inspect(safe, "원가율이 2% 오릅니다.").reasons())
					.containsExactly(CardRateUnitGuard.Reason.AMBIGUOUS);
			assertThat(inspect(safe, "운영비가 2%p 오릅니다.").reasons())
					.containsExactly(CardRateUnitGuard.Reason.AMBIGUOUS);
		}

		@Test
		@DisplayName("모호한 값을 말하지 않으면 폐기하지 않는다")
		void ambiguityOnlyBitesWhenTheValueIsMentioned() {
			CardSafeContext safe = context(rate("0.02"), ratePoint("0.02"), rate("0.1"));

			// 10 은 비율에만 있다. 2 를 말하지 않았으므로 판정할 수 있다.
			assertThat(inspect(safe, "운영비가 10% 오릅니다.").passed()).isTrue();
		}

		@Test
		@DisplayName("두 효과가 있을 때 서로 바꿔 쓰면 둘 다 잡는다")
		void swappedUnitsAreBothRejected() {
			CardRateUnitGuard.Verdict verdict = inspect(
					context(rate("0.1"), ratePoint("0.02")),
					"운영비가 10%p 오르고 원가율이 2% 오릅니다.");

			assertThat(verdict.reasons()).containsExactlyInAnyOrder(
					CardRateUnitGuard.Reason.PERCENT_AS_POINT,
					CardRateUnitGuard.Reason.POINT_AS_PERCENT);
		}
	}

	@Nested
	@DisplayName("공유 검증기 영역을 침범하지 않는다")
	class Boundaries {

		/**
		 * 입력에 아예 없는 값은 이 가드가 판정하지 않는다.
		 *
		 * <p>{@code SummaryVerifier} 가 확정 수치에 없는 숫자로 이미 전량 폐기한다. 여기서
		 * 또 잡으면 같은 결함에 두 사유가 붙어 로그가 원인을 흐린다.
		 */
		@Test
		@DisplayName("어느 단위에도 없는 값은 여기서 판정하지 않는다")
		void unknownValueIsLeftToTheSharedVerifier() {
			CardRateUnitGuard.Verdict verdict =
					inspect(context(ratePoint("0.02")), "원가율이 7% 오릅니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("%p 를 먼저 훑어 2%p 에서 2% 를 떼어내지 않는다")
		void pointIsScannedBeforePercent() {
			CardRateUnitGuard.Verdict verdict =
					inspect(context(ratePoint("0.02")), "원가율이 2%p 오릅니다.");

			// 2%p 하나만 셌다. 2% 가 따로 잡혔다면 checked 가 2 가 된다.
			assertThat(verdict.checked()).isEqualTo(1);
		}

		@Test
		@DisplayName("금액·일수 표기는 보지 않는다")
		void nonPercentFiguresAreIgnored() {
			CardRateUnitGuard.Verdict verdict = inspect(
					context(rate("0.1")), "1,000,000원 지출이 3일 뒤에 반영됩니다.");

			assertThat(verdict.checked()).isZero();
		}
	}
}
