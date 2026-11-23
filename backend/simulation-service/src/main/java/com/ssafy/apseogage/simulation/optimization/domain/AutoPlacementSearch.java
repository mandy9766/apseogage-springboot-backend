package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.KeepReserveCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.MaxRevenueCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.PlacementAssignment;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

/**
 * 전수 탐색 실행기(BE-033 Spec §구현범위 1·4·7). 주어진 (카드 × 허용월) 후보 공간을
 * {@link RankSumEnumerator} 순서로 돌며 {@link CandidateEvaluator}로 평가하고
 * {@link LexicographicRanking}으로 순위를 매긴다.
 *
 * <p><b>이 클래스는 탐색공간을 줄이지 않는다.</b> 호출자가 이미 줄인(또는 안 줄인) 허용월
 * 목록을 넣으면 그 공간을 끝까지(또는 예산 내에서) 전수 탐색한다. 그래서 같은 클래스가
 * Track A(원본 공간)와 Track B(AI-003이 줄인 공간) 양쪽에 쓰인다 — 두 트랙의 차이는
 * "무엇을 전수 탐색하느냐"일 뿐 "어떻게 탐색하느냐"는 같다. {@code reduced=true}로 부르면
 * 결과 상태를 {@code BEST_IN_REDUCED}로 표시한다(FR-AI-009 — 최적이라 부르지 않는다).
 *
 * <p>{@code MAX_REVENUE}는 {@code baselineRevenue}·{@code baselineOperatingExpense}가 있을 때만
 * 순위를 낸다({@link PlannedRevenueCalculator}). 프로덕션은 이 값이 항상 {@code null}이라(OQ-036)
 * 실제로는 유효 후보 0건(INFEASIBLE에 가까운 상태이나, 이 클래스는 "계산 불가"와 "하드 제약
 * 불만족"을 구분하지 않고 둘 다 순위에서 제외한다 — 호출자가 {@code evaluatedCandidates}로
 * 원인을 구분한다)이 된다. 테스트에서 목업 값을 주면 정상 동작한다.
 *
 * <p><b>BE-035 — 한 번의 탐색에서 두 관점을 모두 수집한다.</b> {@code MAX_REVENUE} 축은 정책과
 * 무관하게 계산되므로 분모만 있으면 {@code rankedMaxRevenueCandidates}를 함께 채운다.
 * {@code KEEP_RESERVE} 축은 유보 비율이 있어야 한다 — V8({@code V8_20260924})은 두 유형 모두 비율을
 * 받으므로 실행 정책과 무관하게 채우고, V6·V7의 {@code MAX_REVENUE}(비율 null)만 비운다
 * (FR-SCN-027, Spec 2026-09-24-search-v2-reduction-and-top10-ranking §6). 저장된 데이터로 계산 가능한
 * 축만 계산한다(0원·추정 금지, BR-007).
 *
 * <p><b>관점별 상위 {@value #TOP_K}개만 들고 다닌다.</b> {@link LexicographicRanking}의 순서가 전순서라
 * 어느 시점의 {@value #TOP_K}등보다 나쁜 후보는 끝까지 그 안에 들 수 없다 — 즉시 버려도 전체를 정렬해
 * 자른 것과 같다.
 */
public final class AutoPlacementSearch {

	private AutoPlacementSearch() {
	}

