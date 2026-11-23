package com.ssafy.apseogage.simulation.optimization.application;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.optimization.domain.PlacementSchedule;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.CauseAttribution;
import com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyGoals;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.optimization.domain.AutoPlacementSearch;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import com.ssafy.apseogage.simulation.optimization.domain.CardEffectExpander;
import com.ssafy.apseogage.simulation.optimization.domain.CardMonthScore;
import com.ssafy.apseogage.simulation.optimization.domain.CardMonthScorer;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.KeepReserveCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.MaxRevenueCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.PlacementAssignment;
import com.ssafy.apseogage.simulation.optimization.domain.SearchSpaceTrimmer;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 저장된 카드({@link CardSnapshot})를 {@link AutoPlacementSearch}가 받는 입력으로 조립하고
 * 실행한다(BE-033 Spec §구현범위 1). Worker(Track B)와 CARD-06 동기 경로(Track A) 양쪽이
 * 이 클래스를 쓴다 — "무엇을 준비하느냐"는 같고 "언제 부르느냐"만 다르기 때문이다.
 *
 * <p>카드를 잠금·{@code USER_SELECTED} 대 {@code AUTO_PLACED}로 나눈다(BR-041). 후자는
 * 허용월마다 {@link CardMonthScorer}로 단독 점수를 매겨 {@link RankSumEnumerator}가 쓸 순서를
 * 만든다(Spec §구현범위 2) — 이 순서 자체가 후보를 제거하지 않는다는 원칙은
 * {@code CardMonthScorer}의 문서를 그대로 따른다.
 */
public final class OptimizationJobExecutor {

	private static final Logger log = LoggerFactory.getLogger(OptimizationJobExecutor.class);

	private OptimizationJobExecutor() {
	}

	/** 탐색 변수가 하나도 없다 — 모든 카드가 잠겨 있다(422 {@code NO_SEARCHABLE_VARIABLE}, FR-OPT-001). */
	public static final class NoSearchableVariableException extends RuntimeException {
		public NoSearchableVariableException() {
			super("모든 카드가 잠겨 있거나 실행 월 정보가 없어 탐색 변수가 없다");
		}
	}

	/**
	 * @param cards 이 ScenarioVersion에 속한 카드 전체
	 * @param baselineInput 카드 효과가 없는 순수 Twin 12개월 입력
	 * @param policy 운영 유형 정책
	 * @param baselineRevenue 목표선·매출 나비효과의 분모. 없으면 {@code null}
	 * @param baselineOperatingExpense 지출 나비효과의 분모. 없으면 {@code null}
	 * @param deadline 이 시각을 넘기면 탐색을 멈추고 {@code BEST_SO_FAR}로 끝낸다
	 * @param clock 예산 확인에 쓰는 시계. 테스트에서는 고정 시계를 주입한다
	 * @throws NoSearchableVariableException 자동 배치 대상 카드가 하나도 없을 때
	 */
	public static AutoPlacementSearch.Result run(
			List<CardSnapshot> cards,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			Map<YearMonth, Money> baselineOperatingExpense,
			Instant deadline,
			Clock clock) {
		// 축소기 없는 경로 — 상한 판정 대상이 아니다(호출자가 크기를 이미 안다).
		return runInternal(cards, baselineInput, policy, baselineRevenue, baselineOperatingExpense,
				deadline, clock, Long.MAX_VALUE, 0, null, null).result();
	}

	/**
	 * @param result Track A와 같은 {@link AutoPlacementSearch.Result}
	 * @param reductionRounds 축소가 뺀 (카드, 월) 슬롯 수. 줄일 필요가 없었으면 0이다.
	 *     <b>화면 진행률이 아니라 감사값</b>이다(2026-09-21 결정)
	 */
	public record ExecutionResult(AutoPlacementSearch.Result result, int reductionRounds) {
	}

	/**
	 * {@link #run}과 같지만 탐색공간 축소를 끼워 넣는다(Spec
	 * 2026-09-18-optimization-search-capacity §6). {@code Worker}의 비동기(202) 경로만 쓴다.
	 *
	 * <p><b>축소는 Backend 가 결정론적으로 한다</b>({@link SearchSpaceTrimmer}) — AI 를 부르지
	 * 않는다. 예전에는 {@link SearchSpaceReducer}(AI-I04)를 주입받아 맡겼는데, 실측에서 목표
	 * 도달에 실패하고 같은 입력에 1만 배 편차가 나서 2026-09-21 에 걷어냈다. 계약과 구현체
	 * ({@code AiServiceSearchSpaceReducer})는 되살릴 수 있도록 남겨 뒀지만 연결돼 있지 않다.
	 *
	 * @param nMax 완전탐색이 감당하는 최대 조합 수. 이 값보다 크면 축소를 시도한다. 축소가
	 *     목표에 못 미쳐도 거절하지 않는다 — 그대로 탐색하고 BEST_SO_FAR 로 끝낸다
	 * @param nFloor 다양성 하한. 이 밑으로는 줄이지 않는다
	 * @param cancelled 사용자가 취소를 눌렀는지. 후보마다 확인하므로 <b>호출자가 비용을 통제해야
	 *     한다</b>(DB 조회라면 주기를 제한할 것). {@code null}이면 취소를 확인하지 않는다.
	 *     취소가 잡히면 예산 소진과 같은 경로로 탐색을 끊는다 — 부분 결과는 호출자가
	 *     {@code searchComplete=false}로 보고 폐기한다(FR-JOB-008)
	 * @param onSearchStarted 전수 탐색에 들어가는 순간 한 번 불린다. 호출자(Worker)가
	 *     {@code JOB-01}의 {@code phase}를 {@code PREPARING → CALCULATING} 으로 넘기는 데 쓴다.
	 *     <b>축소를 탔든 안 탔든 반드시 온다</b> — 그래야 단계가 준비 상태에 멈추지 않는다.
	 *     예전에는 {@code SearchSpaceReducer.RoundProgressListener} 를 받아 축소 라운드 진행률
	 *     ({@code phase=REDUCING x/3}, AI-012)도 함께 날랐는데, 2026-09-21 에 그 진행률을
	 *     없앴다 — Backend 축소가 1초 미만이라 진행률 바가 뜰 시간이 없다. 남은 신호가 하나뿐이라
	 *     {@code Runnable} 로 좁혔다. {@code null}이면 아무 알림도 받지 않는다
	 */
	public static ExecutionResult runWithReduction(
			List<CardSnapshot> cards,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			Map<YearMonth, Money> baselineOperatingExpense,
			Instant deadline,
			Clock clock,
			long nMax,
			long nFloor,
			BooleanSupplier cancelled,
			Runnable onSearchStarted) {
		return runInternal(cards, baselineInput, policy, baselineRevenue, baselineOperatingExpense,
				deadline, clock, nMax, nFloor, cancelled, onSearchStarted);
	}

