package com.ssafy.apseogage.simulation.backtest.infrastructure;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code simulation.backtest_run} 저장·조회 (QA-009 Spec §구현범위 7, V20 Migration).
 *
 * <p>{@code JdbcOptimizationRunRepository}와 같은 패턴이다 — 완료 시점 한 번만 저장하고,
 * 진행 정보는 {@code simulation_job}(JOB-01)이 담당한다.
 */
public class JdbcBacktestRunRepository {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcBacktestRunRepository(DataSource dataSource) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	/**
	 * @param maeWape 6개 값: netCashFlowMae, netCashFlowWape, balanceMae, salesMae(항상 null),
	 *     salesWape(항상 null), expenseMae/expenseWape(항상 null) — 매출·비용은 생산자가 없다
	 *     (OQ-031·OQ-036, §제외범위)
	 * @return 이 실행의 {@code public_id} (BT-02 {@code backtestId})
	 */
	public String save(long simulationRunId, Instant trainStart, Instant trainEnd,
			Instant validationStart, Instant validationEnd, String datasetType, String dataVersion,
			Long netCashFlowMae, BigDecimal netCashFlowWape, Long balanceMae,
			java.time.LocalDate evaluationBaseMonth, int sampleCount,
			Map<String, Object> evaluationMethod, Map<String, Object> metricsByHorizon,
			Object benchmarks, Map<String, Object> versions, Object limitations,
			Map<String, Object> wapeUnavailableReasons, Instant createdAt) {

		String publicId = PublicId.generate(PublicId.Prefix.BACKTEST).value();

		MapSqlParameterSource params = new MapSqlParameterSource()
				.addValue("simulationRunId", simulationRunId)
				.addValue("trainStartAt", offsetDateTime(trainStart))
				.addValue("trainEndAt", offsetDateTime(trainEnd))
				.addValue("validationStartAt", offsetDateTime(validationStart))
				.addValue("validationEndAt", offsetDateTime(validationEnd))
				.addValue("datasetType", datasetType)
				.addValue("dataVersion", dataVersion)
				.addValue("status", "SUCCEEDED")
				.addValue("netCashFlowMae", netCashFlowMae)
				.addValue("netCashFlowWape", netCashFlowWape)
				.addValue("balanceMae", balanceMae)
				.addValue("evaluationBaseMonth", evaluationBaseMonth)
				.addValue("sampleCount", sampleCount)
				.addValue("evaluationMethod", writeJson(evaluationMethod))
				.addValue("metricsByHorizon", writeJson(metricsByHorizon))
				.addValue("benchmarks", writeJson(benchmarks))
				.addValue("versions", writeJson(versions))
				.addValue("limitations", writeJson(limitations))
				.addValue("wapeUnavailableReasons", writeJson(wapeUnavailableReasons))
				.addValue("createdAt", offsetDateTime(createdAt))
				.addValue("publicId", publicId);

		jdbc.update(
				"""
				INSERT INTO simulation.backtest_run
				  (simulation_run_id, train_start_at, train_end_at, validation_start_at, validation_end_at,
				   dataset_type, data_version, status, net_cash_flow_mae, net_cash_flow_wape, balance_mae,
				   evaluation_base_month, sample_count, evaluation_method, metrics_by_horizon, benchmarks,
				   versions, limitations, wape_unavailable_reasons, created_at, public_id)
				VALUES
				  (:simulationRunId, :trainStartAt, :trainEndAt, :validationStartAt, :validationEndAt,
				   :datasetType, :dataVersion, :status, :netCashFlowMae, :netCashFlowWape, :balanceMae,
				   :evaluationBaseMonth, :sampleCount, CAST(:evaluationMethod AS jsonb),
				   CAST(:metricsByHorizon AS jsonb), CAST(:benchmarks AS jsonb), CAST(:versions AS jsonb),
				   CAST(:limitations AS jsonb), CAST(:wapeUnavailableReasons AS jsonb), :createdAt, :publicId)
				""",
				params);

		return publicId;
	}

