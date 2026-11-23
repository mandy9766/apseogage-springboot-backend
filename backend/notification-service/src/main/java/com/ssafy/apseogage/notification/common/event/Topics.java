package com.ssafy.apseogage.notification.common.event;

/**
 * Kafka 토픽 이름.
 *
 * <p>문자열을 코드에 흩뿌리면 오타가 나고, {@code auto.create.topics.enable=false} 라
 * Producer 는 실패하고 Consumer 는 영원히 기다린다. 여기 한 곳에서만 쓴다.
 *
 * <p>토픽 생성은 {@code infra/kafka/create-topics.sh} 가 한다.
 *
 * <p>계약 정본은 {@code docs/event-contract.md} 다. 아키텍처 v53 기준 6개다.
 */
public final class Topics {

	// ── 작업 큐 ────────────────────────────────────────────────
	// 오래 걸리는 작업을 API 요청과 분리한다. 서로 순서 관계가 없다.

	/** Simulation Outbox -> Simulation A/B. 영속 접수된 Job 의 실행 요청 (FR-JOB-003, OQ-012) */
	public static final String SIMULATION_JOB_REQUESTED = "SIMULATION_JOB_REQUESTED";

	/** Financial API -> Financial Batch. 수집·동기화 Job 접수 (FR-JOB-001) */
	public static final String FINANCIAL_SYNC_REQUESTED = "FINANCIAL_SYNC_REQUESTED";

	/**
	 * Simulation -> AI. 긴 설명·리포트 비동기 생성.
	 *
	 * <p><b>토픽만 만들어 둔 상태다.</b> Producer·Consumer 가 아직 없다 —
	 * AI Service 에 Kafka 라이브러리가 없고, 완성된 설명을 저장할 경로도 정해지지 않았다
	 * (AI 는 스키마가 없으므로 Simulation Internal REST 로 콜백해야 한다).
	 * 화면에서 기다리는 설명은 이 토픽이 아니라 동기 REST 로 처리한다.
	 */
	public static final String AI_EXPLANATION_REQUESTED = "AI_EXPLANATION_REQUESTED";

	// ── 도메인 이벤트 ─────────────────────────────────────────
	// 현실 상태 변경을 전파한다. businessId 기준 순서가 보장돼야 한다.

	/** Financial -> Simulation. Twin 갱신 -> 재평가 (FR-RES-011) */
	public static final String FINANCIAL_TWIN_UPDATED = "FINANCIAL_TWIN_UPDATED";

	/** Financial -> Notification. 이상 탐지 (FR-ALERT-003) */
	public static final String ANOMALY_DETECTED = "ANOMALY_DETECTED";

	/** Simulation -> Notification. 위험도 변화 (FR-ALERT-002) */
	public static final String SCENARIO_RISK_CHANGED = "SCENARIO_RISK_CHANGED";

	// TRANSACTION_CLASSIFICATION_CORRECTED 는 만들지 않는다.
	// 분류 정정도 결국 Twin 을 바꾸므로 FINANCIAL_TWIN_UPDATED 의 changeReason 으로 표현한다.
	//
	// "토픽을 늘리면 순서를 맞출 수 없다" 는 논거는 **도메인 이벤트에만** 해당한다.
	// 같은 현실 변화가 두 경로로 전파되면 BR-019(같은 원본 이벤트·데이터 버전은 한 번만
	// 계산·알림 처리)가 깨진다. 위에 추가한 2개는 작업 큐라서 서로 순서 관계가 없고,
	// 이 판단은 그대로 유효하다.

	/** 재시도 상한을 넘긴 메시지가 가는 곳. 조용히 버리지 않는다. */
	public static String deadLetter(String topic) {
		return topic + ".DLT";
	}

	private Topics() {
	}
}