	/**
	 * 이긴 후보 하나를 실제로 전개·계산해 <b>월별 12칸이 들어 있는</b> {@link GoalEvaluation}을
	 * 만든다(BE-033, 2026-09-14 사용자 결정 ⓐ).
	 *
	 * <p><b>두 경로가 같이 쓴다.</b> 동기(Track A)는 응답에 바로 싣고, 비동기(Track B)는 저장해
	 * OPT-02가 꺼내 쓴다 — 그래야 두 응답의 {@code goalEvaluation}이 같은 계산에서 나온다.
	 *
	 * <p>{@link CandidateEvaluator}·{@link CardMonthScorer}는 순위용 <b>요약값</b>만 돌려주므로
	 * 여기서 같은 전개·엔진 호출을 한 번 더 한다 — 월별 행 자체를 반환하는 기존 메서드가 없다.
	 * 탐색이 끝난 뒤 1회뿐이라 비용은 후보 1개 평가와 같다.
	 *
	 * @param winningAssignments 1등 후보의 {@code AUTO_PLACED} 배정. 비어 있으면 {@code null} 반환
	 * @return 유효 후보가 없으면 {@code null}. {@code baselineRevenue}가 없으면(OQ-031)
	 *     {@code status=NOT_EVALUABLE} + 빈 {@code monthly[]} — 0원으로 채우지 않는다(BR-007)
	 */
	public static GoalEvaluation evaluateWinner(
			List<CardSnapshot> cards,
			List<PlacementAssignment> winningAssignments,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			Map<YearMonth, Money> baselineOperatingExpense) {
		if (winningAssignments == null || winningAssignments.isEmpty()) {
			return null;
		}
		// V7 분모는 이 메서드가 독립적으로 다시 잰다 — cards 에 scheduleMode·locked 정보가 있어
		// 탐색 때와 같은 fixedCards 분리를 재현할 수 있다(순수 함수라 결과가 갈리지 않는다).
		// computePlacement 는 이 정보를 잃은 ResolvedCard 만 받으므로 스스로 만들 수 없다.
		YearMonth latestCoveredMonth = baselineInput.baseMonth().plusMonths(11);
		List<Money> baselineNetCashflow = policy != null && policy.isNetCashflowGoal()
				? computeBaselineNetCashflow(splitFixedCards(cards), baselineInput, latestCoveredMonth,
						CandidateEvaluator.toMonthMap(baselineInput.baseMonth(), baselineRevenue),
						baselineOperatingExpense)
				: null;
		return evaluatePlacement(resolvePlacedCards(cards, winningAssignments), baselineInput, policy,
				baselineRevenue, baselineNetCashflow, baselineOperatingExpense);
	}

	/**
	 * 실행 월이 이미 확정된 카드 묶음 하나를 계산해 {@link GoalEvaluation}을 만든다.
	 *
	 * <p>{@link #evaluateWinner}가 탐색 결과에 쓰고, {@code autoPlace=false}(탐색 없이 현재 배치만
	 * 평가) 경로가 저장된 실행 월에 그대로 쓴다 — 두 경우의 계산이 갈라지지 않게 한 곳에 둔다.
	 *
	 * <p><b>실패해도 {@code null}일 뿐 예외를 밖으로 내보내지 않는다.</b> 이 표는 부가 정보이고
	 * 본질은 탐색 결과다 — 엔진이 여기서 던진다고 60초짜리 탐색을 통째로 버리거나 동기 요청을
	 * {@code 500}으로 끝내지 않는다. 대신 반드시 로그를 남긴다: 조용히 {@code null}을 돌려주면
	 * 진짜 버그가 "원래 표가 없는 경우"로 묻힌다.
	 */
	public static GoalEvaluation evaluatePlacement(
			List<ResolvedCard> placedCards,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			List<Money> baselineNetCashflow,
			Map<YearMonth, Money> baselineOperatingExpense) {
		try {
			return computePlacement(placedCards, baselineInput, policy, baselineRevenue, baselineNetCashflow,
					baselineOperatingExpense).goalEvaluation();
		} catch (RuntimeException e) {
			log.warn("월별 목표 평가를 만들지 못했다 — 표 없이 결과만 남긴다. class={} message={}",
					e.getClass().getSimpleName(), e.getMessage());
			return null;
		}
	}

