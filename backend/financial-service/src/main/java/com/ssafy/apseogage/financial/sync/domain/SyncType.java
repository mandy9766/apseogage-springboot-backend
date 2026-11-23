package com.ssafy.apseogage.financial.sync.domain;

import java.util.Optional;

/**
 * SYNC-01 요청 본문의 {@code syncType}.
 *
 * <p>계약이 쓰는 값({@code INITIAL})과 DB 가 쓰는 값({@code INITIAL_SYNC})이 다르다.
 * {@code sync_job.job_type} 의 V1 주석이
 * {@code INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / IMPORT} 로 정해뒀고,
 * DS-03 의 {@code recentSyncJobs} 가 이미 그 값으로 필터한다
 * ({@code DataSourceQueryService.EXPOSED_JOB_TYPES}).
 *
 * <p>그래서 <b>변환을 여기 한 곳에 가둔다.</b> 두 값이 코드 여기저기에 문자열로 흩어지면
 * 한쪽만 고치는 순간 DS-03 에서 이력이 조용히 사라진다 — 필터에 안 걸릴 뿐 예외는 안 난다.
 *
 * <p>응답의 {@code type} 필드는 {@link #jobType()} 을 <b>그대로</b> 내보낸다
 * (계약 예시가 {@code "type": "INITIAL_SYNC"} 다). 변환이 한 방향뿐인 이유다.
 */
public enum SyncType {

	/**
	 * 최초 수집. 범위는 수집 기준일 이전 최대 36개월이다 ({@link CollectionRange}).
	 *
	 * <p>호출자가 목표 범위를 줄이는 파라미터는 제공하지 않는다 (sync.md §1).
	 */
	INITIAL("INITIAL_SYNC"),

	/** 마지막 성공 지점 이후의 신규 거래만. */
	INCREMENTAL("INCREMENTAL_SYNC");

	private final String jobType;

	SyncType(String jobType) {
		this.jobType = jobType;
	}

	/** {@code sync_job.job_type} 에 저장하는 값이자 응답 {@code type} 값이다. */
	public String jobType() {
		return jobType;
	}

	/**
	 * 요청 본문 값을 해석한다.
	 *
	 * <p>{@link Optional} 인 이유는 실패가 {@code 400 VALIDATION_ERROR} 이기 때문이다 (sync.md §4).
	 * 도메인에서 예외 타입을 고르면 {@code BusinessException} 이 domain 으로 새어 들어온다.
	 */
	public static Optional<SyncType> fromRequest(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		for (SyncType type : values()) {
			if (type.name().equals(raw)) {
				return Optional.of(type);
			}
		}
		return Optional.empty();
	}
}
