package com.ssafy.apseogage.simulation.ai.cardimpact;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactMetricAssembler;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardPeriodGuard;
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
 * 기간 주장 대조.
 *
 * <p><b>이 테스트가 막는 것.</b> 이 기능이 만들도록 설계된 문장은 "언제부터 얼마 동안"
 * 이다. 그 두 주장이 공용 검증기 밖에 있었고, 프롬프트는 바로 그것을 말하라고 지시한다.
 * 무검증 주장을 만들도록 설계된 상태였다.
 *
 * <p>문맥은 손으로 만들지 않고 {@code CardImpactMetricAssembler} 를 태워 만든다. 손으로
 * 만들면 허용 집합이 픽스처를 검사하는 동어반복이 된다 — 실제 조립이 무엇을 넘기는지가
 * 이 가드의 전제다.
 */
class CardPeriodGuardTest {

	private static final YearMonth OCTOBER = YearMonth.of(2026, 10);

	private final CardPeriodGuard guard = new CardPeriodGuard();
	private final CardImpactMetricAssembler assembler = new CardImpactMetricAssembler();

	private static CardEffectInput won(int durationMonths) {
		return new CardEffectInput("DIRECT", "ONE_TIME_EXPENSE", true, "DIRECT",
			BigDecimal.valueOf(1_000_000), "KRW", "INCREASE", "DELTA", null, "NONE", 0,
			durationMonths);
	}

	private static CardEffectInput rate(int durationMonths) {
		return new CardEffectInput("BUTTERFLY", "EXPENSE_RATE_CHANGE", true, "DIRECT",
			new BigDecimal("0.1"), "RATE", "INCREASE", "DELTA",
			"BASELINE_OPERATING_EXPENSE", "NONE", 0, durationMonths);
	}

	/** 확정 실행 월 2026-10, 적용 개월 {1, 3}. */
	private CardSafeContext userSelected() {
		return assembler.assemble(new CardImpactInput("직원 채용", List.of(won(1), rate(3)),
			"USER_SELECTED", List.of(OCTOBER), List.of()));
	}

	/** 배치 허용 월 2026-10·2026-11, 확정 월 없음. */
	private CardSafeContext autoPlaced() {
		return assembler.assemble(new CardImpactInput("직원 채용", List.of(won(1), rate(3)),
			"AUTO_PLACED", List.of(), List.of(OCTOBER, YearMonth.of(2026, 11))));
	}

	private CardPeriodGuard.Verdict inspect(CardSafeContext safe, String sentence) {
		return guard.inspect(safe, List.of(sentence));
	}

	@Nested
	@DisplayName("입력에 있는 기간은 통과한다")
	class Allowed {

		@Test
		@DisplayName("확정 실행 월과 적용 개월을 그대로 쓴 문장")
		void inputPeriodsPass() {
			CardPeriodGuard.Verdict verdict =
				inspect(userSelected(), "2026-10부터 3개월간 운영비가 늘어납니다.");

			assertThat(verdict.passed()).isTrue();
			assertThat(verdict.checked()).isEqualTo(2);
		}

		@Test
		@DisplayName("연도 없는 월도 달이 맞으면 통과한다")
		void bareMonthPasses() {
			assertThat(inspect(userSelected(), "10월부터 적용됩니다.").passed()).isTrue();
		}

		@Test
		@DisplayName("한국어 연월도 통과한다")
		void koreanYearMonthPasses() {
			assertThat(inspect(userSelected(), "2026년 10월에 시작합니다.").passed()).isTrue();
		}

		@Test
		@DisplayName("반복 주기 문구는 개월로 잡지 않는다")
		void recurrencePhrasesAreNotDurations() {
			CardPeriodGuard.Verdict verdict =
				inspect(userSelected(), "각 달에 한 번, 매달 적용됩니다.");

			assertThat(verdict.checked()).isZero();
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("AUTO_PLACED 는 허용 월을 기준으로 삼는다")
		void autoPlacedUsesAllowedMonths() {
			assertThat(inspect(autoPlaced(), "2026-11부터 3개월간입니다.").passed()).isTrue();
		}
	}

	@Nested
	@DisplayName("입력에 없는 기간은 폐기한다")
	class Rejected {

