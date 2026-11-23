package com.ssafy.apseogage.financial.sync.presentation;

import com.ssafy.apseogage.financial.sync.application.SyncJobStatusView;
import java.time.Instant;
import java.util.List;

/**
 * 수집 Job 상태 응답 (`GET /internal/sync-jobs/{jobId}`).
 *
 * <h2>{@code partial} 이 왜 필요한가</h2>
 * 부분 수집은 Job 상태로 {@code SUCCEEDED} 다 (2단계 결정). 상태만 보면 화면이 "완료" 로
 * 읽는다. 이 필드가 그 구분이고, OI-043 의 결정대로 <b>내부 응답에 싣는다</b> —
 * 이 경로는 Financial 소유라 JOB-01 계약과 무관하다. 공개 노출은 JOB-01 소유자가 정한다.
 *
 * <h2>"아직 안 끝났다" 와 "끝났는데 덜 받았다" 를 뭉치지 않는다</h2>
 * <ul>
 *   <li>{@code status} 가 종료 상태가 아니다 → 기다리면 된다</li>
 *   <li>{@code status = SUCCEEDED} 이고 {@code partial = true} → 끝났고 덜 받았다</li>
 * </ul>
 *
 * @param jobId 대표 Job
 * @param requestedJobId 조회에 쓴 id. 비대표 형제로 물었는지 호출자가 알 수 있다
 * @param status 형제 집계 상태
 * @param partial 종료됐지만 일부만 확보한 형제가 있는가
 * @param completedAt 전부 끝났을 때의 마지막 완료 시각. 진행 중이면 {@code null}
 * @param processedCount 형제 전체가 실제로 받은 건수 합
 * @param sources 소스별 내역. {@code data_source_id} 오름차순
 */
public record SyncJobStatusResponse(
		String jobId,
		String requestedJobId,
		String type,
		String status,
		boolean partial,
		Instant acceptedAt,
		Instant completedAt,
		long processedCount,
		List<Source> sources) {

	/**
	 * 소스 하나의 진행 상태.
	 *
	 * <p><b>{@code error_message} 를 싣지 않는다.</b> 지금은 우리가 만든 고정 문구뿐이지만,
	 * 언젠가 제공자 문자열이 섞여 들어오면 그때부터 조용히 샌다. {@code errorCode} 는
	 * {@code IntegrationErrorType} 을 우리 코드로 접은 값이고 제공자 코드가 아니다.
	 *
	 * <p><b>{@code status} 와 {@code retriable} 을 함께 봐야 한다.</b>
	 * {@code QUEUED} + {@code errorCode != null} 은 실패 후 재시도 대기(사용자가 할 일 없음),
	 * {@code FAILED} + {@code retriable = false} 는 시도 소진(사용자 행동이 필요할 수 있음)이다.
	 *
	 * @param dataSourceId 소스의 <b>공개</b> 식별자. 내부 PK 는 나가지 않는다
	 */
	public record Source(
			String dataSourceId,
			String status,
			boolean partial,
			long processedCount,
			String errorCode,
			boolean retriable) {
	}

	public static SyncJobStatusResponse of(SyncJobStatusView view) {
		return new SyncJobStatusResponse(
				view.jobId(),
				view.requestedJobId(),
				view.type(),
				view.status().name(),
				view.partial(),
				view.acceptedAt(),
				view.completedAt(),
				view.processedCount(),
				view.sources().stream()
						.map(source -> new Source(source.dataSourceId(), source.status().name(),
								source.partial(), source.processedCount(), source.errorCode(),
								source.retriable()))
						.toList());
	}
}
