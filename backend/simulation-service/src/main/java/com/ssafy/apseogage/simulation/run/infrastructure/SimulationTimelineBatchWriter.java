package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code simulation_timeline} 54행(DAILY 30(SCENARIO) + MONTHLY 12(SCENARIO) + MONTHLY 12(BASELINE))을
 * JDBC batch insert 한 번으로 넣는다 (Spec 2026-09-10-simulation-result-persistence §트랜잭션 경계,
 * BE-025 Spec 2026-09-11-baseline-plan-comparison §구현범위 5).
 *
 * <p>{@link SimulationTimeline}은 {@code simulation_timeline_id}가 {@code IDENTITY} 라
 * Hibernate 가 insert 를 배치로 묶지 못한다 — {@code saveAll}을 쓰면 54회 왕복이 된다.
 * 이 클래스는 {@link JdbcTemplate#batchUpdate}로 한 번의 배치 전송만 한다.
 *
 * <p>호출자의 트랜잭션 안에서 실행돼야 한다 — {@code JdbcTemplate}은 Spring 트랜잭션 동기화를
 * 따르므로 별도 커밋 경계를 만들지 않는다 (같은 커넥션·같은 트랜잭션).
 */
@Component
public class SimulationTimelineBatchWriter {

	private static final String INSERT_SQL = """
			INSERT INTO simulation.simulation_timeline
			  (simulation_run_id, granularity, period_start, period_end, axis_month_offset,
			   opening_balance, cash_in, cash_out, closing_balance, net_cash_flow, data_type, created_at,
			   confidence, events)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
			""";

	private final JdbcTemplate jdbcTemplate;

	public SimulationTimelineBatchWriter(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	/**
	 * @return 배치가 보고한 삽입 행 수의 합. {@code batchUpdate} 는 실패하면 예외를 던지므로
	 *     정상 반환된 이상 각 원소는 성공한 것으로 본다 — 이 값은 <b>{@code rows.size()}가
	 *     실제로 DB에 반영됐다는 사실</b>을 보증하지, 이 클래스 혼자서는 {@code rows}가
	 *     DAILY 30 / MONTHLY 12로 구성됐는지 보증하지 않는다(총 개수만 본다). 현재 유일한
	 *     호출자({@code SimulationJobWorker})는 {@code rows}를 만들기 <b>전에</b> 이미
	 *     {@code daily.days().size() == 30}·{@code monthly.months().size() == 12}를 확인하고,
	 *     이 결과에 대해서는 <b>삽입 후</b> 총합만 {@code != 54}로 재확인한다.
	 */
	public int insertAll(List<SimulationTimeline> rows) {
		int[] counts = jdbcTemplate.batchUpdate(INSERT_SQL, new BatchPreparedStatementSetter() {
			@Override
			public void setValues(PreparedStatement ps, int i) throws SQLException {
				SimulationTimeline row = rows.get(i);
				ps.setLong(1, row.getSimulationRunId());
				ps.setString(2, row.getGranularity());
				ps.setTimestamp(3, Timestamp.from(row.getPeriodStart()));
				ps.setTimestamp(4, Timestamp.from(row.getPeriodEnd()));
				if (row.getAxisMonthOffset() == null) {
					ps.setNull(5, Types.INTEGER);
				} else {
					ps.setInt(5, row.getAxisMonthOffset());
				}
				ps.setLong(6, row.getOpeningBalance());
				ps.setLong(7, row.getCashIn());
				ps.setLong(8, row.getCashOut());
				ps.setLong(9, row.getClosingBalance());
				ps.setLong(10, row.getNetCashFlow());
				ps.setString(11, row.getDataType());
				ps.setTimestamp(12, Timestamp.from(row.getCreatedAt()));
				if (row.getConfidence() == null) {
					ps.setNull(13, Types.VARCHAR);
				} else {
					ps.setString(13, row.getConfidence());
				}
				if (row.getEvents() == null) {
					ps.setNull(14, Types.VARCHAR);
				} else {
					ps.setString(14, row.getEvents());
				}
			}

			@Override
			public int getBatchSize() {
				return rows.size();
			}
		});
		// pgjdbc 가 reWriteBatchedInserts 로 재작성되면 개별 결과 대신 SUCCESS_NO_INFO(-2) 를
		// 돌려줄 수 있다 — 그대로 더하면 정상 삽입이 음수로 계산돼 호출자의 행 수 검증이 오작동한다.
		// 이 프로젝트는 현재 그 옵션을 켜지 않았지만(datasource 설정 어디에도 없다), 켜지더라도
		// 안전하도록 방어한다. batchUpdate 는 실패 시 예외를 던지므로 여기 도달한 값은 전부
		// 삽입된 것으로 본다.
		int total = 0;
		for (int c : counts) {
			total += (c == java.sql.Statement.SUCCESS_NO_INFO) ? 1 : c;
		}
		return total;
	}
}