	/**
	 * @param fixedCards 잠금·{@code USER_SELECTED} 카드 — 모든 후보에서 동일하다
	 * @param rankedMonthsByCard {@code AUTO_PLACED} 카드 ID -&gt; 점수 내림차순 정렬된 허용월.
	 *     {@link RankSumEnumerator}에 그대로 전달된다
	 * @param effectsByCard {@code AUTO_PLACED} 카드 ID -&gt; 효과 목록. {@code rankedMonthsByCard}와
	 *     키 집합이 같아야 한다
	 * @param baselineInput 카드 효과가 없는 순수 Twin 12개월 입력
	 * @param latestCoveredMonth 평가 기간의 마지막 달(기준월+11)
	 * @param policy 운영 유형 정책
	 * @param baselineRevenue V6 목표선·매출 나비효과의 분모. 없으면 {@code null}
	 * @param baselineNetCashflow V7 목표선의 분모(음수 가능). 없으면 {@code null}. 잠금·
	 *     {@code USER_SELECTED} 카드까지 반영하고 {@code AUTO_PLACED} 카드는 뺀 값이다(BE-047)
	 * @param baselineOperatingExpense 지출 나비효과의 분모. 없으면 {@code null}
	 * @param storeReserveWish 사업장 희망 잔액
	 * @param reduced {@code true}면 이 입력이 AI-003이 이미 줄인 공간이라는 뜻 — 결과 상태를
	 *     {@code BEST_IN_REDUCED}로 표시한다
	 * @param timeBudgetExceeded 예산 소진 여부를 매 후보마다 확인한다. 실제 서비스에서는 60초
	 *     벽시계 기준, 테스트에서는 호출 횟수 기준 등 원하는 대로 주입한다 — 이 클래스는 시간을
	 *     직접 재지 않는다(결정론은 계산 자체가 아니라 이 판정 시점에만 영향을 준다)
	 */
	public record Input(
			List<ResolvedCard> fixedCards,
			Map<String, List<YearMonth>> rankedMonthsByCard,
			Map<String, List<com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot>> effectsByCard,
			MonthlyProjectionInput baselineInput,
			YearMonth latestCoveredMonth,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			List<Money> baselineNetCashflow,
			Map<YearMonth, Money> baselineOperatingExpense,
			Money storeReserveWish,
			boolean reduced,
			BooleanSupplier timeBudgetExceeded,
			Map<String, com.ssafy.apseogage.simulation.card.domain.CardSnapshot> scheduleCards) {

		/** {@code scheduleCards} 없이 부르는 자리(반복 배치 일정이 없는 기존 호출) 용 편의 생성자. */
		public Input(List<ResolvedCard> fixedCards, Map<String, List<YearMonth>> rankedMonthsByCard,
				Map<String, List<com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot>> effectsByCard,
				MonthlyProjectionInput baselineInput, YearMonth latestCoveredMonth, OperatingPolicy policy,
				List<Money> baselineRevenue, List<Money> baselineNetCashflow,
				Map<YearMonth, Money> baselineOperatingExpense,
				Money storeReserveWish, boolean reduced, BooleanSupplier timeBudgetExceeded) {
			this(fixedCards, rankedMonthsByCard, effectsByCard, baselineInput, latestCoveredMonth, policy,
					baselineRevenue, baselineNetCashflow, baselineOperatingExpense, storeReserveWish,
					reduced, timeBudgetExceeded, Map.of());
		}

		public Input {
			Objects.requireNonNull(policy, "policy");
		}
	}