	/**
	 * 한 배치의 계산 결과 — 월별 12칸 원장과 그 위에서 만든 목표 평가.
	 *
	 * <p>{@code goalEvaluation} 은 운영 정책이 없으면 {@code null} 이다 ({@code BASELINE}).
	 * {@code projection} 은 항상 있다.
	 *
	 * @param planInput {@code projection} 을 만든 입력 그대로. Twin 흐름과 모든 카드 전개분이
	 *     합쳐져 있다 — {@code CauseAttribution.compute} 가 leave-one-out 역산의 원본으로
	 *     요구하는 값이라 밖으로 돌려준다 (BE-025-1, Spec 2026-09-15 §구현범위 4)
	 * @param cardGroups 카드별로 나뉜 전개 결과. 합쳐지기 전 상태라 어느 흐름이 어느 카드에서
	 *     나왔는지 알 수 있다. 카드가 없으면 빈 리스트다
	 * @param unresolvedEffectIds 전개하지 못한 효과들. 분모 부재(OQ-031)·겹침·기간 초과 등이며
	 *     계산에서 빠졌다. 0원으로 대체하지 않았다는 사실을 호출자가 사용자에게 알릴 수 있게
	 *     돌려준다 (BR-007, FR-TWIN-008)
	 */
	public record PlacementEvaluation(MonthlyProjection projection, GoalEvaluation goalEvaluation,
			MonthlyProjectionInput planInput, List<CauseAttribution.CardGroup> cardGroups,
			List<String> unresolvedEffectIds) {

		public PlacementEvaluation {
			cardGroups = List.copyOf(cardGroups);
			unresolvedEffectIds = List.copyOf(unresolvedEffectIds);
		}
	}

	/**
	 * {@link #evaluatePlacement} 와 같은 계산이되 <b>월별 원장까지 돌려주고 실패를 삼키지 않는다</b>
	 * (BE-044, Spec 2026-09-14-be044-editor-preview-and-result-kind §구현범위 1).
	 *
	 * <p>CARD-08 미리보기는 12개월 {@code endingBalance} 자체가 응답의 본문이라 계산에 실패하면
	 * 돌려줄 것이 없다 — {@code null} 로 삼키면 "표가 원래 없는 경우"와 구분되지 않으므로
	 * 호출자가 {@code 503 ENGINE_UNAVAILABLE} 로 옮길 수 있게 예외를 그대로 올린다.
	 * 최적화 경로(부가 정보)는 기존대로 {@link #evaluatePlacement} 가 삼킨다.
	 */
	public static PlacementEvaluation computePlacement(
			List<ResolvedCard> placedCards,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			List<Money> baselineNetCashflow,
			Map<YearMonth, Money> baselineOperatingExpense) {
		YearMonth latestCoveredMonth = baselineInput.baseMonth().plusMonths(11);
		Map<YearMonth, Money> baselineRevenueByMonth =
				CandidateEvaluator.toMonthMap(baselineInput.baseMonth(), baselineRevenue);

		List<CashflowEntry> allEntries = new ArrayList<>(baselineInput.entries());
		// 카드별로 나눠 담아 둔다 — 합치고 나면 어느 흐름이 어느 카드에서 나왔는지 복원할 수 없고,
		// 원인 기여도(CauseAttribution)가 그 구분을 요구한다 (BE-025-1 §구현범위 4).
		List<CauseAttribution.CardGroup> cardGroups = new ArrayList<>(placedCards.size());
		List<String> unresolvedEffectIds = new ArrayList<>();
		for (ResolvedCard card : placedCards) {
			CardEffectExpander.Result expansion = CardEffectExpander.expand(
					card.effects(), card.executionMonths(), latestCoveredMonth,
					baselineRevenueByMonth, baselineOperatingExpense);
			// 전개하지 못한 효과는 빼고 계산한다 — 0원으로 대체하지 않는다(BR-007).
			allEntries.addAll(expansion.entries());
			// 전개된 흐름이 하나도 없으면 그룹 자체를 만들지 않는다 (BE-025-1 REVIEW MEDIUM-1).
			// 넣어 두면 leave-one-out 이 "뺄 것이 없는" 카드에 대해 impactAmount=0 을 계산해
			// cause_contributions 에 저장한다 — "모른다"(unresolvedEffectIds 로 이미 밝힌 사실)를
			// "영향이 0원으로 확정됐다"로 바꿔 말하는 것과 같다 (BR-007·FR-TWIN-008 위반,
			// data_basis_limitations 가 같은 카드를 "기준값이 없어 반영 못함"이라 적는 것과 모순).
			if (!expansion.entries().isEmpty()) {
				cardGroups.add(new CauseAttribution.CardGroup(
						card.cardId(), card.title() == null ? card.cardId() : card.title(), expansion.entries()));
			}
			unresolvedEffectIds.addAll(expansion.unresolvedEffectIds());
		}

		// 정책이 없으면(BASELINE) 목표도 없다 — SimulationJobWorker 의 SIMULATION 경로와 같은
		// 규칙이다. CARD-06 은 정책이 항상 있지만 CARD-08 미리보기는 운영 유형을 아직 안 고른
		// 편집 중에도 잔액 12칸을 그려야 한다(BE-044).
		MonthlyGoals goals = policy == null
				? null : MonthlyGoals.of(policy, baselineRevenue, baselineNetCashflow, baselineInput.minimumReserve());
		MonthlyProjectionInput trial = new MonthlyProjectionInput(
				baselineInput.storeId(), baselineInput.twinVersion(), baselineInput.baseDate(),
				baselineInput.balanceAsOf(), baselineInput.openingBalance(), baselineInput.monthStartBalance(),
				baselineInput.actualCashIn(), baselineInput.actualCashOut(), baselineInput.minimumReserve(),
				goals == null ? null : goals.targetBalance(), baselineInput.coverageThrough(),
				baselineInput.confidenceLevel(), baselineInput.limitations(), allEntries);

		MonthlyProjection projection = new SimulationEngine().runMonthly(trial);
		return new PlacementEvaluation(projection,
				GoalEvaluation.evaluate(policy, goals, projection, projection.risk()),
				trial, cardGroups, unresolvedEffectIds);
	}

