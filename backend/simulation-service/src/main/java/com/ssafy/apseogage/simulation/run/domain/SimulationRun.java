package com.ssafy.apseogage.simulation.run.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 한 번의 Engine 실행 기록 (FR-SIM-001, FR-SIM-015).
 *
 * <p><b>1 SimulationRun = 1 Twin Snapshot</b> (CLAUDE.md §6). 재현성 메타데이터를 전부 여기 둔다 —
 * "어제와 오늘 결과가 왜 달라졌는가" 에 답하려면 twinVersion·engineVersion·입력 Snapshot 이 함께 있어야 한다.
 *
 * <p>{@code twinVersionId} 는 Financial 내부 PK 의 <b>값 복사</b>다 (OQ-014). 스키마를 넘는 FK 를 걸지 않는다.
 * V1 테이블의 나머지 컬럼(후보 번호·대표 여부·Trade-off 등)은 Optimization 이 붙을 때 채운다.
 */
@Entity
@Table(name = "simulation_run")
public class SimulationRun {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "simulation_run_id", nullable = false)
	private Long simulationRunId;

	@Column(name = "public_id", nullable = false, unique = true, length = 40)
	private String publicId;

	@Column(name = "simulation_job_id", nullable = false)
	private long simulationJobId;

	/**
	 * {@code runType=BACKTEST} 는 Twin 을 거치지 않는다(SEED 백테스트, QA-009 §핵심설계 5) —
	 * {@code null} 이다 (V20). 논리 FK 라 물리 참조 무결성 문제는 없다(V1 COMMENT).
	 */
	@Column(name = "twin_version_id")
	private Long twinVersionId;

	/**
	 * {@code simulation.scenario_version} 내부 PK (nullable). 접수 시 해석되지 않았으면(과거 행) {@code null}이다.
	 *
	 * <p>결과 조회의 사업장 격리가 {@code scenario(business_id, store_id) → scenario_version →
	 * simulation_run → simulation_result} JOIN 체인으로 성립한다 — 이 값이 없으면 그 체인이 끊긴다.
	 */
	@Column(name = "scenario_version_id")
	private Long scenarioVersionId;

	/** SIMULATION / OPTIMIZATION / REEVALUATION — Job 의 jobType 그대로. */
	@Column(name = "run_type", nullable = false, length = 30)
	private String runType;

	/**
	 * Worker 가 만든 결과는 {@code FINAL} 또는 {@code REEVALUATED} 다. PREVIEW 는 이 경로를 타지
	 * 않는다 (BR-016). {@code REEVALUATION} Job 의 결과만 {@code REEVALUATED} 다 — 저장 당시
	 * 결과와 구분해 저장하기 위해서다 (BE-039, BR-048).
	 */
	@Column(name = "result_type", nullable = false, length = 30)
	private String resultType;

	@Column(name = "engine_version", nullable = false, length = 50)
	private String engineVersion;

	@Column(name = "status", nullable = false, length = 20)
	private String status;

	/** 접수 시 고정한 입력 Snapshot. 재현의 근거다 (NFR-004). */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "input_snapshot", nullable = false)
	private String inputSnapshot;

	@Column(name = "is_representative", nullable = false)
	private boolean representative;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "completed_at")
	private Instant completedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected SimulationRun() {
		// JPA
	}

	/** 성공한 실행. 결과와 같은 트랜잭션에서 저장된다. */
	public static SimulationRun completed(String publicId, long simulationJobId, Long twinVersionId,
			Long scenarioVersionId, String runType, String engineVersion, String inputSnapshot,
			Instant startedAt, Instant completedAt) {

		SimulationRun run = new SimulationRun();
		run.publicId = publicId;
		run.simulationJobId = simulationJobId;
		run.twinVersionId = twinVersionId;
		run.scenarioVersionId = scenarioVersionId;
		run.runType = runType;
		// BE-039 §구현범위 2 — REEVALUATION Job 의 결과만 REEVALUATED 다. 저장 당시 결과(FINAL)를
		// 덮어쓰지 않고 별도 result_type 으로 구분해 BR-048 불변성을 지킨다.
		// QA-009 — BACKTEST 는 PREVIEW/FINAL/REEVALUATED 어디에도 속하지 않는 별도 result_type 이다
		// (OQ-046 RESOLVED — BACKTEST 를 result_type enum 에 유지).
		run.resultType = "BACKTEST".equals(runType) ? "BACKTEST"
				: "REEVALUATION".equals(runType) ? "REEVALUATED" : "FINAL";
		run.engineVersion = engineVersion;
		run.status = JobStatus.SUCCEEDED.name();
		run.inputSnapshot = inputSnapshot;
		run.representative = true;
		run.startedAt = startedAt;
		run.completedAt = completedAt;
		run.createdAt = completedAt;
		return run;
	}

	public Long getSimulationRunId() {
		return simulationRunId;
	}

	public String getPublicId() {
		return publicId;
	}

	public long getSimulationJobId() {
		return simulationJobId;
	}

	public Long getTwinVersionId() {
		return twinVersionId;
	}

	public Long getScenarioVersionId() {
		return scenarioVersionId;
	}

	public String getEngineVersion() {
		return engineVersion;
	}
}
