package com.ssafy.apseogage.simulation.card.application;

import com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyRisk;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor.PlacementEvaluation;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import com.ssafy.apseogage.simulation.optimization.domain.PlannedRevenueCalculator;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * CARD-08 편집기 미리보기 (BE-044, Spec 2026-09-14-be044-editor-preview-and-result-kind,
 * docs/api-spec/endpoints/card.md [CARD-08]).
 *
 * <p><b>계산해서 응답만 주고 끝난다.</b> {@code resultId}를 발급하지 않고 {@code simulation_run}·
 * {@code simulation_result}·{@code simulation_job} 에 아무 행도 만들지 않는다 (OQ-046 ②, BR-016).
 * 편집 중 그래프는 화면이 들고 있고 재조회 경로가 없으므로 만료(TTL)도 없다.
 *
 * <p><b>축은 월별 12개월 하나다.</b> 일별 30일 원장을 돌리지 않는다 — 카드 효과 전개
 * ({@code CardEffectExpander})가 월 단위 앵커라 일별 축에 실을 수 없고, 그대로 돌리면 "카드를
 * 반영하지 않은 날짜 지표"가 카드 편집 화면에 섞인다. 그래서 날짜형 위험 지표
 * ({@code firstCashGapAt} 등)는 {@code null} 이며 사유를 {@code limitations} 에 싣는다 —
 * 월 해상도 값을 날짜로 바꿔 채우지 않는다 (BR-001, FR-TWIN-008).
 *
 * <p><b>계산 자체는 새로 만들지 않는다.</b> {@link OptimizationJobExecutor#computePlacement}가
 * 이미 "실행 월이 확정된 카드 묶음을 전개해 12개월을 계산"한다 — CARD-06 {@code autoPlace=false}
 * 경로와 같은 계산을 쓴다. 기준 미래는 <b>같은 메서드에 카드 0장</b>을 넘겨 만든다.
 *
 * <p><b>트랜잭션을 열지 않는다.</b> 읽기뿐이고, Twin 조회(외부 HTTP)를 트랜잭션 안에 두면 DB
 * 커넥션을 외부 응답 대기 시간만큼 붙잡는다. 카드·정책은 같은 {@code scenarioVersionId} 로 읽으므로
 * 서로 다른 버전이 섞이지 않는다.
 */
@Service
public class ScenarioPreviewService {

	private static final Logger log = LoggerFactory.getLogger(ScenarioPreviewService.class);

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/** 미리보기는 월별 축만 판정한다는 사실을 응답에 남긴다 (FR-TWIN-008). */
	private static final String MONTHLY_ONLY_LIMITATION = "미리보기는 월말 잔액 기준으로만 판정했습니다.";

	private static final String NOTICE = "미리보기 결과입니다. 저장·비교·알림 판정에는 사용되지 않습니다.";

	private final JdbcScenarioVersionRepository versions;
	private final JdbcCardSnapshotRepository cards;
	private final TwinSnapshotPort twins;
	private final ObjectProvider<TwinBasisPort> twinBasis;
	private final SimulationJobIntake intake;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	public ScenarioPreviewService(JdbcScenarioVersionRepository versions, JdbcCardSnapshotRepository cards,
			TwinSnapshotPort twins, ObjectProvider<TwinBasisPort> twinBasis, SimulationJobIntake intake,
			ObjectMapper objectMapper, Clock clock) {
		this.versions = versions;
		this.cards = cards;
		this.twins = twins;
		this.twinBasis = twinBasis;
		this.intake = intake;
		this.objectMapper = objectMapper;
		this.clock = clock;
	}

	/**
	 * @param inputVersion 편집 세션의 로컬 입력 버전. <b>서버는 해석하지 않고 그대로 돌려준다</b> —
	 *     프론트가 자기 최신 값과 다른 응답을 버려 늦게 도착한 과거 응답이 최신 그래프를 덮지 않게
	 *     하는 장치다 (OQ-046 ③)
	 * @param expectedScenarioVersion 요청이 딛고 선 시나리오 버전. 실제 계산 버전과 다르면
	 *     {@code previewStatus=STALE} 이다. {@code null} 이면 대조하지 않는다
	 * @param requestedTwinVersion 기준 Twin 버전. {@code null} 이면 최신 확정 Twin 을 쓴다
	 * @param placements 저장하지 않은 배치 — 목록의 카드만 그 달로 계산한다. 비어 있으면 저장된 배치 그대로다
	 *     (Spec 2026-09-25-placement-recommendation-flow B-1)
	 */
	public Preview preview(CardStorageService.Scope scope, String scenarioId, Long requestedTwinVersion,
			Long expectedScenarioVersion, long inputVersion, List<PlacementOverride> placements, String requestId) {

		// 없거나 남의 사업장이면 404 다 — 존재 여부를 알려주지 않는다.
		JdbcScenarioVersionRepository.Version version =
				versions.current(scope.businessId(), scope.storeId(), scenarioId, false);

		// 불완전한 카드를 그대로 계산하면 "현금 부족"으로 잘못 안내된다 — Job 접수와 같은 판정을
		// 쓴다 (BE-034, CARD-08 §3 422 INCOMPLETE_CARD_EXISTS).
		intake.rejectIfInvalidCardInputs(version.versionId());

		long twinVersion = requestedTwinVersion != null ? requestedTwinVersion : latestTwinVersion(scope);
		TwinSnapshotPort.ProjectionInputs projections = fetchProjections(scope, twinVersion, requestId);

		List<CardSnapshot> stored = withPlacements(cards.findAll(version.versionId()), placements,
				YearMonth.from(projections.monthly().baseDate()));
		OperatingPolicy policy = operatingPolicy(version.versionId());

		PlacementEvaluation baseline;
		PlacementEvaluation plan;
		Map<YearMonth, Money> baselineRevenueByMonth = CandidateEvaluator.toMonthMap(
				projections.monthly().baseMonth(), projections.baselineRevenue());
		PlannedRevenueCalculator.Result revenue;
		try {
			// 기준 미래 = 카드 0장. 계획과 같은 메서드·같은 Twin Snapshot 으로 만든다 —
			// 두 축이 다른 Snapshot 을 보면 diffFromBaseline 이 의미를 잃는다 (CLAUDE.md §6).
			// Both evaluations share the same frozen revenue and operating-expense denominators.
			// 두 계산 다 "카드가 아직 결정 중"인 맥락이 아니다(하나는 카드 0장, 하나는 전부 확정) —
			// V7 분모는 순수 Twin(BE-047, 잠금/자동 구분 없음).
			List<Money> baselineNetCashflow =
					OptimizationJobExecutor.computeBaselineNetCashflow(projections.monthly());
			baseline = OptimizationJobExecutor.computePlacement(
					List.of(), projections.monthly(), policy,
					projections.baselineRevenue(), baselineNetCashflow, projections.baselineOperatingExpense());
			plan = OptimizationJobExecutor.computePlacement(
					resolve(stored), projections.monthly(), policy,
					projections.baselineRevenue(), baselineNetCashflow, projections.baselineOperatingExpense());
			// 매출 축 — 최고 매출형 순위(CandidateEvaluator)와 같은 계산기·같은 분모다. 현금 축과 섞지 않는다
			// (BR-001, Spec 2026-09-27 placement-chart-tabs).
			revenue = PlannedRevenueCalculator.compute(resolve(stored), projections.monthly().baseMonth(),
					baselineRevenueByMonth, projections.baselineOperatingExpense());
		} catch (RuntimeException engineFailure) {
			// 12개월 배열이 이 응답의 본문이다 — 만들지 못했으면 돌려줄 것이 없다.
			log.warn("미리보기 계산 실패 scenarioVersionId={} twinVersion={} class={} message={}",
					version.versionId(), twinVersion, engineFailure.getClass().getSimpleName(),
					engineFailure.getMessage());
			throw new BusinessException(ErrorCode.ENGINE_UNAVAILABLE);
		}

		String previewStatus = expectedScenarioVersion == null
				|| expectedScenarioVersion == version.versionNo() ? "READY" : "STALE";

		return assemble(plan, baseline, policy, previewStatus, inputVersion, version.versionNo(), twinVersion,
				projections.monthly().minimumReserve(), baselineRevenueByMonth, revenue);
	}

	/** 판에 올라간 카드 하나의 시작 월. 저장하지 않는다. */
	public record PlacementOverride(String cardId, YearMonth executionMonth) {
	}

	/**
	 * 저장된 카드의 <b>복사본</b>에 판의 시작 월을 끼운다. 계산 경로는 그대로다 — 저장값과 판을 따로
	 * 계산하면 편집기와 최종 결과 숫자가 갈린다 (FR-SIM-019).
	 *
	 * <p>후보 월 포함 여부는 보지 않는다. 판에서 잠긴 카드는 후보 밖에 있을 수 있고, 잠금을 풀면 화면이
	 * 후보 안으로 되돌린다 (BR-041, 2026-09-25). 12개월 범위만 지킨다 (CARD-08 §3).
	 */
	static List<CardSnapshot> withPlacements(List<CardSnapshot> stored, List<PlacementOverride> placements,
			YearMonth baseMonth) {
		if (placements == null || placements.isEmpty()) return stored;
		Map<String, YearMonth> monthByCard = new LinkedHashMap<>();
		for (PlacementOverride placement : placements) {
			// 계산에 넣을 수 있는 카드인지는 도메인이 판정한다 — 꺼 둔 카드는 여기서도 빠진다 (ArchitectureRulesTest).
			boolean active = stored.stream()
					.anyMatch(c -> c.eligibleForOptimization() && c.cardId().equals(placement.cardId()));
			if (!active || monthByCard.put(placement.cardId(), placement.executionMonth()) != null) {
				throw new BusinessException(ErrorCode.VALIDATION_ERROR);
			}
			long offset = ChronoUnit.MONTHS.between(baseMonth, placement.executionMonth());
			if (offset < 0 || offset >= 12) throw new BusinessException(ErrorCode.INVALID_EXECUTION_MONTHS);
		}
		return stored.stream().map(card -> {
			YearMonth month = monthByCard.get(card.cardId());
			if (month == null) return card;
			CardSnapshot.ExecutionMonth saved = card.executionMonths().isEmpty() ? null : card.executionMonths().getFirst();
			return card.toBuilder().executionMonths(List.of(new CardSnapshot.ExecutionMonth(month,
					saved == null ? card.scheduleMode() : saved.selectionSource(), true,
					saved == null ? null : saved.confirmedAt(), null, 0,
					saved == null ? null : saved.createdAt()))).build();
		}).toList();
	}

	/**
	 * {@code twinVersion} 미지정 시의 "최신" 해석 (CARD-08 §1). Simulation 은 {@code financial}
	 * 스키마를 읽을 수 없으므로 최신 확정 Twin 번호를 Financial 에게 묻는다 (FIN-I04, CLAUDE.md §6).
	 */
	private long latestTwinVersion(CardStorageService.Scope scope) {
		TwinBasisPort port = twinBasis.getIfAvailable();
		if (port == null) {
			// 물어볼 수단이 없는데 임의 버전으로 계산하면 근거 없는 그래프가 된다. fail-closed 다.
			log.warn("Twin 기준 조회 포트가 없어 미리보기를 거절한다. businessId={}", scope.businessId());
			throw new BusinessException(ErrorCode.ENGINE_UNAVAILABLE);
		}
		try {
			return port.fetch(scope.userId(), scope.businessId(), scope.storeId(), null).twinVersion();
		} catch (TwinBasisPort.TwinNotReadyException notReady) {
			throw new BusinessException(ErrorCode.TWIN_NOT_READY);
		} catch (TwinBasisPort.TwinBasisUnavailableException unavailable) {
			log.info("Twin 기준 조회 실패로 미리보기를 거절한다. cause={}", unavailable.getClass().getSimpleName());
			throw new BusinessException(ErrorCode.ENGINE_UNAVAILABLE);
		}
	}

	private TwinSnapshotPort.ProjectionInputs fetchProjections(
			CardStorageService.Scope scope, long twinVersion, String requestId) {
		try {
			return twins.fetchProjectionInputs(
					scope.businessId(), scope.storeId(), twinVersion, Money.ZERO, requestId, scope.userId());
		} catch (TwinSnapshotPort.TwinNotFoundException notFound) {
			throw new BusinessException(ErrorCode.TWIN_NOT_READY);
		} catch (TwinSnapshotPort.TwinUnavailableException unavailable) {
			throw new BusinessException(ErrorCode.ENGINE_UNAVAILABLE);
		} catch (IllegalArgumentException malformed) {
			// FIN-I01 응답이 계약과 다르거나 12개월 입력이 불완전하다 (OQ-031). 사용자가 고칠 수
			// 있는 입력 문제가 아니므로 422 가 아니다.
			log.warn("Twin 입력을 미리보기에 쓸 수 없다 twinVersion={} message={}",
					twinVersion, malformed.getMessage());
			throw new BusinessException(ErrorCode.ENGINE_UNAVAILABLE);
		}
	}

	/**
	 * 저장된 실행 월 그대로 계산 대상 카드를 만든다 — CARD-06 {@code autoPlace=false} 와 같은 규칙이다.
	 *
	 * <p>미리보기는 <b>더 나은 배치를 찾지 않는다</b>(그것은 CARD-06). 실행 월이 아직 없는
	 * {@code AUTO_PLACED} 카드는 그릴 자리가 없어 빠진다 — 입력 자체의 결함은 위에서
	 * {@code rejectIfInvalidCardInputs} 가 이미 걸렀다.
	 *
	 * <p>판정을 여기에 적지 않는다 — {@code SimulationJobWorker} 의 SIMULATION 경로와
	 * <b>같은 한 곳</b>({@link ResolvedCard#executableFrom}, 기준은
	 * {@code CardSnapshot.executableInCalculation()})을 쓴다. 각자 적어 두면 갈리고,
	 * 갈리면 편집기에서 본 12개월과 실행 결과 숫자가 달라진다 (FR-SIM-019·BR-028).
	 */
	private static List<ResolvedCard> resolve(List<CardSnapshot> stored) {
		return ResolvedCard.executableFrom(stored);
	}

	/** 정책이 없으면 {@code null} — 오류가 아니다. 편집 중에는 아직 운영 유형을 안 골랐을 수 있다. */
	private OperatingPolicy operatingPolicy(long scenarioVersionId) {
		String json = versions.operatingPolicyJson(scenarioVersionId);
		if (json == null) {
			return null;
		}
		try {
			return objectMapper.readValue(json, OperatingPolicy.class);
		} catch (RuntimeException malformed) {
			log.warn("scenario_version.operating_policy 를 읽을 수 없다 scenarioVersionId={} message={}",
					scenarioVersionId, malformed.getMessage());
			throw new BusinessException(ErrorCode.ENGINE_UNAVAILABLE);
		}
	}

	private Preview assemble(PlacementEvaluation plan, PlacementEvaluation baseline, OperatingPolicy policy,
			String previewStatus, long inputVersion, long scenarioVersion, long twinVersion,
			Money minimumReserve, Map<YearMonth, Money> baselineRevenueByMonth,
			PlannedRevenueCalculator.Result revenue) {

		MonthlyProjection projection = plan.projection();
		Map<YearMonth, Money> plannedByMonth = new LinkedHashMap<>();
		if (revenue.resolved()) {
			revenue.monthly().forEach(row -> plannedByMonth.put(row.month(), row.revenue()));
		}
		List<Month> monthly = new ArrayList<>(projection.months().size());
		for (MonthlyProjection.Month month : projection.months()) {
			// 분모가 없으면 비운다 — 0원 매출로 그리지 않는다.
			Money base = baselineRevenueByMonth == null ? null : baselineRevenueByMonth.get(month.month());
			Money planned = plannedByMonth.get(month.month());
			monthly.add(new Month(month.month().toString(), month.endingBalance().won(),
					month.netCashFlow().won(), base == null ? null : base.won(), planned == null ? null : planned.won()));
		}

		MonthlyRisk risk = projection.risk();
		long lowest = risk.minimumMonthEndBalance().won();
		long endingBalance = projection.months().get(projection.months().size() - 1).endingBalance().won();
		// 안전마진 = 기간 중 최저 잔액 − 최소 유지 잔액 (BR-007, FR-SIM-009). 월말 해상도다.
		Summary summary = new Summary(null, null, lowest, lowest - minimumReserve.won(), null, endingBalance);

		MonthlyProjection baselineProjection = baseline.projection();
		long baselineLowest = baselineProjection.risk().minimumMonthEndBalance().won();
		long baselineEnding = baselineProjection.months()
				.get(baselineProjection.months().size() - 1).endingBalance().won();
		Diff diff = new Diff(lowest - baselineLowest, endingBalance - baselineEnding);

		return new Preview("PREVIEW", previewStatus, inputVersion, monthly, scenarioVersion, twinVersion,
				SimulationEngine.ENGINE_VERSION, policy, goalEvaluation(plan.goalEvaluation(), revenue), summary, diff,
				NOTICE, OffsetDateTime.ofInstant(clock.instant(), KST));
	}

	/**
	 * 계약 모양으로 평탄화한다 — 금액은 {@link Money} 객체가 아니라 원 단위 정수다 (FR-NORM-003).
	 * {@code limitations} 에 "월말 기준으로만 판정했다"를 덧붙인다.
	 */
	private static Map<String, Object> goalEvaluation(GoalEvaluation goal, PlannedRevenueCalculator.Result revenue) {
		if (goal == null) {
			return null;
		}
		List<Map<String, Object>> monthly = new ArrayList<>(goal.monthly().size());
		for (GoalEvaluation.MonthlyGoal row : goal.monthly()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("month", row.month().toString());
			m.put("baselineRevenue", row.baselineRevenue() == null ? null : row.baselineRevenue().won());
			m.put("baselineNetCashflow", row.baselineNetCashflow() == null ? null : row.baselineNetCashflow().won());
			m.put("storeReserveWish", row.storeReserveWish().won());
			m.put("targetBalance", row.targetBalance().won());
			m.put("endingBalance", row.endingBalance().won());
			m.put("netCashflow", row.netCashflow().won());
			m.put("shortfall", row.shortfall().won());
			monthly.add(m);
		}
		List<String> limitations = new ArrayList<>(goal.limitations());
		if (!limitations.contains(MONTHLY_ONLY_LIMITATION)) {
			limitations.add(MONTHLY_ONLY_LIMITATION);
		}
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("monthly", monthly);
		json.put("shortfallMonthCount", goal.shortfallMonthCount());
		json.put("totalShortfall", goal.totalShortfall().won());
		json.put("minimumGoalMargin", goal.minimumGoalMargin() == null ? null : goal.minimumGoalMargin().won());
		// 엔진 목표 평가는 매출을 만들지 않는다(OQ-036). 미리보기는 월별 매출과 같은 계산으로 채운다.
		boolean fill = goal.totalRevenue() == null && revenue.resolved();
		json.put("totalRevenue", fill ? Long.valueOf(revenue.totalRevenue().won()) : goal.totalRevenue());
		json.put("totalOperatingResult",
				fill ? Long.valueOf(revenue.totalOperatingResult().won()) : goal.totalOperatingResult());
		json.put("hardConstraintsSatisfied", goal.hardConstraintsSatisfied());
		json.put("status", goal.status().name());
		json.put("riskResolution", goal.riskResolution());
		json.put("limitations", limitations);
		return json;
	}

	/**
	 * CARD-08 {@code 200} 응답 (card.md [CARD-08] §2).
	 *
	 * @param resultKind {@code PREVIEW} 고정 — 최종 결과와 섞이지 않게 하는 표시다 (FR-SIM-016)
	 * @param goalEvaluation 운영 유형이 없으면 {@code null} 이며 0으로 채우지 않는다 (BR-007)
	 */
	public record Preview(
			String resultKind,
			String previewStatus,
			long inputVersion,
			List<Month> monthly,
			long scenarioVersion,
			long twinVersion,
			String engineVersion,
			OperatingPolicy operatingPolicy,
			Map<String, Object> goalEvaluation,
			Summary summary,
			Diff diffFromBaseline,
			String notice,
			OffsetDateTime computedAt) {
	}

	/**
	 * @param endingBalance 월말에 통장에 남는 돈. 편집기 그래프는 이 값으로 그린다
	 * @param netCashFlow 그 달 유입 − 유출. <b>{@code endingBalance} 대신 표시하지 않는다</b>
	 * @param baselineRevenue 그 달 기본 예상 매출(카드 0장). 분모가 없으면 {@code null} — 응답에서 빠진다
	 * @param plannedRevenue 카드 매출 효과를 반영한 계획 매출. 최고 매출형 순위와 같은 계산이다.
	 *     계산하지 못하면 {@code null}
	 */
	public record Month(String month, long endingBalance, long netCashFlow, Long baselineRevenue,
			Long plannedRevenue) {

		public Month(String month, long endingBalance, long netCashFlow) {
			this(month, endingBalance, netCashFlow, null, null);
		}
	}

	/**
	 * 날짜형 세 필드는 미리보기에서 항상 {@code null} 이다 — 일별 축을 계산하지 않기 때문이다.
	 * {@code non_null} 직렬화 설정이라 응답에서 아예 빠진다 (계약상 필수가 아니다).
	 */
	public record Summary(
			String firstCashGapAt,
			String firstReserveBreachAt,
			long minimumBalance,
			long safetyMargin,
			String recoveryAt,
			long endingBalance) {
	}

	/** 기준 미래(카드 0장) 대비 차이. 카드가 없으면 전부 0 이다. */
	public record Diff(long minimumBalance, long endingBalance) {
	}
}