	/**
	 * 저장된 카드 목록을 실행 월이 확정된 {@link ResolvedCard} 목록으로 바꾼다 —
	 * 잠금/{@code USER_SELECTED} vs {@code AUTO_PLACED} 판정은 {@link #runInternal}과 같다(BR-041).
	 *
	 * <p><b>탐색이 월을 배정하는 최적화 경로 전용이다.</b> {@code AUTO_PLACED}면서 잠기지 않은
	 * 카드는 {@code winningAssignments}에 배정이 없으면 빠진다 — 저장된 {@code executionMonths}를
	 * 보지 않는다. 탐색 결과를 반영하는 것이 목적이기 때문이다.
	 *
	 * <p><b>탐색이 없는 경로에서 빈 목록을 넘겨 쓰면 안 된다</b> (BE-025-1 REVIEW HIGH-1) —
	 * 접수 검증이 이미 실행 월을 확정해 둔 {@code AUTO_PLACED} 카드를 통째로 잃는다.
	 * {@code SimulationJobWorker}의 SIMULATION 경로와 {@code ScenarioPreviewService}는 각자
	 * "enabled + 확정 executionMonths" 규칙을 쓴다.
	 */
	private static List<ResolvedCard> resolvePlacedCards(
			List<CardSnapshot> cards, List<PlacementAssignment> winningAssignments) {
		Map<String, YearMonth> byCard = new LinkedHashMap<>();
		for (PlacementAssignment a : winningAssignments) {
			byCard.put(a.cardId(), a.month());
		}
		List<ResolvedCard> resolved = new ArrayList<>();
		for (CardSnapshot card : cards) {
			if (!card.eligibleForOptimization()) {
				continue;
			}
			boolean autoPlaced = "AUTO_PLACED".equals(card.scheduleMode()) && !card.locked();
			if (autoPlaced) {
				YearMonth month = byCard.get(card.cardId());
				if (month != null) {
					resolved.add(new ResolvedCard(card.cardId(), card.title(), card.effects(), PlacementSchedule.at(card, month)));
				}
				continue;
			}
			List<YearMonth> months = card.executionMonths().stream()
					.map(CardSnapshot.ExecutionMonth::month).distinct().sorted().toList();
			if (!months.isEmpty()) {
				resolved.add(new ResolvedCard(card.cardId(), card.title(), card.effects(), months));
			}
		}
		return resolved;
	}

	/**
	 * 잠금·{@code USER_SELECTED} 카드만 골라 {@link ResolvedCard} 로 바꾼다 — {@link #runInternal}의
	 * 카드 분류 판정과 같다(BR-041). {@link #computeBaselineNetCashflow}의 "기준"을 만드는 데 쓴다
	 * (BE-047) — {@code AUTO_PLACED} 카드(잠기지 않은)는 뺀다. 그게 이 기준과 비교될 결정이라
	 * 포함하면 자기 자신과 비교하는 꼴이 된다.
	 */
	private static List<ResolvedCard> splitFixedCards(List<CardSnapshot> cards) {
		List<ResolvedCard> fixed = new ArrayList<>();
		for (CardSnapshot card : cards) {
			boolean autoPlaced = "AUTO_PLACED".equals(card.scheduleMode()) && !card.locked();
			if (autoPlaced) {
				continue;
			}
			List<YearMonth> months = card.executionMonths().stream()
					.map(CardSnapshot.ExecutionMonth::month).distinct().sorted().toList();
			if (!months.isEmpty()) {
				fixed.add(new ResolvedCard(card.cardId(), card.title(), card.effects(), months));
			}
		}
		return fixed;
	}

	/**
	 * V7 유보 목표의 분모 — 순수 Twin 현금흐름에 {@code fixedCards}(잠금·{@code USER_SELECTED})의
	 * 효과를 더해 12개월 순현금흐름을 낸다(BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal
	 * §2). {@code AUTO_PLACED} 카드는 포함하지 않는다.
	 *
	 * <p>{@code fixedCards} 가 비어 있으면 결과는 순수 Twin 자체와 같다 — {@code autoPlace=false}·
	 * CARD-08 미리보기·SIM-01 최종 실행처럼 "결정 중인 것"이 없는 경로는 이 방식으로 부른다
	 * ({@link #computeBaselineNetCashflow(MonthlyProjectionInput)}). 그 경로들은 전부 카드가
	 * 아직 "기준"과 "결정"으로 나뉘지 않는다 — 나누면 목표가 자기 자신과 비교하는 꼴이 된다
	 * (2026-09-21 실측 — 통장 2억일 때처럼 미달이 전부 0이 되어 순위가 무의미해지는 것과 다른
	 * 문제이지만 같은 원인, "목표가 자기 배치를 참조"에서 나온다).
	 *
	 * <p>엔진을 한 번 더 돌린다({@code new SimulationEngine().runMonthly}) — 탐색당 1회(축소
	 * 진입 전, {@link #runInternal})뿐이라 후보 수만 개를 재는 나머지 계산에 비하면 무시할 비용이다.
	 */
	public static List<Money> computeBaselineNetCashflow(
			List<ResolvedCard> fixedCards,
			MonthlyProjectionInput baselineInput,
			YearMonth latestCoveredMonth,
			Map<YearMonth, Money> baselineRevenueByMonth,
			Map<YearMonth, Money> baselineOperatingExpense) {
		List<CashflowEntry> merged = new ArrayList<>(baselineInput.entries());
		for (ResolvedCard card : fixedCards) {
			CardEffectExpander.Result expansion = CardEffectExpander.expand(
					card.effects(), card.executionMonths(), latestCoveredMonth, baselineRevenueByMonth,
					baselineOperatingExpense);
			merged.addAll(expansion.entries());
		}
		MonthlyProjectionInput withFixed = new MonthlyProjectionInput(
				baselineInput.storeId(), baselineInput.twinVersion(), baselineInput.baseDate(),
				baselineInput.balanceAsOf(), baselineInput.openingBalance(), baselineInput.monthStartBalance(),
				baselineInput.actualCashIn(), baselineInput.actualCashOut(), baselineInput.minimumReserve(),
				null, baselineInput.coverageThrough(), baselineInput.confidenceLevel(),
				baselineInput.limitations(), merged);
		return new SimulationEngine().runMonthly(withFixed).months().stream()
				.map(MonthlyProjection.Month::netCashFlow)
				.toList();
	}

