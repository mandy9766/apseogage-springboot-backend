package com.ssafy.apseogage.simulation.reevaluation.application;

import com.ssafy.apseogage.simulation.common.event.Topics;
import com.ssafy.apseogage.simulation.outbox.application.OutboxAppender;
import com.ssafy.apseogage.simulation.reevaluation.domain.ScenarioRiskChange;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code SCENARIO_RISK_CHANGED} 발행 (BE-041 §구현범위 8,
 * Spec 2026-09-14-be041-active-auto-reevaluation).
 *
 * <p><b>재평가 결과 저장과 같은 트랜잭션에서 불린다.</b> 저장은 됐는데 Outbox 가 없는 창을
 * 만들지 않는다 ({@code docs/event-contract.md} §3). {@link OutboxAppender} 가
 * {@link Propagation#MANDATORY} 라 트랜잭션 밖 호출은 런타임 예외로 막힌다 —
 * 여기에도 같은 전파 속성을 걸어 호출 지점을 한 겹 더 좁힌다.
 *
 * <p>도메인 코드가 {@code KafkaTemplate} 을 직접 부르지 않는다. 발행은 commit 이후
 * {@code OutboxPublisher} 가 한다.
 */
@Service
public class ScenarioRiskChangePublisher {

	private static final Logger log = LoggerFactory.getLogger(ScenarioRiskChangePublisher.class);

	/** Outbox 의 애그리거트 구분. {@code SimulationJobIntake} 의 {@code "SIMULATION_JOB"} 과 같은 자리다. */
	private static final String AGGREGATE_TYPE = "SCENARIO";

	private final OutboxAppender outbox;

	public ScenarioRiskChangePublisher(OutboxAppender outbox) {
		this.outbox = outbox;
	}

	/**
	 * 위험도가 실제로 바뀐 경우에만 적재한다.
	 *
	 * @param occurredAt 재평가가 끝난 시각. 발행 시각이 아니다 — Outbox 에 쌓였다 늦게 나가도
	 *     이 값은 변하지 않는다 ({@code docs/event-contract.md} §1)
	 * @return 적재했으면 {@code true}
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean publishIfChanged(long businessId, long storeId, String scenarioId,
			long scenarioVersion, long twinVersion, String changeReason,
			ScenarioRiskChange change, Instant occurredAt) {

		if (!change.changed()) {
			// 세 지표가 전부 같다. 재평가는 정상적으로 끝났고 알릴 것이 없을 뿐이다 (OQ-048).
			log.debug("위험도 변화 없음 — 발행하지 않는다 scenarioId={} twinVersion={}",
					scenarioId, twinVersion);
			return false;
		}

		outbox.append(
				AGGREGATE_TYPE,
				scenarioId,
				Topics.SCENARIO_RISK_CHANGED,
				businessId,
				change.payload(storeId, scenarioId, scenarioVersion, twinVersion, changeReason),
				occurredAt);

		log.info("위험도 변화 발행 scenarioId={} twinVersion={} verdict={}->{} cashGap={}",
				scenarioId, twinVersion, change.before().verdict(), change.after().verdict(),
				change.cashGapChange());
		return true;
	}
}
