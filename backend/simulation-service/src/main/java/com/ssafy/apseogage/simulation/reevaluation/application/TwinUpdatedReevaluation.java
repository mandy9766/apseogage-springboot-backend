package com.ssafy.apseogage.simulation.reevaluation.application;

import com.ssafy.apseogage.simulation.common.config.KafkaConsumerErrorConfig.UnsupportedSchemaVersionException;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.run.application.IdempotencyGuard;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeResult;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.domain.ProcessedEvent;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioRepository;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioRepository.ActivePlan;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * ACTIVE-only automatic admission (S15P21A308-289 / BE-041, FR-RES-021).
 * Kafka threads only persist Jobs; Workers calculate against their pinned Twin.
 * Event claims, same-store queue supersession and Job/Outbox admission commit together.
 * Failed transactions remain redeliverable. RUNNING and user-requested Jobs are preserved.
 * This is the LIVE consumer; historical replay/notification suppression is a separate operation.
 */
@Service
public class TwinUpdatedReevaluation {

	private static final Logger log = LoggerFactory.getLogger(TwinUpdatedReevaluation.class);

	/**
	 * 멱등 키의 {@code processor}. {@code SimulationJobExecutor.PROCESSOR} 와 <b>다른 값</b>이라
	 * 같은 {@code eventId} 를 두 Consumer 가 각자 한 번씩 처리할 수 있다
	 * ({@link ProcessedEvent} javadoc 이 이 경우를 명시한다).
	 */
	public static final String PROCESSOR = "twin-updated-reevaluation";

	/** 처리 로직 버전. 계산이 틀렸다는 것을 나중에 알았을 때 이 값을 올려 과거를 다시 돌린다. */
	public static final String PROCESSOR_VERSION = "1.0.0";

	private static final int MAX_SCHEMA_VERSION = EventEnvelope.CURRENT_SCHEMA_VERSION;

	private final IdempotencyGuard guard;
	private final JdbcScenarioRepository scenarios;
	private final SimulationJobRepository jobs;
	private final SimulationJobIntake intake;
	private final TransactionTemplate transaction;
	private final Clock clock;
	private final JdbcTemplate jdbc;

	public TwinUpdatedReevaluation(IdempotencyGuard guard, JdbcScenarioRepository scenarios,
			SimulationJobRepository jobs, SimulationJobIntake intake,
			TransactionTemplate transaction, Clock clock, JdbcTemplate jdbc) {
		this.guard = guard;
		this.scenarios = scenarios;
		this.jobs = jobs;
		this.intake = intake;
		this.transaction = transaction;
		this.clock = clock;
		this.jdbc = jdbc;
	}