	/** {@code fixedCards} 가 없는(=순수 Twin) 편의 오버로드 — 결정 중인 것이 없는 경로가 쓴다. */
	public static List<Money> computeBaselineNetCashflow(MonthlyProjectionInput baselineInput) {
		return computeBaselineNetCashflow(List.of(), baselineInput,
				baselineInput.baseMonth().plusMonths(11), null, null);
	}

	// ── BE-035 §구현범위 1~4 — 추천안 선정·유사 후보 표시·선정 근거 ─────────────────
	//
	// 새 클래스를 만들지 않는다(ponytail 6단 사다리 — 이 조립은 AutoPlacementSearch 결과와
	// evaluateWinner 만 있으면 되는 이 클래스의 연장선이라 5단: 기존 파일 확장으로 충분하다).
	// JdbcOptimizationRunRepository 는 순수 영속화만 하고 Engine 호출을 모른다(그 클래스
	// Javadoc대로) — 그래서 이 조립은 여기, application 계층에 둔다.

	/**
	 * 두 관점 순위에서 추천안·선정 근거를 조립한다(§구현범위 2·4, Spec 2026-09-24 §7). 반환 순서는
	 * KEEP_RESERVE 전체 → MAX_REVENUE 전체이며 각 관점 안에서 순위 오름차순이다.
	 *
	 * <p>관점별 목록({@link AutoPlacementSearch}가 이미 상위 {@code TOP_K}개로 자른 것)을 그대로 행으로
	 * 만든다 — {@code rankNo} 1부터, {@code rankNo == 1}이 그 관점의 추천안이다(FR-OPT-008).
	 * <b>유형 안에서 지표가 같은 후보를 중복으로 묶지 않는다</b>(2026-09-24) — 배치가 다르면 다른 안이라
	 * {@code isDuplicate}는 항상 {@code false}다.
	 *
	 * <p><b>저장 대상 전부에 {@link GoalEvaluation}을 만든다</b> — OPT-02 {@code plans[]}가 관점별 상위
	 * 10개를 모두 내리고 각 항목의 {@code simulationResultId}가 필수라서다. 두 관점에 같은 배치가 나오면
	 * 한 번만 계산한다.
	 *
	 * <p>결과는 {@link AutoPlacementSearch.PersistableCandidate}(domain)로 돌려준다 — 저장소
	 * ({@code JdbcOptimizationRunRepository}, infrastructure)가 이 application 클래스가 아니라
	 * domain 레코드에만 의존하게 하기 위해서다(기존 계층 방향 유지).
	 *
	 * @param cards 이 ScenarioVersion 의 카드 전체 — {@link #evaluateWinner} 재계산에 필요하다
	 * @param result {@link AutoPlacementSearch}의 두 관점 순위
	 * @param policy 이 Job 이 실행된 운영 유형
	 */
	public static List<AutoPlacementSearch.PersistableCandidate> selectForPersistence(
			List<CardSnapshot> cards,
			AutoPlacementSearch.Result result,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			Map<YearMonth, Money> baselineOperatingExpense) {
		List<AutoPlacementSearch.PersistableCandidate> keepReserveRows =
				buildKeepReserveRows(result.rankedCandidates(), policy);
		List<AutoPlacementSearch.PersistableCandidate> maxRevenueRows = buildMaxRevenueRows(result.rankedMaxRevenueCandidates());
		markDuplicateAcrossProfiles(keepReserveRows, maxRevenueRows);

		Map<String, GoalEvaluation> evaluated = new HashMap<>();
		for (AutoPlacementSearch.PersistableCandidate row : concat(keepReserveRows, maxRevenueRows)) {
			if (evaluated.containsKey(row.candidateId())) {
				continue;
			}
			evaluated.put(row.candidateId(), evaluateWinner(
					cards, row.assignments(), baselineInput, policy, baselineRevenue, baselineOperatingExpense));
		}

		return concat(keepReserveRows, maxRevenueRows).stream()
				.map(row -> row.withGoalEvaluation(evaluated.get(row.candidateId())))
				.toList();
	}

