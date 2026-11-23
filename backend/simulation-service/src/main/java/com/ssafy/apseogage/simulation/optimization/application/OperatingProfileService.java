package com.ssafy.apseogage.simulation.optimization.application;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import com.ssafy.apseogage.simulation.optimization.domain.OptimizationResultState;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeResult;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;

/**
 * CARD-06 (운영 유형 적용·자동 배치) 실행
 * (BE-033 Spec 2026-09-14-be033-auto-placement-candidate-search,
 * Spec 2026-09-18-optimization-search-capacity §4).
 *
 * <p><b>{@code autoPlace=true} 는 조합 수와 무관하게 비동기 Job 이다.</b> 예전에는
 * {@code N <= n-target}(200) 이면 이 요청 스레드가 직접 전수 탐색해 {@code 200} 을 돌려주는
 * 동기 경로(Track A)가 있었다. 그 경로는 응답 전에 {@code jobId} 가 없어 취소 버튼을 달 수
 * 없었고(FR-JOB-008 미충족), 그러면서도 {@code simulation_job} 을 최대 60초 {@code RUNNING} 으로
 * 붙잡아 같은 사업장의 다른 Job 을 워커가 선점하지 못하게 했다. Track A 도 어차피
 * {@code simulation_job} 행을 만들고 있었으므로 그 {@code jobId} 를 사용자에게 돌려주는 쪽으로
 * 통일했다.
 *
 * <p>{@code autoPlace=false}(탐색 없이 현재 배치만 평가)는 그대로 동기 {@code 200} 이다 —
 * Twin 조회 한 번과 12개월 투영 한 번이라 Job 으로 뺄 이유가 없다.
 *
 * <p>접수는 {@link SimulationJobIntake#accept}를 그대로 호출한다 — 멱등성·Outbox 는 이미
 * 완성된 계약이라 이 클래스가 새로 만들지 않는다.
 */
@Service
public class OperatingProfileService {

	private final JdbcScenarioVersionRepository versions;
	private final DataSource dataSource;
	private final TwinSnapshotPort twins;
	private final SimulationJobIntake intake;

	public OperatingProfileService(
			JdbcScenarioVersionRepository versions,
			DataSource dataSource,
			TwinSnapshotPort twins,
			SimulationJobIntake intake) {
		this.versions = versions;
		this.dataSource = dataSource;
		this.twins = twins;
		this.intake = intake;
	}

	/**
	 * @param businessId 권한 경계
	 * @param storeId 분석 단위
	 * @param scenarioId 대상 시나리오
	 * @param policy 요청 본문의 운영 유형 정책 — CARD-07 승인 전이라 {@code scenario_version}에서
	 *     읽지 않는다(BE-032 승인 전 값은 요청이 정본이다)
	 * @param autoPlace {@code false}면 탐색 없이 현재 배치 그대로 평가만 한다
	 * @param expectedScenarioVersion 낙관적 잠금 기준 버전
	 * @param expectedTwinVersion 이 요청이 고정할 Twin 버전 — 서버가 "최신"을 해석하지 않는다(BR-020)
	 * @param idempotencyKey {@code autoPlace=true}(202 접수)에만 쓰인다. {@code autoPlace=false}는
	 *     저장 없이 계산만 하므로 재요청을 합칠 대상이 없다
	 */
	public record Command(
			long businessId, long storeId, String scenarioId, OperatingPolicy policy, boolean autoPlace,
			long expectedScenarioVersion, long expectedTwinVersion, String idempotencyKey, String requestId,
			Long requestedByUserId) {
		public Command(long businessId, long storeId, String scenarioId, OperatingPolicy policy, boolean autoPlace,
				long expectedScenarioVersion, long expectedTwinVersion, String idempotencyKey, String requestId) {
			this(businessId, storeId, scenarioId, policy, autoPlace, expectedScenarioVersion,
					expectedTwinVersion, idempotencyKey, requestId, null);
		}
	}

	/** 응답 판별 — {@code autoPlace=false}(동기)는 {@code body}, {@code autoPlace=true}(비동기)는 {@code accepted}만 채운다. */
	public record Outcome(SyncBody body, AcceptedJob accepted) {