	/**
	 * @param resultState {@code OPTIMAL}(전수 완료, 미축소) / {@code BEST_IN_REDUCED}(전수 완료,
	 *     축소됨) / {@code BEST_SO_FAR}(예산 소진) / {@code INFEASIBLE}(유효 후보 0건)
	 * @param generatedCandidates 열거된 조합 수(FR-OPT-002)
	 * @param evaluatedCandidates 카드 효과 전개까지 성공해 실제로 평가한 수
	 * @param rejectedByConstraint Hard Constraint(Cash Gap) 위반으로 제거된 수
	 * @param rankedCandidates {@code KEEP_RESERVE} 상위 최대 {@value #TOP_K}개, 순위순(BE-035). 유보 비율이
	 *     없으면(V6·V7 {@code MAX_REVENUE}) 또는 {@code goalEvaluable} 후보가 하나도 없으면 빈 리스트
	 * @param rankedMaxRevenueCandidates {@code MAX_REVENUE} 상위 최대 {@value #TOP_K}개, 순위순(BE-035).
	 *     {@code baselineRevenue}·{@code baselineOperatingExpense}(OQ-036)가 있으면 실행 정책과 무관하게
	 *     채워진다
	 * @param searchComplete 대상 공간을 끝까지 봤는지
	 * @param lockedCardConstraints {@code resultState=INFEASIBLE}일 때만 채운다(BE-034
	 *     §구현범위 5, FR-OPT-010, OQ-044) — 모든 후보에 공통으로 들어간 잠금·직접 선택 카드의
	 *     고정 조건을 {@code "{제약종류}({카드명} {실행월})"} 형식 문자열로, 카드 오름차순 →
	 *     실행월 오름차순으로 정렬해 담는다(예: {@code "FIXED_CARD_DATE(직원 채용 10월)"}). 이
	 *     조합 전체가 전수 탐색됐는데도 유효 후보가 없었다는 뜻이라 "이 카드들의 고정 조건이
	 *     충돌 원인"이라고 말할 수 있다. {@code ResolvedCard.title()}이 {@code null}이면(호출자가
	 *     제목을 모르면) cardId로 대신한다. {@code minimumRelaxations}("뭘 풀면 가능해지는지")는
	 *     OQ-044로 MVP 제외가 확정돼 이 클래스가 값을 만들지 않는다 — 역산에는 별도 탐색이
	 *     필요하고 그건 폐기된 BE-036의 몫이었다.
	 */
	public record Result(
			OptimizationResultState resultState,
			int generatedCandidates,
			int evaluatedCandidates,
			int rejectedByConstraint,
			List<KeepReserveCandidate> rankedCandidates,
			List<MaxRevenueCandidate> rankedMaxRevenueCandidates,
			boolean searchComplete,
			List<String> lockedCardConstraints) {

		public Result {
			rankedCandidates = List.copyOf(rankedCandidates);
			rankedMaxRevenueCandidates = List.copyOf(rankedMaxRevenueCandidates);
			lockedCardConstraints = List.copyOf(lockedCardConstraints);
		}
	}

	/**
	 * BE-035 §구현범위 2·4 — 두 관점 순위에서 추천안·선정 근거를 조립한 영속화
	 * 대상 후보 하나. {@link com.ssafy.apseogage.simulation.optimization.application
	 * .OptimizationJobExecutor#selectForPersistence}가 만든다 — 이 레코드 자체는 domain 에 둬서
	 * {@code JdbcOptimizationRunRepository}(infrastructure)가 application 계층을 몰라도 되게 한다.
	 *
	 * @param candidateId 배정 식별자 — 같은 배치면 두 관점에서 같은 값이다(중복 배치 판정에 쓴다)
	 * @param perspective {@code KEEP_RESERVE} | {@code MAX_REVENUE}
	 * @param rankNo 그 관점 안에서의 순위(1부터)
	 * @param isDuplicate 2026-09-24부터 항상 {@code false} — 유형 안 지표 동일 묶음을 폐기했다(배치가
	 *     다르면 다른 안). 컬럼 호환을 위해 필드만 남긴다
	 * @param selected 추천안 여부 — 관점별 {@code rankNo == 1}
	 * @param duplicateAcrossProfiles 두 관점의 1등이 같은 배치임. 두 1등 행 모두에 표시하고 둘 다 남긴다
	 * @param selectionReason Backend 가 저장된 숫자로 결정론적으로 만든 문장(§구현범위 4, BR-013)
	 * @param goalEvaluation 저장 대상 후보 전부(관점별 최대 {@value #TOP_K}개)에 채운다 — OPT-02
	 *     {@code plans[]}가 모두 {@code simulationResultId}를 가져야 한다(2026-09-24). 평가에 실패하면
	 *     {@code null}이고 {@code simulation_result_id}는 비운다
	 */
	public record PersistableCandidate(
			String candidateId,
			String perspective,
			int rankNo,
			boolean isDuplicate,
			boolean selected,
			boolean duplicateAcrossProfiles,
			String selectionReason,
			List<PlacementAssignment> assignments,
			com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation goalEvaluation) {

		public PersistableCandidate {
			Objects.requireNonNull(candidateId, "candidateId");
			Objects.requireNonNull(perspective, "perspective");
			Objects.requireNonNull(selectionReason, "selectionReason");
			assignments = List.copyOf(assignments);
		}

		/** 두 관점 1등이 같은 배치일 때의 복사본 — 추천안 지위는 그대로 둔다. */
		public PersistableCandidate withDuplicateAcrossProfiles() {
			return new PersistableCandidate(candidateId, perspective, rankNo, isDuplicate, selected,
					true, selectionReason, assignments, goalEvaluation);
		}

		/** {@code goalEvaluation}만 바꾼 복사본. */
		public PersistableCandidate withGoalEvaluation(
				com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation goalEvaluation) {
			return new PersistableCandidate(candidateId, perspective, rankNo, isDuplicate, selected,
					duplicateAcrossProfiles, selectionReason, assignments, goalEvaluation);
		}
	}