	/**
	 * @param policy 같은 숫자라도 <b>무엇에 미달했는지</b>가 정책마다 다르다 — 문구를 거기에 맞춘다.
	 *     V6 는 월말 누적 잔액이 목표선에 못 미친 것이고, V7·V8 은 그 달 순현금이 못 미친 것이다.
	 *     V7 인데 "월말 목표"라고 쓰면 통장에 2억이 있는 사장님이 "뭐가 부족하다는 거냐"고 읽는다
	 *     (2026-09-21 E2E 배치2 에서 실제로 그 문장이 나왔다).
	 */
	private static List<AutoPlacementSearch.PersistableCandidate> buildKeepReserveRows(
			List<KeepReserveCandidate> ranked, OperatingPolicy policy) {
		boolean netCashflowGoal = policy != null && policy.isNetCashflowGoal();
		String goalPhrase = netCashflowGoal ? "월 순현금 유보 목표" : "월말 목표";
		List<AutoPlacementSearch.PersistableCandidate> rows = new ArrayList<>();
		for (int i = 0; i < ranked.size(); i++) {
			KeepReserveCandidate c = ranked.get(i);
			int rankNo = i + 1;
			String reason = String.format("%s현금 부족 없이 %s 미달 합계 %d원, 최저 잔액 %d원",
					rankPrefix(rankNo), goalPhrase, c.shortfallTotal().won(), c.minimumCashBuffer().won());
			rows.add(new AutoPlacementSearch.PersistableCandidate(
					c.candidateId(), "KEEP_RESERVE", rankNo, false, rankNo == 1, false, reason,
					c.assignments(), null));
		}
		return rows;
	}

	private static List<AutoPlacementSearch.PersistableCandidate> buildMaxRevenueRows(List<MaxRevenueCandidate> ranked) {
		List<AutoPlacementSearch.PersistableCandidate> rows = new ArrayList<>();
		for (int i = 0; i < ranked.size(); i++) {
			MaxRevenueCandidate c = ranked.get(i);
			int rankNo = i + 1;
			String reason = String.format("%s현금 부족 없이 12개월 계획 매출 %d원, 최저 잔액 %d원",
					rankPrefix(rankNo), c.plannedRevenueTotal().won(), c.minimumCashBuffer().won());
			rows.add(new AutoPlacementSearch.PersistableCandidate(
					c.candidateId(), "MAX_REVENUE", rankNo, false, rankNo == 1, false, reason,
					c.assignments(), null));
		}
		return rows;
	}

	/** 1순위는 접두 없이, 나머지는 {@code "{n}순위 — "}. */
	private static String rankPrefix(int rankNo) {
		return rankNo == 1 ? "" : rankNo + "순위 — ";
	}

	/**
	 * 두 관점의 1등이 같은 배치({@code candidateId} 동일)면 <b>두 행을 모두 남기고</b> 둘 다
	 * {@code duplicateAcrossProfiles=true}로 표시한다(FR-OPT-008, 2026-09-24). 예전처럼 한쪽을 추천에서
	 * 내리면 그 관점 목록이 9개가 된다. {@code candidateId}는 (카드→월) 배정을 오름차순 정렬해 만든
	 * 문자열이라(AutoPlacementSearch#assignmentKey) 같은 값이면 실제로 같은 배치다.
	 */
	private static void markDuplicateAcrossProfiles(
			List<AutoPlacementSearch.PersistableCandidate> keepReserveRows, List<AutoPlacementSearch.PersistableCandidate> maxRevenueRows) {
		if (keepReserveRows.isEmpty() || maxRevenueRows.isEmpty()) {
			return;
		}
		AutoPlacementSearch.PersistableCandidate keepTop = keepReserveRows.get(0);
		AutoPlacementSearch.PersistableCandidate revenueTop = maxRevenueRows.get(0);
		if (!keepTop.candidateId().equals(revenueTop.candidateId())) {
			return;
		}
		keepReserveRows.set(0, keepTop.withDuplicateAcrossProfiles());
		maxRevenueRows.set(0, revenueTop.withDuplicateAcrossProfiles());
	}

	private static List<AutoPlacementSearch.PersistableCandidate> concat(List<AutoPlacementSearch.PersistableCandidate> a, List<AutoPlacementSearch.PersistableCandidate> b) {
		return Stream.concat(a.stream(), b.stream()).toList();
	}