		public boolean isAsync() {
			return accepted != null;
		}
	}

	public record AcceptedJob(String jobId, String type, String status, boolean reused) {
	}

	public record SyncBody(
			String resultKind,
			OperatingPolicy operatingPolicy,
			Source source,
			List<Placement> placements,
			GoalEvaluation goalEvaluation,
			SearchEvidence searchEvidence,
			long scenarioVersion,
			String optimizationId) {
	}

	public record Source(long scenarioVersion, long twinVersion, String engineVersion, String policyVersion) {
	}

	public record Placement(String cardId, List<YearMonth> executionMonths, int runDurationMonths, String reason) {
	}

	public record SearchEvidence(
			int generatedCandidates, int evaluatedCandidates, int rejectedByConstraint, int retryCount,
			boolean searchComplete, String selectionBasis, String resultState, int reductionRounds) {
	}

	public Outcome evaluate(Command command) {
		Objects.requireNonNull(command, "command");

		JdbcScenarioVersionRepository.Version version = versions.current(
				command.businessId(), command.storeId(), command.scenarioId(), false);
		if (version.versionNo() != command.expectedScenarioVersion()) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}

		// BE-034 가 접수 경로에 만든 카드 입력 검증을 동기 경로도 탄다. 이걸 건너뛰면 같은
		// CARD-06 이 조합 수에 따라 다르게 동작한다 — 비동기는 422 INCOMPLETE_CARD_EXISTS("필수값이
		// 없다")인데 동기는 그 카드가 전개 실패로 빠져 422 NO_VALID_PLACEMENT("현금이 부족하다")가
		// 된다. 사용자가 빈 입력란 대신 금액·기간을 고치러 가게 만드는 잘못된 안내다.
		intake.rejectIfInvalidCardInputs(version.versionId());

		List<CardSnapshot> cards = new JdbcCardSnapshotRepository(dataSource).findAll(version.versionId())
				.stream().filter(CardSnapshot::eligibleForOptimization).toList();

		if (!command.autoPlace()) {
			return new Outcome(evaluateWithoutSearch(command, version, cards), null);
		}