	/** Claim, supersession and admission commit together; failures remain redeliverable. */
	public void onTwinUpdated(EventEnvelope envelope, Map<String, Object> payload) {
		if (!envelope.isSupportedBy(MAX_SCHEMA_VERSION)) {
			throw new UnsupportedSchemaVersionException(envelope.eventType(), envelope.schemaVersion(), MAX_SCHEMA_VERSION);
		}
		if (!"FINANCIAL_TWIN_UPDATED".equals(envelope.eventType()) || envelope.businessId() <= 0)
			throw new IllegalArgumentException("Invalid Twin update envelope");
		long businessId = envelope.businessId();
		long twinVersion = requiredLong(payload, "twinVersion");
		long storeId = requiredLong(payload, "storeId");
		String reason = payload.get("changeReason") == null ? null : String.valueOf(payload.get("changeReason"));
		transaction.executeWithoutResult(status -> {
			// Released on commit/rollback; distinct namespace from worker/lifecycle locks.
			jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
					(rs, row) -> 1, "be041:" + businessId);
			if (!guard.claim(envelope, PROCESSOR, PROCESSOR_VERSION, ProcessedEvent.Mode.LIVE)) return;
			Optional<ActivePlan> active = scenarios.findActive(businessId);
			if (active.isEmpty() || active.get().storeId() != storeId) return;
			ActivePlan plan = active.get();
			Long newest = jdbc.queryForObject("""
					SELECT max(twin_version_no) FROM simulation.simulation_job
					WHERE business_id=? AND store_id=?
					AND job_type='REEVALUATION' AND trigger_type='TWIN_UPDATED'
					""", Long.class, businessId, storeId);
			if (newest != null && newest > twinVersion) return;
			jobs.cancelSupersededAutoReevaluations(businessId, storeId, twinVersion, clock.instant());
			String eventId = envelope.eventId().toString();
			IntakeResult result = intake.accept(new IntakeCommand(businessId, storeId, plan.scenarioId(),
					JobType.REEVALUATION, plan.versionNo(), twinVersion, input(plan, reason),
					eventId, eventId, SimulationJobIntake.TWIN_UPDATED_TRIGGER));
			log.info("ACTIVE auto reevaluation admitted businessId={} storeId={} twinVersion={} jobId={} reused={}",
					businessId, storeId, twinVersion, result.jobId(), result.reused());
		});
	}

	/**
	 * 자동 경로의 계산 입력.
	 *
	 * <p>{@code minimumReserve} 는 계약 §입력 Snapshot 의 "서버 확인 {@code minimumReserveAmount}" 다.
	 * HTTP 경로는 Gateway 가 확인해 넘기지만 여기엔 요청자가 없으므로 저장된
	 * {@code scenario_version.effective_reserve_amount} 를 쓴다.
	 * <b>누락을 0 원으로 보정하지 않는다</b>(계약 §입력 Snapshot) — 값이 없으면 키 자체를 넣지 않고
	 * {@code SimulationInput} 의 기본값 처리에 맡긴다.
	 *
	 * <p>{@code changeReason} 은 계산 인자가 아니라 <b>전달값</b>이다. Consumer 가 받은 값을
	 * {@code SCENARIO_RISK_CHANGED} 까지 그대로 넘겨야 하는데(OQ-048) 그 사이에 Worker 가 있고
	 * 둘을 잇는 통로는 Job 행뿐이다. {@code SimulationInput.parse} 는 모르는 키를 무시하므로
	 * Engine 동작은 바뀌지 않는다. 요청 해시에 섞이지만 REEVALUATION 의 중복 판정은
	 * {@code simulation_job_reevaluation_basis_uq}(시나리오 버전 + Twin 버전 + 엔진 버전)가 하므로
	 * 판정 결과가 달라지지 않는다 — 같은 Twin 버전에 {@code changeReason} 이 둘일 수 없다.
	 */
	private static Map<String, Object> input(ActivePlan plan, String changeReason) {
		Map<String, Object> input = new LinkedHashMap<>();
		if (plan.effectiveReserveAmount() != null) {
			input.put("minimumReserve", plan.effectiveReserveAmount());
		}
		if (changeReason != null) {
			input.put("changeReason", changeReason);
		}
		return input;
	}

	/**
	 * payload 필수 숫자 필드.
	 *
	 * <p>{@link IllegalArgumentException} 은 에러 핸들러가 <b>재시도 없이 DLT</b> 로 보낸다
	 * ({@code KafkaConsumerErrorConfig}). 필드가 빠진 이벤트는 다시 받아도 그대로다.
	 */
	private static long requiredLong(Map<String, Object> payload, String field) {
		Object value = payload.get(field);
		if (!(value instanceof Number)) throw new IllegalArgumentException("Missing numeric " + field);
		try {
			long parsed = new java.math.BigDecimal(value.toString()).longValueExact();
			if (parsed <= 0) throw new IllegalArgumentException("Non-positive " + field);
			return parsed;
		} catch (ArithmeticException | NumberFormatException invalid) {
			throw new IllegalArgumentException("Invalid integer " + field);
		}
	}
}
