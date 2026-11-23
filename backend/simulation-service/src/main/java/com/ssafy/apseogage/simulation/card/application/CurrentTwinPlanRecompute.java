package com.ssafy.apseogage.simulation.card.application;

import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.DailyLedger;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.engine.domain.TwelveMonthSummary;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor.PlacementEvaluation;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * 저장된 계획 버전의 카드를 <b>지금 Twin</b> 으로 다시 계산한다. 아무것도 저장하지 않는다
 * (Spec 2026-09-26-chat-accuracy-and-tone 2 — 챗봇 계획 질문, FR-AI-020).
 *
 * <p><b>계산은 SIM-01 Worker 의 SIMULATION 경로와 같다</b> ({@code SimulationJobWorker.run}).
 * 일별 30일은 {@link SimulationEngine#runDaily}, 월별 12개월은
 * {@link OptimizationJobExecutor#computePlacement} (CARD-08 미리보기와 같은 한 곳), 저장 필드는
 * {@link SimulationResult#from} 으로 옮긴다 — 엔티티를 만들기만 하고 저장하지 않는다. 그래서 같은 카드·
 * 같은 Twin·같은 최소 유지 잔액이면 저장된 결과와 원 단위까지 같다 (NFR-001).
 *
 * <p>CARD-08 미리보기({@link ScenarioPreviewService})를 그대로 쓰지 않는 이유: 미리보기도 읽기뿐이지만
 * 최소 유지 잔액을 0원으로 두고 월말 축만 판정한다. 챗봇은 저장 결과와 같은 판정·날짜를 인용한다.
 *
 * <p><b>1 질문 = 1 Twin Snapshot</b> (CLAUDE.md §6). 두 축이 한 번 읽은 입력을 본다.
 */
@Service
public class CurrentTwinPlanRecompute {

	private static final Logger log = LoggerFactory.getLogger(CurrentTwinPlanRecompute.class);

	private final JdbcScenarioVersionRepository versions;
	private final JdbcCardSnapshotRepository cards;
	private final TwinSnapshotPort twins;
	private final SimulationJobIntake intake;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	public CurrentTwinPlanRecompute(JdbcScenarioVersionRepository versions, JdbcCardSnapshotRepository cards,
			TwinSnapshotPort twins, SimulationJobIntake intake, ObjectMapper objectMapper, Clock clock) {
		this.versions = versions;
		this.cards = cards;
		this.twins = twins;
		this.intake = intake;
		this.objectMapper = objectMapper;
		this.clock = clock;
	}

	/**
	 * @param result    저장하지 않은 결과 필드. {@code publicId} 가 없다
	 * @param monthly   계획(SCENARIO) 월별 12개월 — 저장 경로의 MONTHLY/SCENARIO 행과 같은 값
	 * @param basisDate 그 Twin 의 잔액 기준일. 없으면 오늘(KST)
	 */
	public record Recomputed(SimulationResult result, MonthlyProjection monthly, LocalDate basisDate) {
	}

	/**
	 * 계산하지 못하면 비어 있다 — 카드 없음·접수 검증 실패·효과 전개 실패·Twin 없음·엔진 실패.
	 * 호출자는 이전 결과로 넘어간다. 실패를 0원 결과로 바꾸지 않는다 (BR-007).
	 *
	 * @param minimumReserve 계획 버전의 {@code effective_reserve_amount}. 없으면 0원 —
	 *     자동 재평가({@code TwinUpdatedReevaluation})가 같은 값을 Job 입력으로 넣고
	 *     {@code SimulationInput} 이 없을 때 0원으로 읽는 것과 같다
	 */
	public Optional<Recomputed> recompute(CardStorageService.Scope scope, long scenarioVersionId,
			Long minimumReserve, long twinVersion, String requestId) {
		try {
			// 접수와 같은 판정이다 — 실제 실행이 받아 주지 않을 카드로 숫자를 만들지 않는다.
			intake.rejectIfInvalidCardInputs(scenarioVersionId);
			List<ResolvedCard> placed = ResolvedCard.executableFrom(cards.findAll(scenarioVersionId));
			if (placed.isEmpty()) {
				return Optional.empty();
			}
			String policyJson = versions.operatingPolicyJson(scenarioVersionId);
			OperatingPolicy policy = policyJson == null ? null : objectMapper.readValue(policyJson, OperatingPolicy.class);

			TwinSnapshotPort.ProjectionInputs projections = twins.fetchProjectionInputs(scope.businessId(),
					scope.storeId(), twinVersion, Money.of(minimumReserve == null ? 0L : minimumReserve), requestId,
					scope.userId());

			// 아래는 SimulationJobWorker.run 의 CALCULATING 단계와 같은 호출·같은 인자다.
			DailyLedger daily = new SimulationEngine().runDaily(projections.daily());
			List<Money> baselineNetCashflow = policy != null && policy.isNetCashflowGoal()
					? OptimizationJobExecutor.computeBaselineNetCashflow(projections.monthly()) : null;
			PlacementEvaluation plan = OptimizationJobExecutor.computePlacement(placed, projections.monthly(), policy,
					projections.baselineRevenue(), baselineNetCashflow, projections.baselineOperatingExpense());
			if (!plan.unresolvedEffectIds().isEmpty()) {
				// 카드 하나가 빠진 숫자다. 미리보기처럼 계산 불가로 둔다.
				return Optional.empty();
			}
			MonthlyProjection monthly = plan.projection();
			// Worker 가 저장을 거부하는 조건 — 실제 실행이 실패할 입력이면 여기서도 숫자를 내지 않는다.
			var basis = monthly.currentMonthBasis();
			if (daily.days().size() != 30 || monthly.months().size() != 12
					|| basis.actualCashIn().won() + basis.expectedCashIn().won() != monthly.months().get(0).cashIn().won()) {
				return Optional.empty();
			}

			SimulationResult result = SimulationResult.from(null, 0L, daily, monthly, TwelveMonthSummary.of(monthly),
					null, null, null, null, null, null, null, null, null, null, clock.instant());
			LocalDate asOf = projections.daily().balanceAsOf();
			return Optional.of(new Recomputed(result, monthly,
					asOf != null ? asOf : LocalDate.now(clock.withZone(java.time.ZoneId.of("Asia/Seoul")))));
		} catch (RuntimeException notComputable) {
			log.info("계획을 현재 Twin 으로 다시 계산하지 못했다 scenarioVersionId={} twinVersion={} cause={}",
					scenarioVersionId, twinVersion, notComputable.getClass().getSimpleName());
			return Optional.empty();
		}
	}
}