	/**
	 * 관점별로 들고 다니는 후보 수 — OPT-02 {@code plans[]} 관점당 상한과 같다(FR-OPT-008).
	 *
	 * <p>예전에는 1만 개였다(허용오차 밴드를 통째로 담으려고). 밴딩을 폐기하면서 순위가 전순서가 되어
	 * 보여줄 개수만 들고 있으면 된다(2026-09-24). 후보 1개 ≈ 1.1KB 실측이라 두 관점 합쳐도 약 22KB다.
	 */
	static final int TOP_K = 10;

	/** 람다가 갱신할 카운터. 지역 변수는 effectively final 이라 담을 수 없다. */
	private static final class Tally {
		private int generated;
		private int evaluated;
		private int rejected;
		private boolean searchComplete = true;
	}

	public static Result run(Input input) {
		Objects.requireNonNull(input, "input");
		// 지키기형 목표선은 유보 비율로 그린다 — 비율이 없는 V6·V7 MAX_REVENUE 는 이 축을 모으지 못한다.
		boolean collectKeepReserve = input.policy().reserveRatio() != null;

		// 조합을 모아두지 않는다. 열거기가 하나씩 밀어주고 여기서 바로 평가한 뒤 버린다 —
		// 살아 있는 조합은 항상 하나다. 예전에는 조합 전체를 List 로 모았고, 2026-09-18 실측에서
		// 카드 6장 × 허용월 8개(26만 조합)가 예산 검사에 닿기도 전에 OutOfMemoryError 로 죽었다.
		// 카운터·수집 목록은 람다가 잡을 수 있도록 홀더에 모은다.
		Tally tally = new Tally();
		// 유효 후보를 전부 들고 있지 않는다 — 관점별 상위 TOP_K 개만 유지한다. 맨 앞 = 그중 가장 나쁜 것.
		// 버림 순서는 순위의 역순 그 자체다 — 둘이 다르면 순위권 후보가 먼저 버려진다.
		PriorityQueue<KeepReserveCandidate> keepReserveHeap =
				new PriorityQueue<>(LexicographicRanking.KEEP_RESERVE_ORDER.reversed());
		PriorityQueue<MaxRevenueCandidate> maxRevenueHeap =
				new PriorityQueue<>(LexicographicRanking.MAX_REVENUE_ORDER.reversed());

		// A repeated pattern may have no start that keeps every occurrence within allowed months.
		// That is a normal infeasible search, not a malformed enumerator request — RankSumEnumerator
		// throws on an empty per-card month list, so this case must never reach it.
		boolean anyCardHasNoAllowedMonth = input.rankedMonthsByCard().values().stream().anyMatch(List::isEmpty);
		if (!anyCardHasNoAllowedMonth) {
			RankSumEnumerator.forEach(input.rankedMonthsByCard(), assignment -> {
				if (input.timeBudgetExceeded().getAsBoolean()) {
					tally.searchComplete = false;
					return false; // 예산 소진·취소 — 열거를 즉시 멈춘다
				}
				tally.generated++;

				List<ResolvedCard> cards = new ArrayList<>(input.fixedCards());
				for (Map.Entry<String, YearMonth> e : assignment.entrySet()) {
					// title=null — 이 조합의 AUTO_PLACED 배정은 conflicts 생성 대상이 아니다
					// (그건 input.fixedCards()만 쓴다). CandidateEvaluator도 title을 쓰지 않는다.
					cards.add(new ResolvedCard(
							e.getKey(), null, input.effectsByCard().get(e.getKey()),
							input.scheduleCards().containsKey(e.getKey())
									? PlacementSchedule.at(input.scheduleCards().get(e.getKey()), e.getValue())
									: List.of(e.getValue())));
				}

				CandidateEvaluator.CandidateResult result = CandidateEvaluator.evaluate(
						cards, input.baselineInput(), input.latestCoveredMonth(), input.policy(),
						input.baselineRevenue(), input.baselineNetCashflow(), input.baselineOperatingExpense(),
						input.storeReserveWish());

				if (!result.expansionResolved()) {
					return true; // 계산 불가 — 생성 수엔 잡히지만 평가·순위 대상은 아니다
				}
				tally.evaluated++;
				if (!result.hardConstraintSatisfied()) {
					tally.rejected++;
					return true;
				}

				// 숫자(1·2순위)만으로 탈락이 정해지면 배정 목록·ID 문자열을 만들지 않는다 — 후보 1개
				// ≈ 1.1KB 중 ID 472B·배정 376B 가 이 둘이다(2026-09-24 실측). 숫자가 같을 때만 배정
				// 순서로 가려야 하므로 그때 만든다.
				List<PlacementAssignment> placements = null;
				String id = null;
				if (collectKeepReserve && result.goalEvaluable()) {
					int numbers = keepReserveHeap.size() < TOP_K ? -1
							: compareKeepReserveNumbers(result.shortfallTotal(), result.minimumCashBuffer(),
									keepReserveHeap.peek());
					if (numbers <= 0) {
						placements = placementsOf(assignment);
						id = assignmentKey(assignment);
						KeepReserveCandidate candidate = new KeepReserveCandidate(
								id, result.shortfallTotal(), result.shortfallMonthCount(), result.minimumCashBuffer(),
								placements);
						if (numbers < 0
								|| LexicographicRanking.KEEP_RESERVE_ORDER.compare(candidate, keepReserveHeap.peek()) < 0) {
							keepReserveHeap.add(candidate);
							if (keepReserveHeap.size() > TOP_K) {
								keepReserveHeap.poll();
							}
						}
					}
				}
				if (result.revenueResolved()) {
					int numbers = maxRevenueHeap.size() < TOP_K ? -1
							: compareMaxRevenueNumbers(result.plannedRevenueTotal(), result.minimumCashBuffer(),
									maxRevenueHeap.peek());
					if (numbers <= 0) {
						if (placements == null) {
							placements = placementsOf(assignment);
							id = assignmentKey(assignment);
						}
						MaxRevenueCandidate candidate = new MaxRevenueCandidate(
								id, result.plannedRevenueTotal(), result.plannedOperatingResult(),
								result.minimumCashBuffer(), placements);
						if (numbers < 0
								|| LexicographicRanking.MAX_REVENUE_ORDER.compare(candidate, maxRevenueHeap.peek()) < 0) {
							maxRevenueHeap.add(candidate);
							if (maxRevenueHeap.size() > TOP_K) {
								maxRevenueHeap.poll();
							}
						}
					}
				}
				return true;
			});
		}

		// PriorityQueue 의 순회 순서는 정렬이 아니다 — 옮긴 뒤 반드시 순위순으로 다시 정렬한다.
		List<KeepReserveCandidate> keepReserveCandidates = new ArrayList<>(keepReserveHeap);
		List<MaxRevenueCandidate> maxRevenueCandidates = new ArrayList<>(maxRevenueHeap);

		int generated = tally.generated;
		int evaluated = tally.evaluated;
		int rejected = tally.rejected;
		boolean searchComplete = tally.searchComplete;

		// 유효 후보가 있는 관점이 하나라도 있으면 INFEASIBLE 이 아니다(FR-OPT-010, 2026-09-24 사용자 결정 (a)).
		// V8 MAX_REVENUE 실행에 매출·운영비가 없으면(OQ-036) 최고 매출형 목록만 비고 지키기형 상위 10개는
		// 그대로 낸다 — 예전처럼 실행 정책 관점만 보면 이미 모은 지키기형 목록까지 버리고 "답 없음"이 됐다.
		// 두 관점이 모두 비면(예: V6·V7 MAX_REVENUE 에 매출 없음) 지금처럼 INFEASIBLE 이다.
		boolean feasible = !keepReserveCandidates.isEmpty() || !maxRevenueCandidates.isEmpty();
		if (!feasible) {
			// 끝까지 봤을 때만 INFEASIBLE 이다 — 그때만 "이 조건으로는 불가능하다"를 증명한 것이다.
			// 예산이 모자라 중단했다면 아직 안 본 조합에 답이 있을 수 있으므로 BEST_SO_FAR 다
			// (2026-09-14 사용자 결정). BE-034 의 conflicts 는 INFEASIBLE 일 때만 만들어지므로,
			// 예산 소진에 "이 카드들이 충돌한다"는 틀린 원인이 붙는 것도 이 분기로 함께 막힌다.
			if (!searchComplete) {
				return new Result(OptimizationResultState.BEST_SO_FAR, generated, evaluated, rejected,
						List.of(), List.of(), false, List.of());
			}
			return new Result(OptimizationResultState.INFEASIBLE, generated, evaluated, rejected,
					List.of(), List.of(), true, lockedCardConstraints(input.fixedCards()));
		}

		OptimizationResultState state = !searchComplete
				? OptimizationResultState.BEST_SO_FAR
				: input.reduced() ? OptimizationResultState.BEST_IN_REDUCED : OptimizationResultState.OPTIMAL;

		// 두 목록을 모두 순위화해 돌려준다 — 한쪽이 비어 있으면 빈 리스트 그대로다. 비어 있는 관점은
		// OPT-02 plans[] 에서 0개로 나간다(그 관점은 평가 불가라는 뜻, opt.md OPT-02).
		List<KeepReserveCandidate> rankedKeepReserve = LexicographicRanking.rankKeepReserve(keepReserveCandidates);
		List<MaxRevenueCandidate> rankedMaxRevenue = LexicographicRanking.rankMaxRevenue(maxRevenueCandidates);
		return new Result(
				state, generated, evaluated, rejected, rankedKeepReserve, rankedMaxRevenue, searchComplete,
				List.of());
	}