	/** BT-02 조회. {@code businessId}·{@code storeId} 는 {@code simulation_job} 을 거쳐 확인한다(NFR-007). */
	public Optional<PersistedRun> findByPublicId(long businessId, long storeId, String publicId) {
		try {
			PersistedRun run = jdbc.queryForObject(
					"""
					SELECT b.public_id, b.status, b.train_start_at, b.train_end_at,
					       b.validation_start_at, b.validation_end_at, b.dataset_type, b.data_version,
					       b.net_cash_flow_mae, b.net_cash_flow_wape::text AS net_cash_flow_wape,
					       b.balance_mae, b.evaluation_base_month, b.sample_count,
					       b.evaluation_method::text AS evaluation_method,
					       b.metrics_by_horizon::text AS metrics_by_horizon,
					       b.benchmarks::text AS benchmarks, b.versions::text AS versions,
					       b.limitations::text AS limitations,
					       b.wape_unavailable_reasons::text AS wape_unavailable_reasons,
					       j.twin_version_no
					FROM simulation.backtest_run b
					JOIN simulation.simulation_run r ON r.simulation_run_id = b.simulation_run_id
					JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
					WHERE b.public_id = :publicId AND j.business_id = :businessId AND j.store_id = :storeId
					""",
					new MapSqlParameterSource()
							.addValue("publicId", publicId)
							.addValue("businessId", businessId)
							.addValue("storeId", storeId),
					(rs, rowNum) -> new PersistedRun(
							rs.getString("public_id"),
							rs.getString("status"),
							rs.getObject("train_start_at", OffsetDateTime.class).toInstant(),
							rs.getObject("train_end_at", OffsetDateTime.class).toInstant(),
							rs.getObject("validation_start_at", OffsetDateTime.class).toInstant(),
							rs.getObject("validation_end_at", OffsetDateTime.class).toInstant(),
							rs.getString("dataset_type"),
							rs.getString("data_version"),
							readMae(rs.getBigDecimal("net_cash_flow_mae")),
							readDecimal(rs.getString("net_cash_flow_wape")),
							readMae(rs.getBigDecimal("balance_mae")),
							rs.getObject("evaluation_base_month", java.time.LocalDate.class),
							(Integer) rs.getObject("sample_count"),
							readJson(rs.getString("evaluation_method")),
							readJson(rs.getString("metrics_by_horizon")),
							readJson(rs.getString("benchmarks")),
							readJson(rs.getString("versions")),
							readJson(rs.getString("limitations")),
							readJson(rs.getString("wape_unavailable_reasons")),
							rs.getLong("twin_version_no")));
			return Optional.of(run);
		} catch (EmptyResultDataAccessException notFound) {
			return Optional.empty();
		}
	}

	/** JOB-01 {@code resultRef} 조립용 — {@code jobType=BACKTEST} Job 이 성공하면 이 값으로 이어진다. */
	public Optional<String> findPublicIdBySimulationJobId(long simulationJobId) {
		return jdbc.query(
				"""
				SELECT b.public_id FROM simulation.backtest_run b
				JOIN simulation.simulation_run r ON r.simulation_run_id = b.simulation_run_id
				WHERE r.simulation_job_id = :jobId
				""",
				new MapSqlParameterSource().addValue("jobId", simulationJobId),
				(rs, rowNum) -> rs.getString("public_id"))
				.stream().findFirst();
	}

	/**
	 * BT-02 응답 조립에 필요한 저장값. JSON 필드는 {@code Object}(Map/List)로 이미 역직렬화돼 있다.
	 *
	 * @param twinVersion 접수 시 고정한 Twin 버전 번호 — {@code simulation_job.twin_version_no}
	 *     (bt.md {@code dataset.twinVersion}, 필수). BACKTEST 도 requestHash 에 twinVersion 을
	 *     포함하므로(simulation-job-contract.md:35) 이 값은 "접수 시 사용자가 보낸 값"과 항상 같다.
	 */
	public record PersistedRun(
			String backtestId, String status, Instant trainStart, Instant trainEnd,
			Instant validationStart, Instant validationEnd, String datasetType, String dataVersion,
			Long netCashFlowMae, BigDecimal netCashFlowWape, Long balanceMae,
			java.time.LocalDate evaluationBaseMonth, Integer sampleCount,
			Object evaluationMethod, Object metricsByHorizon, Object benchmarks, Object versions,
			Object limitations, Object wapeUnavailableReasons, long twinVersion) {
	}

	private static BigDecimal readDecimal(String text) {
		return text == null ? null : new BigDecimal(text);
	}

	/**
	 * {@code net_cash_flow_mae}·{@code balance_mae} 는 {@code DECIMAL(20,4)} 컬럼이다(V1) — MAE
	 * 자체는 항상 원 단위 정수지만, JDBC 드라이버는 이 컬럼을 {@code BigDecimal} 로 돌려준다.
	 * {@code Long} 으로 캐스팅하면 {@code ClassCastException} 이 난다.
	 */
	private static Long readMae(BigDecimal value) {
		return value == null ? null : value.longValueExact();
	}

	private static String writeJson(Object value) {
		return value == null ? null : JSON.writeValueAsString(value);
	}

	private static Object readJson(String json) {
		return json == null ? null : JSON.readValue(json, Object.class);
	}

	private static OffsetDateTime offsetDateTime(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
