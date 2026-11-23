package com.ssafy.apseogage.simulation.run.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SIM-02·SIM-03 조회 전용 — {@code simulation_result} 한 행을 사업장 격리를 지킨 채 읽는다.
 *
 * <p><b>사업장 격리는 {@code scenario(business_id, store_id) → scenario_version → simulation_run →
 * simulation_result} JOIN 체인으로 성립한다</b> (NFR-007, BE-021~027 보완 메모 §1-1).
 * {@code simulation_run.scenario_version_id} 가 접수 시점에 해석되지 않은 과거 행(§1-1 이전)은
 * 이 JOIN 에 매칭되지 않는다 — 부분적으로 격리되지 않은 값을 반환하기보다 조회되지 않는 쪽을 택한다.
 *
 * <p>다른 JPA Repository 와 달리 JDBC 를 직접 쓴다 — {@code scenario}·{@code scenario_version} 은
 * 이 기능의 JPA 엔티티가 아니고(scenario 패키지 소유), 여러 테이블을 한 번에 읽는 조회 전용 질의라
 * {@code JdbcScenarioVersionRepository} 와 같은 패턴을 따른다.
 */
@Repository
public class SimulationResultDetailRepository {

	private final NamedParameterJdbcTemplate jdbc;

	public SimulationResultDetailRepository(DataSource dataSource) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	/**
	 * SIM-02·SIM-03 이 함께 쓰는 원본 행. JSON 컬럼은 텍스트 그대로 담아 호출자가 필요한 키만 읽는다.
	 *
	 * <p><b>{@code runType} 은 {@code simulation_run.result_type}(FINAL/REEVALUATED/PREVIEW/
	 * BACKTEST)을 담는다</b> — 이름이 같은 {@code simulation_run.run_type} 컬럼이 아니다.
	 * 이 어긋남이 SIM-02 응답 필드명 사고의 원인이었고, 응답에서는 {@code resultKind} 로
	 * 나간다 (BE-044, OQ-046 ①). 컬럼 rename 은 별도 작업이라 여기 이름은 유지한다.
	 */
	public record ResultRow(
			long simulationRunId,
			String resultPublicId,
			String scenarioPublicId,
			String runType,
			String engineVersion,
			long twinVersionNo,
			long scenarioVersionNo,
			long twinVersionId,
			long scenarioVersionId,
			LocalDate baseMonth,
			String riskVerdict,
			long minimumBalance,
			Instant minimumBalanceAt,
			long maximumShortfall,
			Long minimumReserveMargin,
			long effectiveReserveAmount,
			long endingBalance,
			Instant firstCashGapAt,
			Instant cashGapRecoveryAt,
			Instant firstReserveBreachAt,
			Instant reserveRecoveryAt,
			String dailyRiskBasisJson,
			LocalDate firstCashGapMonth,
			LocalDate firstReserveBreachMonth,
			Long minimumMonthEndBalance,
			LocalDate minimumMonthEndBalanceMonth,
			Long maximumMonthEndShortfall,
			Long minimumGoalMargin,
			LocalDate cashGapRecoveryMonth,
			LocalDate reserveRecoveryMonth,
			Integer reserveBreachMonthCount,
			String monthlyRiskBasisJson,
			String currentMonthBasisJson,
			Long threeMonthNetCashFlow,
			Long annualNetCashFlow,
			Long averageMonthlyNetCashFlow,
			Integer negativeNetCashFlowMonthCount,
			String profileEvaluationJson,
			String assumptionSnapshotJson,
			String causeContributionsJson,
			String comparisonMetricsJson,
			String dataBasisLimitationsJson) {
	}

