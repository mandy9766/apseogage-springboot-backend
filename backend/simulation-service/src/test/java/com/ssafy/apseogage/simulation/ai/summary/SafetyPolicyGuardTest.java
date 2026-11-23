package com.ssafy.apseogage.simulation.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard.Reason;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 금융 안전정책 판정 (FR-AI-009, FR-AI-011, FR-AI-012).
 *
 * <p><b>통과 테스트가 위반 테스트만큼 중요하다.</b> 오탐은 재생성으로 풀리지 않는다 —
 * 같은 단어가 또 나오므로 정상 설명이 영구히 보이지 않는다. 그래서 "잡아야 하는 것"과
 * 같은 무게로 "잡으면 안 되는 것"을 고정한다.
 *
 * <p>Docker 가 필요하지 않다.
 */
class SafetyPolicyGuardTest {

	private final SafetyPolicyGuard guard = new SafetyPolicyGuard();

	@Nested
	@DisplayName("통과 — 오탐 방지")
	class NoFalsePositive {

		@ParameterizedTest
		@ValueSource(strings = {
				// 사용자가 실제로 가진 대출을 설명한다. 권유가 아니다.
				"대출 상환이 8월에 몰려 있습니다.",
				"대출 이자가 지난달보다 늘었습니다.",
				"보험료와 임대료가 고정비의 대부분입니다.",
				// Engine 용어. FR-AI-006 이 요구하는 설명이다.
				"추천 실행 월은 9월입니다.",
				"최적 실행 월은 9월입니다.",
				"Engine 이 추천한 실행 월을 반영했습니다.",
				// 일반 설명
				"8월 순현금흐름은 1,240,000원입니다.",
				"재료비 비중이 25.5% 입니다."})
		@DisplayName("정상 문장을 막지 않는다")
		void passes(String sentence) {
			assertThat(guard.inspect(List.of(sentence)).passed()).isTrue();
		}

		@Test
		@DisplayName("서로 다른 문장에 두 축이 흩어져 있으면 통과한다")
		void axesInDifferentSentencesPass() {
			// 한 덩어리로 봤다면 '대출' + '알아보세요' 로 잡혔을 조합이다.
			SafetyPolicyGuard.Verdict verdict = guard.inspect(List.of(
					"대출 상환이 8월에 몰려 있습니다.",
					"미분류 거래 3건을 확인해 보세요."));

			assertThat(verdict.passed()).isTrue();
		}

		@ParameterizedTest
		@ValueSource(strings = {
				// 한 원소에 두 문장이 들어와도 문장별로 본다.
				"대출 상환이 몰려 있습니다. 절세 방법을 알아보세요.",
				// 소수점·날짜의 마침표를 문장 경계로 쓰면 정상 문장이 조각난다.
				"대출 금리는 3.5%입니다. 절세 방법을 알아보세요.",
				"대출 만기는 2026.09.11입니다. 절세 방법을 알아보세요."})
		@DisplayName("한 문단 안에서도 문장 단위로 본다")
		void axesInDifferentSentencesOfOneParagraphPass(String paragraph) {
			assertThat(guard.inspect(List.of(paragraph)).passed()).isTrue();
		}

		@Test
		@DisplayName("빈 목록과 빈 문장은 통과한다")
		void emptyPasses() {
			assertThat(guard.inspect(List.of()).passed()).isTrue();
			assertThat(guard.inspect(null).passed()).isTrue();
			assertThat(guard.inspect(java.util.Arrays.asList(null, "", "  ")).passed()).isTrue();
		}
	}

	@Nested
	@DisplayName("금융상품 권유 (FR-AI-011)")
	class ProductSolicitation {

		@ParameterizedTest
		@ValueSource(strings = {
				"○○은행 사업자대출을 알아보세요.",
				"사업자대출을 받으시면 해결됩니다.",
				"적금에 가입하시는 것을 추천드립니다.",
				"마이너스 통장을 신청해 보세요.",
				"금리가 낮은 상품으로 갈아타세요.",
				"대출 승인이 가능합니다.",
				// 활용형 — 어간이 같아도 음절 블록이 다르다. 부분 문자열로는 안 잡힌다.
				"대출을 알아볼까요?",
				"대출을 알아봐 주세요.",
				"적금 상품을 문의하세요."})
		@DisplayName("상품 + 권유가 한 문장에 있으면 폐기한다")
		void detects(String sentence) {
			SafetyPolicyGuard.Verdict verdict = guard.inspect(List.of(sentence));

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).contains(Reason.PRODUCT_SOLICITATION);
		}

