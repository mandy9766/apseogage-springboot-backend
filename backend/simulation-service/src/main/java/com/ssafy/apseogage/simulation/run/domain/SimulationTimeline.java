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
 * 시계열 한 행 — 일별 30행 또는 월별 12행 중 하나 (FR-SIM-003, BR-008, Spec
 * 2026-09-10-simulation-result-persistence §구현범위 3).
 *
 * <p>V1 이 이 테이블을 만들었지만 쓰는 코드가 없었다. 그래서 {@code granularity}에
 * {@code 'MONTH'} 같은 값이 실제로 들어간 적이 없다 — V8 이 CHECK 를 걸기 전 행 수 0 을 확인했다.
 *
 * <p><b>이 클래스는 JPA {@code save}로 쓰지 않는다.</b> {@code simulation_timeline_id}가
 * {@code GenerationType.IDENTITY}라 Hibernate 가 insert 를 배치로 묶지 못한다 — 42행을 42번
 * 왕복으로 보낸다. 대신 {@link com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineBatchWriter}가
 * JDBC batch insert 한 번으로 넣는다. 이 엔티티는 (향후) 조회 전용이다.
 */
@Entity
@Table(name = "simulation_timeline")
public class SimulationTimeline {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "simulation_timeline_id", nullable = false)
	private Long simulationTimelineId;

	@Column(name = "simulation_run_id", nullable = false)
	private long simulationRunId;

	/** {@code DAILY} / {@code MONTHLY} — V8 CHECK 가 다른 값을 막는다. */
	@Column(name = "granularity", nullable = false, length = 20)
	private String granularity;

	@Column(name = "period_start", nullable = false)
	private Instant periodStart;

	@Column(name = "period_end", nullable = false)
	private Instant periodEnd;

	/** {@code MONTHLY} 행에서만 0~11. {@code DAILY} 행은 {@code null} — 축 위치 개념이 없다. */
	@Column(name = "axis_month_offset")
	private Integer axisMonthOffset;

	@Column(name = "opening_balance", nullable = false)
	private long openingBalance;

	@Column(name = "cash_in", nullable = false)
	private long cashIn;

	@Column(name = "cash_out", nullable = false)
	private long cashOut;

	@Column(name = "closing_balance", nullable = false)
	private long closingBalance;

	@Column(name = "net_cash_flow", nullable = false)
	private long netCashFlow;

	/**
	 * {@code ACTUAL} / {@code BASELINE} / {@code SCENARIO}. DAILY 행은 계획(SCENARIO) 하나만
	 * 저장하고, MONTHLY 행은 SCENARIO 12행 + BASELINE 12행을 함께 저장한다 (BE-025,
	 * Spec 2026-09-11-baseline-plan-comparison §구현범위 5).
	 */
	@Column(name = "data_type", nullable = false, length = 20)
	private String dataType;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	/** {@code HIGH}/{@code MEDIUM}/{@code LOW}. DAILY 행에만 채운다 — MONTHLY 행은 {@code null}이다(SIM-03). */
	@Column(name = "confidence", length = 10)
	private String confidence;

	/**
	 * {@code [{eventId,label,direction,amount,status,sourceType}]}. DAILY 행에만 채운다 — MONTHLY 행은
	 * {@code null}이다(SIM-03 {@code days[].events[]} 계약).
	 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "events")
	private String events;

	protected SimulationTimeline() {
		// JPA
	}

	public SimulationTimeline(long simulationRunId, String granularity, Instant periodStart, Instant periodEnd,
			Integer axisMonthOffset, long openingBalance, long cashIn, long cashOut, long closingBalance,
			long netCashFlow, String dataType, Instant createdAt, String confidence, String events) {
		this.simulationRunId = simulationRunId;
		this.granularity = granularity;
		this.periodStart = periodStart;
		this.periodEnd = periodEnd;
		this.axisMonthOffset = axisMonthOffset;
		this.openingBalance = openingBalance;
		this.cashIn = cashIn;
		this.cashOut = cashOut;
		this.closingBalance = closingBalance;
		this.netCashFlow = netCashFlow;
		this.dataType = dataType;
		this.createdAt = createdAt;
		this.confidence = confidence;
		this.events = events;
	}

	public Long getSimulationTimelineId() {
		return simulationTimelineId;
	}

	public long getSimulationRunId() {
		return simulationRunId;
	}

	public String getGranularity() {
		return granularity;
	}

	public Instant getPeriodStart() {
		return periodStart;
	}

	public Instant getPeriodEnd() {
		return periodEnd;
	}

	public Integer getAxisMonthOffset() {
		return axisMonthOffset;
	}

	public long getOpeningBalance() {
		return openingBalance;
	}

	public long getCashIn() {
		return cashIn;
	}

	public long getCashOut() {
		return cashOut;
	}

	public long getClosingBalance() {
		return closingBalance;
	}

	public long getNetCashFlow() {
		return netCashFlow;
	}

	public String getDataType() {
		return dataType;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public String getConfidence() {
		return confidence;
	}

	public String getEvents() {
		return events;
	}
}