	/**
	 * {@code "FIXED_CARD_DATE({카드명} {실행월}월)"} 형식으로 변환한다(BE-034 §구현범위 5,
	 * BE-036 폐기 확정 Spec §5 생성 규칙). 카드 오름차순 → 실행월 오름차순으로 정렬한다 —
	 * 같은 입력이면 항상 같은 순서여야 한다(NFR-002). 한 카드의 실행월이 여럿이면 가장 이른
	 * 달만 쓴다({@code title()}이 곧 그 카드 전체를 가리키므로 회차마다 중복 나열하지 않는다).
	 */
	private static List<String> lockedCardConstraints(List<ResolvedCard> fixedCards) {
		return fixedCards.stream()
				.sorted(Comparator.comparing(ResolvedCard::cardId))
				.map(card -> {
					String label = card.title() != null ? card.title() : card.cardId();
					String month = card.executionMonths().stream()
							.min(Comparator.naturalOrder())
							.map(m -> m.getMonthValue() + "월")
							.orElse("");
					return "FIXED_CARD_DATE(" + label + " " + month + ")";
				})
				.toList();
	}

	/**
	 * {@link LexicographicRanking#KEEP_RESERVE_ORDER}의 숫자 기준(1·2순위)만 비교한다. 음수면 새 후보가
	 * 더 좋고, 0이면 배정 순서로 가려야 한다.
	 */
	private static int compareKeepReserveNumbers(Money shortfallTotal, Money minimumCashBuffer,
			KeepReserveCandidate other) {
		int cmp = shortfallTotal.compareTo(other.shortfallTotal());
		return cmp != 0 ? cmp : other.minimumCashBuffer().compareTo(minimumCashBuffer);
	}