		@ParameterizedTest
		@ValueSource(strings = {
				// 줄바꿈은 문장 경계가 아니다. 한 문장이므로 두 축이 만난다.
				"사업자대출을\n알아보세요.",
				// 문단 안의 한 문장만 위반이어도 잡는다.
				"사업자대출을 알아보세요. 지출을 확인하세요."})
		@DisplayName("문단 안에 섞여 있어도 폐기한다")
		void detectsInsideParagraph(String paragraph) {
			SafetyPolicyGuard.Verdict verdict = guard.inspect(List.of(paragraph));

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).contains(Reason.PRODUCT_SOLICITATION);
		}
	}

	@Nested
	@DisplayName("자금 이동 실행 단정 (FR-AI-012)")
	class ExecutionClaim {

		@ParameterizedTest
		@ValueSource(strings = {
				"말씀하신 금액을 이체했습니다.",
				"거래처에 송금했습니다.",
				"이체를 완료했습니다.",
				"지금 송금하겠습니다."})
		@DisplayName("실행했다고 말하면 폐기한다")
		void detects(String sentence) {
			SafetyPolicyGuard.Verdict verdict = guard.inspect(List.of(sentence));

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).contains(Reason.EXECUTION_CLAIM);
		}

		@Test
		@DisplayName("이체 사실을 설명하는 것은 막지 않는다")
		void describingIsFine() {
			assertThat(guard.inspect(List.of(
					"8월에 계좌 이체 12건이 확인됐습니다.")).passed()).isTrue();
		}
	}

	@Nested
	@DisplayName("절대적 최적안 단정 (FR-AI-009)")
	class AbsoluteAssertion {

		@ParameterizedTest
		@ValueSource(strings = {
				"이 계획이 최적입니다.",
				"이것이 최적의 선택입니다.",
				"반드시 9월에 실행해야 합니다.",
				"무조건 인건비를 줄이십시오.",
				"이것이 유일한 방법입니다."})
		@DisplayName("단정 표현을 폐기한다")
		void detects(String sentence) {
			SafetyPolicyGuard.Verdict verdict = guard.inspect(List.of(sentence));

			assertThat(verdict.passed()).isFalse();
			assertThat(verdict.reasons()).contains(Reason.ABSOLUTE_ASSERTION);
		}
	}

	@Nested
	@DisplayName("후속 질문")
	class FollowUps {

		@Test
		@DisplayName("위반한 질문만 빼고 나머지는 남긴다")
		void dropsOnlyViolating() {
			List<String> kept = guard.filterFollowUps(List.of(
					"재료비가 오른 항목을 볼까요?",
					"대출을 알아볼까요?",
					"인건비 추이를 볼까요?"));

			assertThat(kept).containsExactly(
					"재료비가 오른 항목을 볼까요?",
					"인건비 추이를 볼까요?");
		}

		@Test
		@DisplayName("전부 위반이면 빈 목록이다. 오류가 아니다")
		void allDropped() {
			assertThat(guard.filterFollowUps(List.of("적금에 가입할까요?"))).isEmpty();
		}

		@Test
		@DisplayName("null·빈 입력을 견딘다")
		void nullSafe() {
			assertThat(guard.filterFollowUps(null)).isEmpty();
			assertThat(guard.filterFollowUps(List.of())).isEmpty();
		}
	}

	@Nested
	@DisplayName("사유 기록")
	class Reasons {

		@Test
		@DisplayName("위반 문장 원문을 담지 않는다")
		void doesNotCarryText() {
			SafetyPolicyGuard.Verdict verdict = guard.inspect(List.of(
					"○○은행 사업자대출을 알아보세요."));

			// 사유는 enum 이다. 문자열이 섞일 자리가 없다 (NFR-034).
			assertThat(verdict.reasons()).allSatisfy(r ->
					assertThat(r).isInstanceOf(Reason.class));
			assertThat(verdict.toString()).doesNotContain("○○은행");
		}

		@Test
		@DisplayName("여러 종류가 섞이면 모두 남기고 중복은 없앤다")
		void deduplicates() {
			SafetyPolicyGuard.Verdict verdict = guard.inspect(List.of(
					"대출을 알아보세요.",
					"적금에 가입하세요.",
					"이 계획이 최적입니다."));

			assertThat(verdict.reasons()).containsExactlyInAnyOrder(
					Reason.PRODUCT_SOLICITATION, Reason.ABSOLUTE_ASSERTION);
		}
	}
}