		Map<String, List<YearMonth>> searchSpace = collectAllowedMonths(cards);
		if (searchSpace.isEmpty()) {
			throw new BusinessException(ErrorCode.NO_SEARCHABLE_VARIABLE);
		}
		// 조합 수와 무관하게 Job 으로 접수한다(Spec 2026-09-18-optimization-search-capacity §4·§5).
		// 예전에는 N<=n-target(200) 이면 이 요청 스레드가 직접 탐색해 200 을 돌려줬는데, 그 경로는
		// 응답 전에 jobId 가 없어 취소 버튼을 달 수 없었다(FR-JOB-008 미충족). 그러면서도 Job 을
		// 최대 60초 RUNNING 으로 붙잡아 같은 사업장의 다른 Job 을 막았다. 어차피 Track A 도
		// simulation_job 행을 만들고 있었으므로, 그 jobId 를 사용자에게 돌려주는 쪽으로 통일한다.
		//
		// 크기로 거부하지 않는다. 한동안 "long 오버플로(셀 수 없는 입력)" 하나만 422 로 남겨
		// 뒀는데, 그 근거는 "축소기에 넘길 currentN 을 만들 수 없다"였다. 축소기가 정확한 N 대신
		// AutoPlacementSearch.exceeds(목표를 넘었나)만 보게 바뀌면서 그 근거가 사라졌다 —
		// 그리고 하필 그 오버플로 구간이 최대 부하(카드 20장 × 12개월 = 12²⁰)라, 남겨 두면
		// 축소가 가장 필요한 요청을 접수에서 막는 꼴이었다(FR-OPT-003, OQ-058 과 같은 함정).
		return new Outcome(null, acceptTrackB(command, version));
	}

	/** {@code autoPlace=false} — 탐색 없이 현재 저장된 실행 월 그대로 평가한다(card.md CARD-06 §1). */
	private SyncBody evaluateWithoutSearch(
			Command command, JdbcScenarioVersionRepository.Version version, List<CardSnapshot> cards) {

		TwinSnapshotPort.ProjectionInputs projections = twins.fetchProjectionInputs(
				command.businessId(), command.storeId(), command.expectedTwinVersion(), Money.ZERO,
				command.requestId(), command.requestedByUserId());

		List<ResolvedCard> resolved = new ArrayList<>();
		for (CardSnapshot card : cards) {
			List<YearMonth> months = card.executionMonths().stream()
					.map(CardSnapshot.ExecutionMonth::month).distinct().sorted().toList();
			if (!months.isEmpty()) {
				resolved.add(new ResolvedCard(card.cardId(), card.title(), card.effects(), months));
			}
		}

		// Use the version's frozen denominators; incomplete denominators stay unavailable.
		// V7 분모는 순수 Twin — 탐색이 없어 "결정 중인 카드"와 "기준"을 나눌 이유가 없다(BE-047).
		List<Money> baselineNetCashflow =
				OptimizationJobExecutor.computeBaselineNetCashflow(projections.monthly());
		GoalEvaluation goalEvaluation = OptimizationJobExecutor.evaluatePlacement(
				resolved, projections.monthly(), command.policy(),
				projections.baselineRevenue(), baselineNetCashflow, projections.baselineOperatingExpense());

		List<Placement> placements = cards.stream()
				.filter(c -> "AUTO_PLACED".equals(c.scheduleMode()))
				.map(c -> new Placement(
						c.cardId(),
						c.executionMonths().stream().map(CardSnapshot.ExecutionMonth::month).distinct().sorted().toList(),
						c.runDurationMonths() == null ? 1 : c.runDurationMonths(),
						"탐색 없이 현재 배치를 그대로 평가함(autoPlace=false)"))
				.toList();

		SearchEvidence evidence = new SearchEvidence(1, 1, 0, 0, true,
				command.policy().profileType().name(), OptimizationResultState.OPTIMAL.name(), 0);

		return new SyncBody("PREVIEW", command.policy(),
				new Source(version.versionNo(), command.expectedTwinVersion(), SimulationEngine.ENGINE_VERSION,
						command.policy().policyVersion()),
				placements, goalEvaluation, evidence, version.versionNo(), null);
	}

	/** Track B — 접수만 하고 즉시 반환한다. 실제 축소·탐색·저장은 {@code SimulationJobWorker}가 한다. */
	private AcceptedJob acceptTrackB(Command command, JdbcScenarioVersionRepository.Version version) {
		Map<String, Object> input = optimizationInput(command);
		IntakeResult result = intake.accept(new IntakeCommand(
				command.businessId(), command.storeId(), command.scenarioId(), JobType.OPTIMIZATION,
				command.expectedScenarioVersion(), command.expectedTwinVersion(), input,
				command.idempotencyKey(), command.requestId(),
				// trigger 는 REEVALUATION 전용 검증이라 OPTIMIZATION 은 null 이다 (BE-039 §구현범위 8).
				null, command.requestedByUserId()));
		return new AcceptedJob(result.jobId(), result.type(),
				result.status() == JobStatus.QUEUED ? "QUEUED" : result.status().name(), result.reused());
	}

	private static Map<String, Object> optimizationInput(Command command) {
		return Map.of("minimumReserve", 0L,
				"operatingPolicy", tools.jackson.databind.json.JsonMapper.builder().build()
						.readValue(command.policy().toJson(), Map.class), "placementScheduleVersion", 1);
	}

	/** {@code AUTO_PLACED} 카드의 허용월 — N 계산 전용이라 순위(rank)는 필요 없다. */
	private static Map<String, List<YearMonth>> collectAllowedMonths(List<CardSnapshot> cards) {
		Map<String, List<YearMonth>> byCard = new LinkedHashMap<>();
		for (CardSnapshot card : cards) {
			if (!"AUTO_PLACED".equals(card.scheduleMode()) || card.locked()) {
				continue;
			}
			List<YearMonth> allowed = card.allowedMonths().stream()
					.map(CardSnapshot.AllowedMonth::month).distinct().sorted().toList();
			if (!allowed.isEmpty()) {
				byCard.put(card.cardId(), allowed);
			}
		}
		return byCard;
	}

}