	/** {@link LexicographicRanking#MAX_REVENUE_ORDER}의 숫자 기준(1·2순위)만 비교한다. 규약은 위와 같다. */
	private static int compareMaxRevenueNumbers(Money plannedRevenueTotal, Money minimumCashBuffer,
			MaxRevenueCandidate other) {
		int cmp = other.plannedRevenueTotal().compareTo(plannedRevenueTotal);
		return cmp != 0 ? cmp : other.minimumCashBuffer().compareTo(minimumCashBuffer);
	}

	private static List<PlacementAssignment> placementsOf(Map<String, YearMonth> assignment) {
		return assignment.entrySet().stream()
				.map(e -> new PlacementAssignment(e.getKey(), e.getValue()))
				.toList();
	}

	/** 감사용 후보 식별자 — 실제 저장 시 {@code optimization_candidate.candidate_no} 등으로 대체된다. */
	private static String assignmentKey(Map<String, YearMonth> assignment) {
		return assignment.entrySet().stream()
				.sorted(Map.Entry.comparingByKey())
				.map(e -> e.getKey() + "=" + e.getValue())
				.reduce((a, b) -> a + "," + b)
				.orElse("");
	}

	/**
	 * 탐색공간 크기 {@code N = Π(카드별 허용월 수)}(FR-OPT-002/003). 잠긴 카드는 이 맵에 넣지 않는다.
	 *
	 * <p><b>큰 입력에서는 셀 수 없다.</b> 카드 18장이 각각 12개월이면 {@code 12¹⁸} 이라 이미
	 * {@code long} 을 넘고, 최대 부하인 20장이면 {@code 12²⁰ ≈ 38해} 로 한계의 416배다 —
	 * {@code ArithmeticException} 을 던진다. 조용히 음수로 감기면 "100만 이하네"로 오판해 38해
	 * 개를 전수 탐색하려 들기 때문에 일부러 터뜨린다.
	 *
	 * <p>그래서 <b>"상한을 넘었나"를 묻고 싶을 뿐이라면 이 메서드를 쓰지 않는다</b> —
	 * {@link #exceeds}가 그 질문에 오버플로 없이 답한다. 이 메서드는 실제 크기를 기록·표시해야
	 * 하는 곳(감사 로그 등)에만 쓴다.
	 */
	public static long searchSpaceSize(Map<String, List<YearMonth>> rankedMonthsByCard) {
		long n = 1;
		for (List<YearMonth> months : rankedMonthsByCard.values()) {
			n = Math.multiplyExact(n, months.size());
		}
		return n;
	}

