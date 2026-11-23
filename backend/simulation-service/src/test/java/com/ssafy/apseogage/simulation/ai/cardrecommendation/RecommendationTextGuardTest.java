package com.ssafy.apseogage.simulation.ai.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationTextGuard;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationTextGuard.Reason;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationTextGuard.Verdict;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@code CARD-10} 정량 표현 가드 (`FR-AI-010`, `BR-035`).
 *
 * <p>이 클래스가 고정하는 것은 <b>경계</b>다 — 무엇이 "수를 가리키는가" 이고 무엇이
 * 정성 표현인가. {@code 크게 늘어날 수 있어요} 는 통과하고 {@code 두 배로 늘어날 수
 * 있어요} 는 폐기다.
 *
 * <p><b>통과 쪽을 함께 고정하는 이유.</b> 가드가 과하게 잡으면 정상 추천이 전부
 * {@code UNAVAILABLE} 이 되어 기능이 죽는다. 막는 쪽만 검사하면 그 회귀를 못 본다.
 *
 * <p>구현 Javadoc 이 <i>"이 목록이 완전하다고 주장하지 않는다"</i> 고 밝힌 대로, 여기
 * 단언은 <b>현재 그물의 모양</b>이지 정량 표현 전체의 정의가 아니다.
 */
class RecommendationTextGuardTest {

	private final RecommendationTextGuard guard = new RecommendationTextGuard();

	private Verdict inspect(String... texts) {
		return guard.inspect(Arrays.asList(texts));
	}

	@Nested
	@DisplayName("아라비아 숫자")
	class Digits {

		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("숫자가 보이면 단위가 없어도 폐기다")
		@ValueSource(strings = {
			"매출이 10% 늘 수 있어요",
			"3개월 뒤에 효과가 나타나요",
			"2026-12 부터 반영돼요",
			"5만원 정도 더 나갈 수 있어요",
			"매출이 2 늘어요"})
		void anyDigitFails(String text) {
			Verdict verdict = inspect(text);

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).containsExactly(Reason.DIGIT);
		}

		@Test
		@DisplayName("숫자가 섞이면 한국어 수량 검사까지 가지 않는다 — 사유는 하나다")
		void digitShortCircuitsKoreanCheck() {
			Verdict verdict = inspect("2 배로 늘어요");

			assertThat(verdict.reasons()).containsExactly(Reason.DIGIT);
		}
	}

	@Nested
	@DisplayName("한국어 수량 표현")
	class KoreanQuantity {

		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("수사와 단위가 붙으면 폐기다")
		@ValueSource(strings = {
			"두 배로 늘어날 수 있어요",
			"세 달 정도 걸려요",
			"다섯 번 반복되면 부담이 커져요",
			"열 개월 동안 이어질 수 있어요",
			"십 퍼센트 가까이 움직여요"})
		void numeralWithUnitFails(String text) {
			Verdict verdict = inspect(text);

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).containsExactly(Reason.KOREAN_QUANTITY);
		}

		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("수사 없이도 수를 가리키는 말은 폐기다")
		@ValueSource(strings = {
			"절반 가까이 줄 수 있어요",
			"반절 수준으로 떨어져요",
			"곱절로 늘어나요"})
		void quantityNounFails(String text) {
			assertThat(inspect(text).reasons()).containsExactly(Reason.KOREAN_QUANTITY);
		}
	}

	@Nested
	@DisplayName("정성 표현은 통과한다")
	class Qualitative {

		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("정도 부사는 수를 가리키지 않는다")
		@ValueSource(strings = {
			"매출이 크게 늘어날 수 있어요",
			"비용이 조금 줄어들 수 있어요",
			"재방문이 자주 일어나요",
			"부담이 점점 커질 수 있어요"})
		void degreeAdverbsPass(String text) {
			assertThat(inspect(text).passed()).isTrue();
		}

		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("수사가 단위 없이 쓰이면 수량이 아니다")
		@ValueSource(strings = {
			"한 가지 방법이에요",
			"세심하게 지켜보세요",
			"두루 살펴볼 필요가 있어요"})
		void bareNumeralPasses(String text) {
			assertThat(inspect(text).passed()).isTrue();
		}
	}

	@Nested
	@DisplayName("묶음 검사")
	class Batch {

		@Test
		@DisplayName("하나라도 걸리면 전체가 실패다 — 검사 대상은 title·reason·한계 전부다")
		void oneFailureFailsAll() {
			Verdict verdict = inspect(
				"광고를 늘려 보세요",
				"신규 고객이 늘어날 수 있어요",
				"효과는 3개월 뒤에 보여요");

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).containsExactly(Reason.DIGIT);
			assertThat(verdict.checked()).isEqualTo(3);
		}

		@Test
		@DisplayName("여러 문장이 걸리면 사유가 문장 수만큼 쌓인다")
		void reasonsAccumulatePerText() {
			Verdict verdict = inspect("10% 늘어요", "두 배가 돼요");

			assertThat(verdict.reasons())
				.containsExactly(Reason.DIGIT, Reason.KOREAN_QUANTITY);
		}

		@Test
		@DisplayName("null 과 공백은 세지 않는다 — 검사한 개수가 0 이면 통과다")
		void blankTextsAreSkipped() {
			Verdict verdict = guard.inspect(Arrays.asList(null, "", "   "));

			assertThat(verdict.passed()).isTrue();
			assertThat(verdict.checked()).isZero();
		}

		@Test
		@DisplayName("빈 목록은 통과다 — 검사할 것이 없는 것과 위반이 없는 것을 같게 본다")
		void emptyListPasses() {
			Verdict verdict = guard.inspect(List.of());

			assertThat(verdict.passed()).isTrue();
			assertThat(verdict.checked()).isZero();
		}

		@Test
		@DisplayName("판정 결과의 사유 목록은 바꿀 수 없다")
		void reasonsAreImmutable() {
			Verdict verdict = inspect("10% 늘어요");

			assertThat(verdict.reasons()).isUnmodifiable();
		}
	}
}
