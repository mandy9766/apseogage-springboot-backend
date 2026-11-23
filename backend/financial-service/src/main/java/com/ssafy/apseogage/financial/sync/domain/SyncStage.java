package com.ssafy.apseogage.financial.sync.domain;

/**
 * {@code financial.sync_job.current_stage} (FR-JOB-009 Initial Sync 단계 구분).
 *
 * <p>값을 새로 짓지 않았다. V1 의 컬럼 주석이 이미 어휘를 정해뒀다.
 *
 * <pre>
 * COMMENT ON COLUMN financial.sync_job.current_stage IS
 *   'POS_FETCH / ACCOUNT_FETCH / SETTLEMENT_RECONCILE / CLASSIFY / PATTERN_DETECT / COMPLETED
 *    - FR-JOB-009 Initial Sync 단계 구분';
 * </pre>
 *
 * <p>컬럼에 CHECK 제약이 없으므로 이 enum 이 사실상 유일한 방어선이다.
 * 문자열을 직접 넣지 말고 여기를 거친다.
 *
 * <h2>SYNC-01 이 실제로 쓰는 단계</h2>
 * {@link #ACCOUNT_FETCH} 와 {@link #COMPLETED} 둘뿐이다. 이 작업의 범위가
 * 계좌 거래 원본 수집({@code source_record})까지이기 때문이다.
 *
 * <ul>
 *   <li>{@link #POS_FETCH} — POS 수집. BE-007</li>
 *   <li>{@link #SETTLEMENT_RECONCILE} — 정산 대사. BE-008/009</li>
 *   <li>{@link #CLASSIFY} — {@code source_record} 를 {@code cash_flow_event} 로
 *       정규화·분류한다 ({@code record_status: RECEIVED → NORMALIZED}). BE-013</li>
 *   <li>{@link #PATTERN_DETECT} — 반복 거래 탐지. BE-012</li>
 * </ul>
 *
 * <p>쓰지 않는 값을 지우지 않은 이유는 <b>DB 주석이 정본</b>이고 그 주석이 여섯 개를
 * 말하기 때문이다. 여기서 넷을 지우면 나중 작업이 "이 enum 에 없네" 를 보고
 * 다른 이름을 지어낸다.
 */
public enum SyncStage {

	POS_FETCH,
	ACCOUNT_FETCH,
	HELD_CARD_FETCH,
	SETTLEMENT_RECONCILE,
	CLASSIFY,
	PATTERN_DETECT,
	COMPLETED
}