	/**
	 * {@code N > limit} 인가. <b>정확한 {@code N} 을 만들지 않으므로 오버플로가 없다.</b>
	 *
	 * <p>곱하다가 상한을 넘는 순간 멈춘다. 카드 20장 × 12개월이라도 {@code limit} 이 100만이면
	 * 여섯 번째 카드에서 2,985,984 가 되어 결론이 나고, 나머지 14장은 곱하지 않는다 — 중간값이
	 * 300만을 넘지 않으니 {@code long} 한계 근처에도 가지 않는다.
	 *
	 * <p>곱하기 전에 {@code n > limit / k} 로 미리 판정하는 것이 핵심이다. 먼저 곱하고 비교하면
	 * 그 곱에서 넘칠 수 있다. 정수 나눗셈이라 보수적으로 동작한다 — {@code limit=100, k=3} 이면
	 * {@code limit/k=33} 이고, {@code n=34} 는 {@code 34×3=102 > 100} 이라 맞게 걸러진다.
	 *
	 * @param limit 넘었는지 볼 기준({@code n-max}). 음수를 넣지 않는다
	 */
	public static boolean exceeds(Map<String, List<YearMonth>> rankedMonthsByCard, long limit) {
		long n = 1;
		for (List<YearMonth> months : rankedMonthsByCard.values()) {
			int k = months.size();
			if (k == 0) {
				return false; // 놓을 데가 없는 카드가 있으면 조합은 0이다 — 어떤 상한도 넘지 않는다
			}
			if (n > limit / k) {
				return true;
			}
			n *= k;
		}
		return n > limit;
	}
}