	private static ExecutionResult runInternal(
			List<CardSnapshot> cards,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			Map<YearMonth, Money> baselineOperatingExpense,
			Instant deadline,
			Clock clock,
			long nMax,
			long nFloor,
			BooleanSupplier cancelled,
			Runnable onSearchStarted) {
		Objects.requireNonNull(cards, "cards");
		Objects.requireNonNull(baselineInput, "baselineInput");

		YearMonth latestCoveredMonth = baselineInput.baseMonth().plusMonths(11);
		Money storeReserveWish = baselineInput.minimumReserve();
		Map<YearMonth, Money> baselineRevenueByMonth =
				CandidateEvaluator.toMonthMap(baselineInput.baseMonth(), baselineRevenue);
		// V7 분모 — 잠금·USER_SELECTED 카드까지 반영하고 AUTO_PLACED 는 뺀다(BE-047). V6 이면
		// MonthlyGoals.of 가 이 값을 쓰지 않으므로 엔진을 헛돌리지 않게 계산 자체를 건너뛴다.
		List<Money> baselineNetCashflow = policy.isNetCashflowGoal()
				? computeBaselineNetCashflow(splitFixedCards(cards), baselineInput, latestCoveredMonth,
						baselineRevenueByMonth, baselineOperatingExpense)
				: null;

		List<ResolvedCard> fixedCards = new ArrayList<>();
		Map<String, List<YearMonth>> rankedMonthsByCard = new LinkedHashMap<>();
		Map<String, List<CardEffectSnapshot>> effectsByCard = new LinkedHashMap<>();
		Map<String, Map<YearMonth, CardMonthScore>> scoresByCard = new LinkedHashMap<>();
		// 축소기(SearchSpaceTrimmer)가 쓸 재료. 전개는 rankMonths 가 이미 한 번 했으므로
		// 버리지 않고 들고 간다 — 쌍별 충돌표가 두 카드 것을 합쳐 다시 재야 한다.
		Map<String, Map<YearMonth, List<CashflowEntry>>> entriesByCardMonth = new LinkedHashMap<>();
		Map<String, Set<YearMonth>> unresolvedMonthsByCard = new LinkedHashMap<>();

		for (CardSnapshot card : cards) {
			if (!card.eligibleForOptimization()) {
				continue;
			}
			boolean autoPlaced = "AUTO_PLACED".equals(card.scheduleMode()) && !card.locked();
			if (!autoPlaced) {
				List<YearMonth> months = card.executionMonths().stream()
						.map(CardSnapshot.ExecutionMonth::month)
						.distinct()
						.sorted()
						.toList();
				if (months.isEmpty()) {
					continue; // 실행월 정보가 없는 카드는 참여시킬 수 없다 — 데이터 불완전, 방어적으로 제외
				}
				fixedCards.add(new ResolvedCard(card.cardId(), card.title(), card.effects(), months));
				continue;
			}

			List<YearMonth> allowed = card.allowedMonths().stream()
					.map(CardSnapshot.AllowedMonth::month)
					.distinct()
					.sorted()
					.toList();
			if (allowed.isEmpty()) {
				continue; // AUTO_PLACED 인데 허용월이 없다 — 이 카드는 탐색 변수에서 제외한다
			}
			allowed = allowed.stream().filter(month -> PlacementSchedule.allowed(card, month))
					.filter(month -> PlacementSchedule.at(card, month).stream().noneMatch(start ->
							start.isBefore(baselineInput.baseMonth())))
					.toList();
			// BR-047: a run past the window is only partly calculated and would look cheapest,
			// so overflowing candidates compete only when no candidate fits inside the window.
			long lastOffset = (card.runDurationMonths() == null ? 1 : card.runDurationMonths()) - 1L;
			List<YearMonth> fitting = allowed.stream()
					.filter(month -> PlacementSchedule.at(card, month).stream().noneMatch(start ->
							start.plusMonths(lastOffset).isAfter(latestCoveredMonth)))
					.toList();
			if (!fitting.isEmpty()) {
				allowed = fitting;
			}
			RankedCard ranked = rankMonths(card, allowed, baselineInput, latestCoveredMonth,
					policy, baselineRevenueByMonth, baselineRevenue, baselineNetCashflow,
					baselineOperatingExpense, storeReserveWish);
			rankedMonthsByCard.put(card.cardId(), ranked.months());
			effectsByCard.put(card.cardId(), card.effects());
			scoresByCard.put(card.cardId(), ranked.scores());
			entriesByCardMonth.put(card.cardId(), ranked.entries());
			unresolvedMonthsByCard.put(card.cardId(), ranked.unresolvedMonths());
		}

		if (rankedMonthsByCard.isEmpty()) {
			throw new NoSearchableVariableException();
		}

		// 축소는 Backend 가 결정론적으로 한다 — AI 를 부르지 않는다
		// (Spec 2026-09-18-optimization-search-capacity §6, 2026-09-21 확정).
		//
		// 예전에는 SearchSpaceReducer(AI-I04)에게 맡겼는데, 2026-09-18 실측에서 1.5조 조합이
		// 2라운드 18.2초에 20% 만 줄어 목표에 닿지 못했고 같은 입력 재실행 편차가 약 1만 배였다.
		// 조합 수는 카드별 후보 수의 곱인데 모델이 곱셈을 틀린다. 축소는 "어느 달을 남기면
		// 조합 수가 목표 이하가 되는가"라는 숫자 판정이라 제1원칙상 Backend 의 일이다.
		//
		// 진행률(phase=REDUCING x/3, AI-012)은 내보내지 않는다 — Backend 축소가 1초 미만이라
		// 진행률 바가 뜰 시간이 없다. 리듀서가 없을 때와 같은 흐름이라 새 분기가 아니다.
		Map<String, List<YearMonth>> effectiveMonthsByCard = rankedMonthsByCard;
		boolean reduced = false;
		int reductionRounds = 0;
		// exceeds 를 쓴다 — searchSpaceSize 는 최대 부하(카드 20장 × 12개월 = 12²⁰)에서
		// long 을 넘어 터진다. "줄여야 하나"를 묻다가 터지면 정작 줄여야 할 입력이 축소기에
		// 닿지 못한다 — OQ-058 이 접수 시점에서 지적한 것과 같은 모양의 함정이다.
		if (AutoPlacementSearch.exceeds(rankedMonthsByCard, nMax)) {
			SearchSpaceTrimmer.Result trimmed = SearchSpaceTrimmer.trim(new SearchSpaceTrimmer.Input(
					rankedMonthsByCard, scoresByCard, unresolvedMonthsByCard, entriesByCardMonth,
					baselineInput, policy, baselineRevenue, baselineNetCashflow, storeReserveWish, nMax, nFloor));
			if (trimmed.removedSlots() > 0) {
				effectiveMonthsByCard = trimmed.monthsByCard();
				reduced = true;
				reductionRounds = trimmed.removedSlots();
			}
		}
		// 축소가 목표에 못 미쳐도 거절하지 않는다(trimmed.reachedTarget()=false) — 그대로 전수
		// 탐색하고, 예산이 모자라면 좋은 조합부터 본 만큼으로 BEST_SO_FAR 를 낸다. 열거기가
		// 랭크합 순서로 돌기 때문에 중간에 끊겨도 "각 카드 최선안에서 k칸 이내로 양보한 조합은
		// 전부 봤다"가 성립한다.
		// 예전에는 여기서 SEARCH_SPACE_TOO_LARGE 로 Job 을 실패시켰는데, 그 상한은 원래
		// OutOfMemoryError 를 막으려던 것이고 메모리는 이제 상수다(열거 스트리밍 + 후보 힙).
		// 막을 이유가 사라진 자리에서 거절만 남으면 FR-AI-013(AI 장애에도 경로 유지)을 깬다.
		// 축소를 탔든 건너뛰었든 여기서부터 전수 탐색이다 — 호출자가 단계를 CALCULATING 으로
		// 넘긴다. 이 신호가 없으면 phase 가 PREPARING 에 멈춘 채로 탐색이 돈다.
		if (onSearchStarted != null) {
			onSearchStarted.run();
		}

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				fixedCards, effectiveMonthsByCard, effectsByCard, baselineInput, latestCoveredMonth, policy,
				baselineRevenue, baselineNetCashflow, baselineOperatingExpense, storeReserveWish, reduced,
				// 예산 소진과 취소를 같은 신호로 합친다 — 탐색은 "더 볼지 말지"만 알면 되고,
				// 왜 멈췄는지는 호출자가 searchComplete=false 와 Job 상태로 구분한다(FR-JOB-008).
				() -> !clock.instant().isBefore(deadline)
						|| (cancelled != null && cancelled.getAsBoolean()),
				cards.stream().collect(java.util.stream.Collectors.toMap(CardSnapshot::cardId, c -> c)));

