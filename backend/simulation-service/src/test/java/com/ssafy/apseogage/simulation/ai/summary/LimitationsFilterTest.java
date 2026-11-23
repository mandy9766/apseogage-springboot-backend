package com.ssafy.apseogage.simulation.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.summary.application.LimitationsFilter;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 해석 한계에서 규칙 복창을 걸러낸다 ({@code S15P21A308-456}).
 *
 * <p><b>여기 있는 문장은 전부 실제로 나온 것이다.</b> 프롬프트로 한 번 막았는데
 * ({@code S15P21A308-451}) 표현만 바꿔 다시 왔다 — 금지형을 막으니 자기 행동
 * 보고로. 금지 목록을 늘리는 싸움이라 서버에서 한 겹 더 막는다.
 */
class LimitationsFilterTest {

	@Nested
	@DisplayName("버리는 것 — 사장님이 읽고 할 일이 없다")
	class Dropped {

		@Test
		@DisplayName("자기 행동 보고 (AI-06 에서 실제로 나왔다)")
		void selfReport() {
			assertThat(LimitationsFilter.clean(List.of(
					"계산된 수치 외의 숫자를 사용하지 않았습니다.",
					"미래의 전망을 예측하지 않았습니다.")))
					.isEmpty();
		}

		@Test
		@DisplayName("규칙을 그대로 옮긴 명령문")
		void copiedRules() {
			assertThat(LimitationsFilter.clean(List.of(
					"확정 수치·시점에 없는 숫자와 날짜를 만들지 마라.",
					"앞으로의 전망을 예측하지 마라.")))
					.isEmpty();
		}

		@Test
		@DisplayName("명사형으로 끝낸 보고")
		void nominalSelfReport() {
			assertThat(LimitationsFilter.clean(List.of("원인이나 개선안을 추측하거나 언급하지 않음")))
					.isEmpty();
		}

		@Test
		@DisplayName("아무 답변에나 붙는 일반론")
		void platitude() {
			assertThat(LimitationsFilter.clean(List.of(
					"계획의 안전성은 여러 요소에 따라 달라질 수 있습니다.",
					"상황에 따라 다를 수 있습니다.")))
					.isEmpty();
		}
	}

	@Nested
	@DisplayName("남기는 것 — 사장님이 읽고 할 일이 있다")
	class Kept {

		@Test
		@DisplayName("무엇이 없어서 말하지 못했는지")
		void realLimitation() {
			List<String> kept = LimitationsFilter.clean(List.of(
					"카드를 아직 넣지 않아 원인을 나눌 수 없습니다.",
					"미분류 거래 3건은 반영되지 않았습니다."));

			assertThat(kept).hasSize(2);
		}

		@Test
		@DisplayName("외부 자료의 한계 (BR-045 가 표시를 의무로 둔다)")
		void externalLimitation() {
			String line = "외부 상권 자료는 지역 합계만 제공하고 점포별 분포를 제공하지 않습니다. "
					+ "평균 대비 비교는 가능하지만 상위 몇 퍼센트인지는 알 수 없습니다.";

			assertThat(LimitationsFilter.clean(List.of(line))).containsExactly(line);
		}

		@Test
		@DisplayName("쓸모 있는 것과 없는 것이 섞이면 쓸모 있는 것만 남는다")
		void mixed() {
			assertThat(LimitationsFilter.clean(List.of(
					"미분류 거래 3건은 반영되지 않았습니다.",
					"미래의 전망을 예측하지 않았습니다.")))
					.containsExactly("미분류 거래 3건은 반영되지 않았습니다.");
		}
	}

	@Nested
	@DisplayName("경계")
	class Edges {

		@Test
		@DisplayName("빈 목록·null 을 그대로 견딘다")
		void emptyInput() {
			assertThat(LimitationsFilter.clean(null)).isEmpty();
			assertThat(LimitationsFilter.clean(List.of())).isEmpty();
		}

		@Test
		@DisplayName("빈 문장을 지운다")
		void blankLines() {
			assertThat(LimitationsFilter.clean(List.of("", "   "))).isEmpty();
		}

		@Test
		@DisplayName("문장을 고쳐 쓰지 않는다 — 버리거나 두거나 둘 중 하나다")
		void neverRewrites() {
			String line = "미분류 거래 3건은 반영되지 않았습니다.";

			assertThat(LimitationsFilter.clean(List.of(line))).containsExactly(line);
		}
	}
}
