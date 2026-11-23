package com.ssafy.apseogage.simulation.backtest.infrastructure;

import com.ssafy.apseogage.simulation.backtest.application.BacktestExecutor.MonthResult;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * {@code simulation.backtest_timeline} 저장 (QA-009 Spec §구현범위 7).
 *
 * <p>검증 3개월(2026-06·07·08) 각각 한 행 — {@code simulation_timeline}과 달리 SCENARIO/BASELINE
 * 두 축으로 나뉘지 않는다. {@code predicted_sales}·{@code actual_sales}·{@code predicted_expense}·
 * {@code actual_expense} 는 항상 {@code NULL} 이다(V20) — 예측값은 예측 생산자가 없고(OQ-031·
 * OQ-036), 실적값은 매출·비용 분류 축 자체가 없고 집계 방식도 정해지지 않아(OQ-053) 0 으로 채우면
 * 근거 없는 확정값이 된다(FR-TWIN-008).
 */
public class JdbcBacktestTimelineRepository {

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcBacktestTimelineRepository(DataSource dataSource) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	/** @return 저장한 행 수 — 호출자가 {@code monthly.size()} 와 대조해 부분 저장을 잡는다 */
	public int saveAll(long backtestRunId, List<MonthResult> monthly, Instant createdAt) {
		int[] counts = jdbc.batchUpdate(
				"""
				INSERT INTO simulation.backtest_timeline
				  (backtest_run_id, period_start, period_end, predicted_sales, actual_sales,
				   predicted_expense, actual_expense, predicted_net_cash_flow, actual_net_cash_flow,
				   predicted_closing_balance, actual_closing_balance, balance_difference, created_at)
				VALUES
				  (:backtestRunId, :periodStart, :periodEnd, NULL, NULL, NULL, NULL,
				   :predictedNetCashFlow, :actualNetCashFlow, :predictedClosingBalance,
				   :actualClosingBalance, :balanceDifference, :createdAt)
				""",
				monthly.stream()
						.map(m -> new MapSqlParameterSource()
								.addValue("backtestRunId", backtestRunId)
								.addValue("periodStart", offsetDateTime(m.month().atDay(1)))
								.addValue("periodEnd", offsetDateTime(m.month().atEndOfMonth()))
								.addValue("predictedNetCashFlow", m.predictedNetCashFlow())
								.addValue("actualNetCashFlow", m.actualNetCashFlow())
								.addValue("predictedClosingBalance", m.predictedClosingBalance())
								.addValue("actualClosingBalance", m.actualClosingBalance())
								.addValue("balanceDifference", m.balanceDifference())
								.addValue("createdAt", offsetDateTime(createdAt)))
						.toArray(MapSqlParameterSource[]::new));

		// pgjdbc 가 reWriteBatchedInserts 로 INSERT 를 재작성하면 개별 건수 대신
		// SUCCESS_NO_INFO(-2) 를 돌려준다 — 그대로 더하면 정상 삽입이 음수로 계산돼 호출자의
		// 행 수 검증이 오작동한다(SimulationTimelineBatchWriter 와 같은 방어).
		int inserted = 0;
		for (int c : counts) {
			inserted += (c == java.sql.Statement.SUCCESS_NO_INFO) ? 1 : c;
		}
		return inserted;
	}

	/**
	 * BT-02 {@code monthly[]} — {@code backtest_run.public_id} 로 조회한다. 매출·비용 두 쌍은
	 * 항상 {@code null} 이다(V20) — 예측값은 생산자 부재(OQ-031·OQ-036), 실적값은 집계 방식 미정(OQ-053).
	 */
	public List<Map<String, Object>> findMonthlyByBacktestPublicId(String backtestPublicId) {
		return jdbc.query(
				"""
				SELECT t.period_start, t.predicted_net_cash_flow, t.actual_net_cash_flow,
				       t.predicted_closing_balance, t.actual_closing_balance, t.balance_difference
				FROM simulation.backtest_timeline t
				JOIN simulation.backtest_run b ON b.backtest_run_id = t.backtest_run_id
				WHERE b.public_id = :publicId
				ORDER BY t.period_start
				""",
				new MapSqlParameterSource().addValue("publicId", backtestPublicId),
				(rs, rowNum) -> {
					Map<String, Object> row = new LinkedHashMap<>();
					row.put("month", rs.getObject("period_start", OffsetDateTime.class)
							.toLocalDate().toString().substring(0, 7));
					row.put("actualRevenue", null);
					row.put("predictedRevenue", null);
					row.put("actualCost", null);
					row.put("predictedCost", null);
					row.put("actualNetCashFlow", rs.getLong("actual_net_cash_flow"));
					row.put("predictedNetCashFlow", rs.getLong("predicted_net_cash_flow"));
					row.put("actualEndingBalance", rs.getLong("actual_closing_balance"));
					row.put("predictedEndingBalance", rs.getLong("predicted_closing_balance"));
					row.put("balanceDiff", rs.getLong("balance_difference"));
					return row;
				});
	}

	private static OffsetDateTime offsetDateTime(java.time.LocalDate date) {
		return date.atStartOfDay().atOffset(ZoneOffset.UTC);
	}

	private static OffsetDateTime offsetDateTime(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
