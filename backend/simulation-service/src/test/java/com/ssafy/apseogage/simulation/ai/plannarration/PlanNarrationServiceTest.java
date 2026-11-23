package com.ssafy.apseogage.simulation.ai.plannarration;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.plannarration.application.PlanNarrationFacts;
import com.ssafy.apseogage.simulation.ai.plannarration.application.PlanNarrationService;
import com.ssafy.apseogage.simulation.ai.plannarration.application.PlanNarrator;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanFacts;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanNarration;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link PlanNarrationService} — {@code AI-005} 추천안 설명의 생성·검증·폐기
 * ({@code S15P21A308-296}).
 *
 * <p>이 테스트가 지키는 것은 <b>내보내지 않는 쪽</b>이다. 문장이 잘 나오는 것보다 근거
 * 없는 문장이 나가지 않는 것이 이 기능의 요구사항이다 ({@code FR-AI-010}).
 */
class PlanNarrationServiceTest {

	private static final LocalDate BASE_MONTH = LocalDate.of(2026, 9, 1);

	/** 확정 수치 — 이 두 값만 인용할 수 있다. */
	private static final long MINIMUM_BALANCE = 1_420_000L;
	private static final long SAFETY_MARGIN = -1_580_000L;

	private static final PlanFacts PLAN = new PlanFacts(
			"cnd_keep_1", "KEEP_RESERVE", "지키기형 추천",
			List.of("장비 구매 실행 2026-12로 배치"),
			List.of("직원 채용 유지(잠금)"),
			MINIMUM_BALANCE, SAFETY_MARGIN, null);

	private static PlanNarrationService service(PlanNarrator narrator) {
		return new PlanNarrationService(
				Optional.ofNullable(narrator),
				new PlanNarrationFacts(),
				new SummaryVerifier(new FigureExtractor()),
				new SafetyPolicyGuard());
	}

