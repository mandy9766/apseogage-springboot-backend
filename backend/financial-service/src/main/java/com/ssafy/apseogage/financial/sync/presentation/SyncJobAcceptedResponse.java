package com.ssafy.apseogage.financial.sync.presentation;

import com.ssafy.apseogage.financial.sync.application.SyncJobIntake;
import java.time.Instant;
import java.util.List;

/**
 * SYNC-01 접수 응답 (sync.md §2 · §3).
 *
 * <h2>{@code jobIds} 를 함께 싣는다</h2>
 * 계약 본문은 {@code jobId} 하나만 정의하지만, 복수 소스 요청은 <b>소스마다 Job 행이 하나씩</b>
 * 생긴다. 대표 하나만 주면 호출자가 나머지 소스의 수집을 추적할 방법이 없다 —
 * Outbox payload 에 형제를 전부 실은 것과 같은 문제다.
 *
 * <p>내부 API 라 필드를 더하는 것이 계약 변경이 아니다. 공개 응답에 올릴지는 gateway 가
 * 정한다. <b>계약에 없는 필드라는 표시로 마지막에 둔다.</b>
 *
 * <p>{@code jobIds} 로 아무 형제나 조회해도 같은 집합이 나온다 —
 * {@code GET /internal/sync-jobs/{jobId}} 는 대표 id 를 요구하지 않는다.
 *
 * @param jobId 대표 Job. {@code data_source_id} 오름차순 첫 행이라 같은 키 재요청에서 변하지 않는다
 * @param requestId 요청 추적 ID. {@code X-Request-Id} 와 같은 값이다
 * @param type {@code INITIAL_SYNC} 또는 {@code INCREMENTAL_SYNC}
 * @param status 형제 집계 상태. 신규 접수면 {@code QUEUED}
 * @param acceptedAt 접수 시각
 * @param jobIds 형제 전체. 대표가 맨 앞이다 (계약 외 필드)
 */
public record SyncJobAcceptedResponse(
		String jobId,
		String requestId,
		String type,
		String status,
		Instant acceptedAt,
		List<String> jobIds) {

	public static SyncJobAcceptedResponse of(SyncJobIntake.IntakeResult result, String requestId) {
		return new SyncJobAcceptedResponse(result.jobId(), requestId, result.type(),
				result.status().name(), result.acceptedAt(), result.jobIds());
	}
}