		return new ExecutionResult(AutoPlacementSearch.run(input), reductionRounds);
	}

	/**
	 * {@link #rankMonths}의 결과 — 열거 순서와 (월, 점수), 그리고 축소기가 쓸 재료를 함께 낸다.
	 *
	 * @param entries (월 → 그 달에 단독 배치했을 때의 전개 결과). 쌍별 충돌표가 두 카드 것을
	 *     합쳐 다시 재는 데 쓴다 — 여기서 버리면 {@link CardEffectExpander#expand}를 또 돌려야 한다
	 * @param unresolvedMonths 전개가 온전하지 않은 월. 효과가 계산 기간 밖으로 나가거나
	 *     ({@code SALES_RATE}/{@code COST_RATE}의) 분모가 없는 경우다. 축소기의 등급 판정에 쓴다
	 */
	private record RankedCard(
			List<YearMonth> months,
			Map<YearMonth, CardMonthScore> scores,
			Map<YearMonth, List<CashflowEntry>> entries,
			Set<YearMonth> unresolvedMonths) {
	}

	/**
	 * 카드 하나만 놓고 각 허용월의 단독 점수를 매겨 내림차순(좋은 월 먼저)으로 정렬한다.
	 * 전개 자체가 안 되는 월(분모 부재 등)은 맨 뒤로 보낸다 — 열거는 되지만 우선순위가 없다는 뜻.
	 */
	private static RankedCard rankMonths(
			CardSnapshot card,
			List<YearMonth> allowed,
			MonthlyProjectionInput baselineInput,
			YearMonth latestCoveredMonth,
			OperatingPolicy policy,
			Map<YearMonth, Money> baselineRevenueByMonth,
			List<Money> baselineRevenueList,
			List<Money> baselineNetCashflow,
			Map<YearMonth, Money> baselineOperatingExpense,
			Money storeReserveWish) {

		record Scored(YearMonth month, boolean resolved, boolean hardConstraintSatisfied, CardMonthScore score,
				List<CashflowEntry> entries) {
		}

		List<Scored> scored = new ArrayList<>(allowed.size());
		for (YearMonth month : allowed) {
			CardEffectExpander.Result expansion = CardEffectExpander.expand(
					card.effects(), PlacementSchedule.at(card, month), latestCoveredMonth, baselineRevenueByMonth, baselineOperatingExpense);
			if (!expansion.fullyResolved()) {
				// 전개된 것만 들고 간다. 이 부분 결과로 점수를 매기지는 않는다 — 기간 밖으로
				// 나간 지출을 빼고 세면 "그 달이 제일 싸다"는 거짓말이 된다. 축소기는 이 월을
				// B등급으로 내리고, 대안이 없을 때만 부분 결과로 충돌을 잰다.
				scored.add(new Scored(month, false, false, null, expansion.entries()));
				continue;
			}
			CardMonthScore score = CardMonthScorer.score(
					baselineInput, expansion.entries(), policy, baselineRevenueList, baselineNetCashflow,
					storeReserveWish, month);
			scored.add(new Scored(month, true, !score.hasCashGap(), score, expansion.entries()));
		}

		scored.sort(Comparator
				.comparing((Scored s) -> !s.resolved()) // 전개 성공(false) 먼저
				.thenComparing(s -> !s.hardConstraintSatisfied()) // Cash Gap 없음(false) 먼저
				.thenComparing(s -> s.score() == null ? Money.ZERO : s.score().shortfallTotal() == null
						? Money.ZERO
						: s.score().shortfallTotal()) // 미달 합계 asc
				.thenComparing(Scored::month)); // 결정론적 동점 처리

		Map<YearMonth, CardMonthScore> scores = new LinkedHashMap<>();
		Map<YearMonth, List<CashflowEntry>> entries = new LinkedHashMap<>();
		Set<YearMonth> unresolvedMonths = new LinkedHashSet<>();
		for (Scored s : scored) {
			// 전개 불가 월은 점수가 없다 — 정규화(CardMonthScoreNormalizer)에서 평가 불가로
			// 최하위 취급되도록 evaluable=false로 채운다. 0원 미달로 가장하지 않는다(BR-007).
			scores.put(s.month(), s.score() != null ? s.score() : new CardMonthScore(null, 0, Money.ZERO, false, false));
			entries.put(s.month(), s.entries());
			if (!s.resolved()) {
				unresolvedMonths.add(s.month());
			}
		}

		return new RankedCard(scored.stream().map(Scored::month).toList(), scores, entries, unresolvedMonths);
	}
}
