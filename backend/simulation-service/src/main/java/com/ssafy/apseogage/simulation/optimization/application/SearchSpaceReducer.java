package com.ssafy.apseogage.simulation.optimization.application;

import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.domain.CardMonthScore;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Track B 탐색공간 축소 포트(AI-003, {@code AI-I04}
 * — {@code docs/api-spec/internal/ai.md}, Spec 2026-09-14-ai003-track-b-search-reduction).
 *
 * <p>AI Service 미연동·타임아웃·5xx·최종 재검증 실패는 전부 {@link Reduction#applied()}{@code
 * =false}로 흡수한다 — 호출자는 실패 종류를 구분할 필요 없이 이 플래그 하나만 보고 원본
 * 탐색공간(Track A 전수 탐색)으로 강등한다(FR-AI-013, fail-closed). 이 인터페이스는 예외를
 * 던지지 않는다.
 */
public interface SearchSpaceReducer {

	/**
	 * @param profileType 운영 유형 — 점수 정규화 기준을 가른다
	 * @param rankedMonthsByCard 원본 탐색공간. 잠금·{@code USER_SELECTED} 카드는 포함하지 않는다
	 *     (그 카드들은 AI가 건드릴 수 없으므로 애초에 보내지 않는다)
	 * @param scoresByCard {@code rankedMonthsByCard}와 같은 키 집합. (카드, 월) 단독 배치 점수
	 * @param targetN 목표 조합 수. Backend가 정한다 — AI가 정하지 않는다(제1원칙, NFR-013)
	 * @param floorN 다양성 하한
	 */
	record ReductionRequest(
			OperatingPolicy.ProfileType profileType,
			Map<String, List<YearMonth>> rankedMonthsByCard,
			Map<String, Map<YearMonth, CardMonthScore>> scoresByCard,
			long targetN,
			long floorN) {
	}

	/**
	 * @param reducedMonthsByCard {@code applied=true}일 때만 의미 있다. 원본의 부분집합이며
	 *     카드별 순서(점수 내림차순)를 유지한다
	 * @param rounds 실제로 돈 라운드 수. {@code optimization_run.reduction_rounds}에 그대로
	 *     저장된다. 미적용이면 0
	 * @param applied 이 축소를 그대로 써도 되는지. {@code false}면 호출자는 원본 공간을 쓴다
	 */
	record Reduction(Map<String, List<YearMonth>> reducedMonthsByCard, int rounds, boolean applied) {

		private static final Reduction NOT_APPLIED = new Reduction(Map.of(), 0, false);

		public static Reduction notApplied() {
			return NOT_APPLIED;
		}
	}

	/**
	 * 라운드가 끝날 때마다 알림을 받는다(AI-012,
	 * Spec 2026-09-15-ai012-reduction-progress-streaming). {@code AI-I04}가 SSE로
	 * {@code round_completed} 이벤트를 낼 때마다 호출된다 — 호출자는 이걸로
	 * {@code JOB-01}의 {@code phase=REDUCING} 진행률을 채운다.
	 *
	 * <p><b>진행 알림 실패가 축소 자체를 실패시키지 않는다.</b> 이 콜백은 부가
	 * 정보를 전달할 뿐이다 — 예외를 던지면 안 된다(구현체가 책임진다).
	 *
	 * <p><b>단계 경계도 여기로 알린다.</b> 축소를 타는지는 {@code N > targetN}을 아는
	 * {@link OptimizationJobExecutor}만 판정할 수 있어서, 호출자(Worker)는 미리 알 수 없다.
	 * 그래서 {@code JOB-01}의 {@code phase}를 {@code PREPARING → REDUCING → CALCULATING}
	 * 순서로 넘기는 신호를 이 리스너가 함께 나른다(REVIEW HIGH-1 정정).
	 */
	@FunctionalInterface
	interface RoundProgressListener {

		/** 아무 것도 하지 않는다. 진행 알림이 필요 없는 호출자(Track A 등)가 쓴다. */
		RoundProgressListener NO_OP = (round, totalRounds, remainingN) -> { };

		void onRoundCompleted(int round, int totalRounds, long remainingN);

		/**
		 * 축소를 실제로 시작한다 — {@code N > targetN}이고 리듀서가 붙어 있을 때만 불린다.
		 * 라운드 상한을 아는 리듀서 구현이 부른다.
		 *
		 * @param totalRounds 이 축소가 돌 라운드 상한
		 */
		default void onReductionStarted(int totalRounds) {
		}

		/**
		 * 축소 구간이 끝나고 전수 탐색이 시작된다. <b>축소를 건너뛰었거나 실패했어도 불린다</b>
		 * — 호출자가 단계를 {@code CALCULATING}으로 되돌리는 지점이다. 이 신호가 없으면
		 * 탐색이 도는 내내 화면에 "AI가 후보 줄이는 중"이 남는다.
		 */
		default void onSearchStarted() {
		}
	}

	Reduction reduce(ReductionRequest request, RoundProgressListener progressListener);
}