		@Test
		@DisplayName("입력에 없는 연월")
		void unknownYearMonth() {
			CardPeriodGuard.Verdict verdict =
				inspect(userSelected(), "2026-12부터 1,000,000원이 나갑니다.");

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).containsExactly(CardPeriodGuard.Reason.YEAR_MONTH);
		}

		@Test
		@DisplayName("입력에 없는 적용 개월")
		void unknownDuration() {
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "5개월간 이어집니다.");

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).containsExactly(CardPeriodGuard.Reason.DURATION);
		}

		@Test
		@DisplayName("입력에 없는 단독 월")
		void unknownBareMonth() {
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "12월부터 적용됩니다.");

			assertThat(verdict.reasons()).containsExactly(CardPeriodGuard.Reason.MONTH);
		}

		@Test
		@DisplayName("소수 개월은 정수 계약을 어긴 값이다")
		void fractionalDuration() {
			assertThat(inspect(userSelected(), "3.5개월간 이어집니다.").passed()).isFalse();
		}

		@Test
		@DisplayName("AUTO_PLACED 에서 허용 월 밖의 달")
		void autoPlacedRejectsOtherMonths() {
			assertThat(inspect(autoPlaced(), "2026-12에 실행됩니다.").passed()).isFalse();
		}

		@Test
		@DisplayName("종료 월을 계산해 쓰면 폐기된다 — AI 가 기간을 계산하면 안 된다")
		void computedEndMonthIsRejected() {
			// 2026-10 부터 3개월이면 끝은 2026-12 다. 서버는 그 값을 모델에게 준 적이 없다.
			assertThat(inspect(userSelected(), "2026-10부터 2026-12까지입니다.").passed()).isFalse();
		}

		@Test
		@DisplayName("기간을 더한 합계도 폐기된다")
		void summedDurationIsRejected() {
			// 1개월 + 3개월 = 4개월. 입력에 4 는 없다.
			assertThat(inspect(userSelected(), "총 4개월에 걸쳐 반영됩니다.").passed()).isFalse();
		}
	}

	@Nested
	@DisplayName("공용 검증기 영역을 침범하지 않는다")
	class Boundaries {

		@Test
		@DisplayName("일까지 있는 날짜는 뽑지 않는다 — 공용 검증기가 이미 폐기한다")
		void fullDatesAreLeftToTheSharedVerifier() {
			CardPeriodGuard.Verdict verdict =
				inspect(userSelected(), "2026-12-01 부터 1,000,000원이 나갑니다.");

			assertThat(verdict.checked()).isZero();
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("한국어 전체 날짜도 마찬가지다")
		void koreanFullDateIsLeftAlone() {
			CardPeriodGuard.Verdict verdict =
				inspect(userSelected(), "2026년 10월 3일에 집행합니다.");

			assertThat(verdict.checked()).isZero();
		}

		@Test
		@DisplayName("전체 날짜에서 연월을 잘라내지 않는다")
		void fullDateIsNotSplitIntoYearMonth() {
			// 후행 검사가 없으면 2026-12-01 에서 2026-1 이 잡혀 없는 1월 주장이 만들어진다.
			assertThat(inspect(userSelected(), "2026-12-01 에 시작합니다.").reasons()).isEmpty();
		}
	}

	@Nested
	@DisplayName("표기 경계")
	class Parsing {

		@Test
		@DisplayName("콤마가 붙은 개월 수를 쪼개지 않는다")
		void commaGroupedDurationIsNotSplit() {
			// 1,200 에서 200 만 떼어 가면 허용 집합에 없는 값으로 오판한다.
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "1,200개월간 이어집니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.reasons()).containsExactly(CardPeriodGuard.Reason.DURATION);
		}

		/**
		 * 콤마 없는 네 자리 이상.
		 *
		 * <p>이전 패턴은 {@code \d{1,3}(?:,\d{3})*} 라 {@code 1,000개월} 은 잡고
		 * {@code 1000개월} 은 놓쳤다. 앞의 lookbehind 때문에 뒤쪽 자리에서 다시 잡히지도
		 * 않아, 자리 구분만 빼면 기간 검사를 통째로 우회할 수 있었다. 공유 검증기는 개월을
		 * 아예 보지 않으므로 그 주장을 볼 곳이 여기뿐이다.
		 */
		@Test
		@DisplayName("콤마 없는 네 자리 개월 수도 잡는다")
		void commaLessDurationIsCaught() {
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "1000개월간 이어집니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.reasons()).containsExactly(CardPeriodGuard.Reason.DURATION);
		}

		@Test
		@DisplayName("다섯 자리도 잡는다")
		void fiveDigitDurationIsCaught() {
			assertThat(inspect(userSelected(), "10000개월간 이어집니다.").passed()).isFalse();
		}

		/**
		 * 소수부는 캡처 그룹 <b>안에</b> 있어야 한다.
		 *
		 * <p>밖에 두면 {@code 3.5개월} 이 {@code 3} 으로 잡히고, 허용 개월에 3 이 있으면
		 * 정수 계약을 어긴 값이 오히려 통과한다.
		 */
		@Test
		@DisplayName("소수 개월은 정수부만 떼어 통과시키지 않는다")
		void fractionalDurationIsNotTruncated() {
			// 허용 개월은 {1, 3} 이다. 3 으로 잘리면 통과해 버린다.
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "3.5개월간 이어집니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.reasons()).containsExactly(CardPeriodGuard.Reason.DURATION);
		}

		/**
		 * 자리 구분이 잘못된 표기.
		 *
		 * <p>엄격한 패턴에 걸리지 않는다고 통과시키지 않는다 — 읽지 못한 기간 주장은
		 * 판정할 수 없으므로 불일치로 본다. 그러지 않으면 자리 구분을 흐트러뜨리는 것만으로
		 * 검사를 우회할 수 있다.
		 */
		@Test
		@DisplayName("잘못된 자리 구분 표기를 조용히 넘기지 않는다")
		void malformedSeparatorIsNotIgnored() {
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "1,0000개월간 이어집니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.reasons()).containsExactly(CardPeriodGuard.Reason.DURATION);
		}

		@Test
		@DisplayName("정상 개월 표기는 잘못된 표기 검사에 두 번 걸리지 않는다")
		void validDurationIsCountedOnce() {
			// 허용 개월 3 을 그대로 쓴 문장. 엄격한 패턴이 지운 뒤라 재검사에 안 걸린다.
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "3개월간 이어집니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("두 자리 수에서 한 자리 월을 떼어내지 않는다")
		void twoDigitNumberIsNotAMonth() {
			assertThat(inspect(userSelected(), "21월 같은 달은 없습니다.").checked()).isZero();
		}

		@Test
		@DisplayName("개월 표기를 단독 월로 오인하지 않는다")
		void durationIsNotReadAsMonth() {
			CardPeriodGuard.Verdict verdict = inspect(userSelected(), "3개월간 이어집니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.passed()).isTrue();
		}

		@Test
		@DisplayName("숫자만으로 된 제목이 개월 대조를 끄지 않는다")
		void numericTitleDoesNotDisableTheCheck() {
			// 제목은 공백만 아니면 되고 100자 이하면 된다 — "3" 도 유효한 제목이다.
			// 제목 구간 지우기가 문장의 모든 "3" 을 지우면 사용자가 제목 한 글자로
			// 기간 대조를 꺼 버릴 수 있다.
			CardSafeContext safe = assembler.assemble(new CardImpactInput(
				"3", List.of(won(1)), "USER_SELECTED", List.of(OCTOBER), List.of()));

			CardPeriodGuard.Verdict verdict = inspect(safe, "3개월간 이어집니다.");

			assertThat(verdict.checked()).isEqualTo(1);
			assertThat(verdict.passed()).isFalse();
		}

		@Test
		@DisplayName("카드 제목에 든 월은 모델의 주장이 아니다")
		void monthInsideTheCardTitleIsNotAClaim() {
			CardSafeContext safe = assembler.assemble(new CardImpactInput(
				"12월 프로모션", List.of(won(1)), "USER_SELECTED", List.of(OCTOBER), List.of()));

			CardPeriodGuard.Verdict verdict = inspect(safe, "12월 프로모션 계획입니다.");

			assertThat(verdict.checked()).isZero();
			assertThat(verdict.passed()).isTrue();
		}
	}
}
