package com.ssafy.apseogage.financial.sync.domain;

/**
 * {@code financial.sync_job.trigger_type}.
 *
 * <p>V1 주석이 정한 값 그대로다 — {@code 'USER / SYSTEM / SCHEDULE'}.
 * 컬럼은 {@code VARCHAR(30) NOT NULL} 이고 CHECK 가 없으므로 이 enum 이 방어선이다.
 *
 * <p>SYNC-01 은 사용자가 직접 누르는 API 이므로 언제나 {@link #USER} 다.
 * 계약에 이 값을 정하는 요청 필드가 없다 — <b>서버가 정한다.</b>
 * 클라이언트가 {@code SCHEDULE} 을 보내 Rate limit 정책을 우회하는 길을 만들지 않는다.
 */
public enum SyncTrigger {

	/** 사용자가 SYNC-01 을 호출했다. */
	USER,

	/** 다른 흐름이 부수적으로 일으켰다 (예: DS-04 재연결 후 자동 수집). */
	SYSTEM,

	/** 주기 스케줄러가 일으켰다 (증분 수집). */
	SCHEDULE
}