	public Optional<ResultRow> find(long businessId, long storeId, String resultPublicId) {
		return jdbc.query("""
				SELECT
				  r.simulation_run_id, r.public_id AS result_public_id, s.public_id AS scenario_public_id,
				  run.result_type, run.engine_version,
				  job.twin_version_no, sv.version_no AS scenario_version_no,
				  run.twin_version_id, run.scenario_version_id,
				  r.base_month, r.risk_verdict,
				  r.minimum_balance, r.minimum_balance_at, r.maximum_shortfall, r.minimum_reserve_margin,
				  r.effective_reserve_amount, r.ending_balance,
				  r.first_cash_gap_at, r.cash_gap_recovery_at, r.first_reserve_breach_at, r.reserve_recovery_at,
				  r.daily_risk_basis::text AS daily_risk_basis,
				  r.first_cash_gap_month, r.first_reserve_breach_month,
				  r.minimum_month_end_balance, r.minimum_month_end_balance_month,
				  r.maximum_month_end_shortfall, r.minimum_goal_margin,
				  r.cash_gap_recovery_month, r.reserve_recovery_month, r.reserve_breach_month_count,
				  r.monthly_risk_basis::text AS monthly_risk_basis,
				  r.current_month_basis::text AS current_month_basis,
				  r.three_month_net_cash_flow, r.annual_net_cash_flow, r.average_monthly_net_cash_flow,
				  r.negative_net_cash_flow_month_count,
				  r.profile_evaluation::text AS profile_evaluation,
				  r.assumption_snapshot::text AS assumption_snapshot,
				  r.cause_contributions::text AS cause_contributions,
				  r.comparison_metrics::text AS comparison_metrics,
				  r.data_basis_limitations::text AS data_basis_limitations
				FROM simulation.simulation_result r
				JOIN simulation.simulation_run run ON run.simulation_run_id = r.simulation_run_id
				JOIN simulation.scenario_version sv ON sv.scenario_version_id = run.scenario_version_id
				JOIN simulation.scenario s ON s.scenario_id = sv.scenario_id
				JOIN simulation.simulation_job job ON job.simulation_job_id = run.simulation_job_id
				WHERE r.public_id = :resultId AND s.business_id = :businessId AND s.store_id = :storeId
				""",
				Map.of("resultId", resultPublicId, "businessId", businessId, "storeId", storeId),
				(rs, row) -> new ResultRow(
						rs.getLong("simulation_run_id"),
						rs.getString("result_public_id"),
						rs.getString("scenario_public_id"),
						rs.getString("result_type"),
						rs.getString("engine_version"),
						rs.getLong("twin_version_no"),
						rs.getLong("scenario_version_no"),
						rs.getLong("twin_version_id"),
						rs.getLong("scenario_version_id"),
						rs.getObject("base_month", LocalDate.class),
						rs.getString("risk_verdict"),
						rs.getLong("minimum_balance"),
						instant(rs.getTimestamp("minimum_balance_at")),
						rs.getLong("maximum_shortfall"),
						(Long) rs.getObject("minimum_reserve_margin"),
						rs.getLong("effective_reserve_amount"),
						rs.getLong("ending_balance"),
						instant(rs.getTimestamp("first_cash_gap_at")),
						instant(rs.getTimestamp("cash_gap_recovery_at")),
						instant(rs.getTimestamp("first_reserve_breach_at")),
						instant(rs.getTimestamp("reserve_recovery_at")),
						rs.getString("daily_risk_basis"),
						rs.getObject("first_cash_gap_month", LocalDate.class),
						rs.getObject("first_reserve_breach_month", LocalDate.class),
						(Long) rs.getObject("minimum_month_end_balance"),
						rs.getObject("minimum_month_end_balance_month", LocalDate.class),
						(Long) rs.getObject("maximum_month_end_shortfall"),
						(Long) rs.getObject("minimum_goal_margin"),
						rs.getObject("cash_gap_recovery_month", LocalDate.class),
						rs.getObject("reserve_recovery_month", LocalDate.class),
						(Integer) rs.getObject("reserve_breach_month_count"),
						rs.getString("monthly_risk_basis"),
						rs.getString("current_month_basis"),
						(Long) rs.getObject("three_month_net_cash_flow"),
						(Long) rs.getObject("annual_net_cash_flow"),
						(Long) rs.getObject("average_monthly_net_cash_flow"),
						(Integer) rs.getObject("negative_net_cash_flow_month_count"),
						rs.getString("profile_evaluation"),
						rs.getString("assumption_snapshot"),
						rs.getString("cause_contributions"),
						rs.getString("comparison_metrics"),
						rs.getString("data_basis_limitations")))
				.stream().findFirst();
	}

	/**
	 * {@code timestamptz} → {@code Instant}. PostgreSQL JDBC 드라이버가
	 * {@code rs.getObject(col, Instant.class)} 를 지원하지 않아({@code ResultExplanationReader} 와 같은
	 * 이유) {@code getTimestamp} 로 읽고 직접 변환한다.
	 */
	private static Instant instant(Timestamp ts) {
		return ts == null ? null : ts.toInstant();
	}
}