	/** 확정 수치만 인용하는 정상 응답. */
	private static PlanNarrator grounded() {
		return safe -> new PlanNarrator.Draft(
				"장비 구매가 2026-12로 미뤄지는 대신 최저 잔액이 1,420,000원으로 유지됩니다.",
				List.of("장비 구매 계약을 2026-12로 조정합니다.", "직원 채용 일정은 그대로 진행합니다."));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("정상 흐름")
	class Happy {

		@Test
		@DisplayName("확정 수치만 인용한 설명은 통과한다")
		void groundedPasses() {
			Map<String, PlanNarration> made = service(grounded()).narrate(List.of(PLAN), BASE_MONTH);

			assertThat(made).containsKey("cnd_keep_1");
			PlanNarration n = made.get("cnd_keep_1");
			assertThat(n.tradeOff()).contains("1,420,000원");
			assertThat(n.actions()).hasSize(2);
		}

		@Test
		@DisplayName("숫자가 하나도 없는 Trade-off 도 통과한다 — 근거는 금액이 아니라 배치다")
		void figureFreeTradeOffPasses() {
			PlanNarrator plain = safe -> new PlanNarrator.Draft(
					"장비 구매가 미뤄지는 대신 직원 채용 일정은 그대로 유지됩니다.",
					List.of("장비 구매 계약 시점을 조정합니다."));

			assertThat(service(plain).narrate(List.of(PLAN), BASE_MONTH))
					.as("여기서 숫자를 요구하면 모델이 쓸 필요 없는 금액을 끼워 넣고, "
							+ "그 금액이 폐기 확률만 올린다 — AI-15 의 passed() 규칙을 그대로 쓰지 않는 이유다")
					.containsKey("cnd_keep_1");
		}

		@Test
		@DisplayName("같은 배치를 가리키는 두 관점은 같은 문장을 쓴다 — 두 번 만들지 않는다")
		void sameBatchSharesOneSentence() {
			PlanFacts other = new PlanFacts(
					"cnd_revenue_1", "MAX_REVENUE", "최고 매출형 추천",
					PLAN.changes(), PLAN.kept(), MINIMUM_BALANCE, SAFETY_MARGIN, null);

			int[] calls = {0};
			PlanNarrator counting = safe -> {
				calls[0]++;
				return grounded().narrate(safe);
			};

			Map<String, PlanNarration> made =
					service(counting).narrate(List.of(PLAN, other), BASE_MONTH);

			assertThat(calls[0])
					.as("같은 것을 두 문장으로 다르게 설명하면 사용자는 제안 두 개로 읽는다")
					.isEqualTo(1);
			assertThat(made.get("cnd_keep_1")).isEqualTo(made.get("cnd_revenue_1"));
		}
	}

	@Nested
	@DisplayName("폐기")
	class Discarded {

		@Test
		@DisplayName("확정 수치에 없는 금액을 쓰면 두 필드가 모두 빈다")
		void ungroundedFigureDiscardsBoth() {
			PlanNarrator lying = safe -> new PlanNarrator.Draft(
					// 확정 수치에 없는 값이다.
					"추가 비용 9,999,999원이 듭니다.",
					List.of("장비 구매 계약을 2026-12로 조정합니다."));

			assertThat(service(lying).narrate(List.of(PLAN), BASE_MONTH))
					.as("tradeOff 만 버리고 actions 를 남기면 감수할 점을 모르는 채 행동만 읽는다")
					.isEmpty();
		}

		@Test
		@DisplayName("실행 행동에 지어낸 숫자가 있어도 전부 폐기된다")
		void ungroundedFigureInActionsDiscardsBoth() {
			PlanNarrator lying = safe -> new PlanNarrator.Draft(
					"장비 구매가 2026-12로 미뤄집니다.",
					List.of("선급금 3,300,000원을 준비합니다."));

			assertThat(service(lying).narrate(List.of(PLAN), BASE_MONTH)).isEmpty();
		}

		@Test
		@DisplayName("확정 시점에 없는 날짜를 지어내면 폐기된다")
		void inventedDateDiscards() {
			// 이 추천안은 firstCashGapAt 이 null 이다 — 자금 부족이 없다는 뜻이다.
			PlanNarrator lying = safe -> new PlanNarrator.Draft(
					"2027-03-14 에 자금이 부족해집니다.", List.of());

			assertThat(service(lying).narrate(List.of(PLAN), BASE_MONTH)).isEmpty();
		}

		@Test
		@DisplayName("최적이라고 단정하면 폐기된다 (FR-AI-009)")
		void absoluteAssertionDiscards() {
			PlanNarrator absolute = safe -> new PlanNarrator.Draft(
					"이 방법이 최적입니다.", List.of("장비 구매 계약을 조정합니다."));

			assertThat(service(absolute).narrate(List.of(PLAN), BASE_MONTH))
					.as("최종 선택은 사용자가 한다")
					.isEmpty();
		}

		@Test
		@DisplayName("금융상품을 권유하면 폐기된다 (AI-006 안전정책)")
		void productSolicitationDiscards() {
			PlanNarrator soliciting = safe -> new PlanNarrator.Draft(
					"부족분은 대출을 알아보세요.", List.of());

			assertThat(service(soliciting).narrate(List.of(PLAN), BASE_MONTH)).isEmpty();
		}

		@Test
		@DisplayName("AI 호출이 실패하면 설명 없이 넘어간다 — 예외를 올리지 않는다")
		void generationFailureIsSilent() {
			PlanNarrator failing = safe -> {
				throw new SummaryGenerationException("연결 실패");
			};

			assertThat(service(failing).narrate(List.of(PLAN), BASE_MONTH)).isEmpty();
		}
	}

	@Nested
	@DisplayName("만들지 않는 경우")
	class NotAttempted {

		@Test
		@DisplayName("AI Service 미연동이면 조용히 비운다 (FR-AI-013)")
		void withoutNarrator() {
			assertThat(service(null).narrate(List.of(PLAN), BASE_MONTH)).isEmpty();
		}

		@Test
		@DisplayName("바꾸는 것이 없는 후보는 설명하지 않는다")
		void nothingToExplain() {
			PlanFacts unchanged = new PlanFacts(
					"cnd_noop", "KEEP_RESERVE", "지키기형 추천", List.of(), List.of("직원 채용 유지"),
					MINIMUM_BALANCE, SAFETY_MARGIN, null);

			int[] calls = {0};
			PlanNarrator counting = safe -> {
				calls[0]++;
				return grounded().narrate(safe);
			};

			assertThat(service(counting).narrate(List.of(unchanged), BASE_MONTH)).isEmpty();
			assertThat(calls[0]).as("설명할 것이 없으면 모델을 부르지도 않는다").isZero();
		}

		@Test
		@DisplayName("추천안이 하나도 없으면 아무것도 만들지 않는다 (INFEASIBLE)")
		void noPlans() {
			assertThat(service(grounded()).narrate(List.of(), BASE_MONTH)).isEmpty();
		}
	}

	@Nested
	@DisplayName("Safe Context — 주지 않는 것 (Spec 설계 2)")
	class SafeContextBoundary {

		@Test
		@DisplayName("추가 금융비용·일정 지연·신규 부채는 확정 수치에 없다")
		void unmeasuredMetricsAreNotOffered() {
			List<String> codes = new java.util.ArrayList<>();
			PlanNarrator capturing = safe -> {
				safe.metrics().forEach(m -> codes.add(m.code()));
				return grounded().narrate(safe);
			};

			service(capturing).narrate(List.of(PLAN), BASE_MONTH);

			assertThat(codes)
					.as("항상 0 인 미측정값을 주면 모델이 '추가 비용 없이' 라고 쓰고, "
							+ "교차검증은 0 과 0 이 같으니 통과시킨다")
					.containsExactly("PLAN_MINIMUM_BALANCE", "PLAN_SAFETY_MARGIN");
		}
	}

	@Nested
	@DisplayName("길이·개수 상한")
	class Limits {

		@Test
		@DisplayName("실행 행동은 3개까지만 남는다")
		void actionsAreCapped() {
			PlanNarrator many = safe -> new PlanNarrator.Draft(
					"장비 구매가 2026-12로 미뤄집니다.",
					List.of("하나", "둘", "셋", "넷", "다섯"));

			assertThat(service(many).narrate(List.of(PLAN), BASE_MONTH)
					.get("cnd_keep_1").actions()).hasSize(PlanNarration.MAX_ACTIONS);
		}

		@Test
		@DisplayName("500자를 넘는 문장은 자르지 않고 버린다")
		void overlongTradeOffIsDiscardedNotTruncated() {
			String tooLong = "가".repeat(PlanNarration.MAX_TRADE_OFF_LENGTH + 1);
			PlanNarrator verbose = safe -> new PlanNarrator.Draft(tooLong, List.of());

			assertThat(service(verbose).narrate(List.of(PLAN), BASE_MONTH))
					.as("중간에서 끊으면 문장이 반대 뜻으로 읽힐 수 있다")
					.isEmpty();
		}

		@Test
		@DisplayName("빈 문장은 저장하지 않는다")
		void blankIsNotStored() {
			PlanNarrator blank = safe -> new PlanNarrator.Draft("  ", List.of("하나"));

			assertThat(service(blank).narrate(List.of(PLAN), BASE_MONTH)).isEmpty();
		}
	}
}
