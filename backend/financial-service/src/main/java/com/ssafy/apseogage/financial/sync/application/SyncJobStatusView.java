package com.ssafy.apseogage.financial.sync.application;

import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.StageProgress;
import com.ssafy.apseogage.financial.sync.domain.SyncJobStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 수집 Job 하나의 상태 — 형제 전체를 합친 결과.
 *
 * <h2>왜 "완료" 만으로는 부족한가</h2>
 * 부분 수집은 Job 상태로 {@link SyncJobStatus#SUCCEEDED} 다 (2단계 결정 — {@code FAILED} 로
 * 하면 성공한 구간까지 DS-01 의 실패 구간으로 칠해진다). 그래서 상태만 보면 화면이 "완료" 로
 * 읽는다. {@link #partial()} 이 그 구분이다.
 *
 * <p><b>"아직 안 끝났다" 와 "끝났는데 덜 받았다" 를 뭉치지 않는다.</b> 앞쪽은 기다리면 되고
 * 뒤쪽은 사용자가 무언가 해야 할 수도 있다. 둘을 "완료 아님" 하나로 묶으면 화면이 어느 쪽인지
 * 말해줄 수 없다.
 *
 * <ul>
 *   <li>{@code status} 가 종료 상태가 아니다 → 아직 안 끝났다. 기다린다</li>
 *   <li>{@code status = SUCCEEDED} 이고 {@code partial = true} → 끝났고 덜 받았다.
 *       {@code sources[]} 의 {@code errorCode} 가 이유다</li>
 * </ul>
 *
 * @param jobId <b>대표</b> Job ({@code data_source_id} 오름차순 첫 행). 조회에 쓴 id 와 다를 수 있다
 * @param requestedJobId 실제로 조회에 쓴 id. 비대표 형제로 물어봤는지 호출자가 알 수 있게 남긴다
 * @param status 형제 집계 ({@link SyncJobStatus#aggregate})
 * @param partial 종료됐지만 일부만 확보한 형제가 있는가
 * @param acceptedAt 접수 시각. 형제가 공유한다
 * @param completedAt 전부 끝났을 때의 마지막 완료 시각. 진행 중이면 {@code null}
 * @param processedCount 형제 전체가 실제로 받은 건수 합
 * @param sources 소스별 내역. 순서는 {@code data_source_id} 오름차순
 */
public record SyncJobStatusView(
		String jobId,
		String requestedJobId,
		String type,
		SyncJobStatus status,
		boolean partial,
		Instant acceptedAt,
		Instant completedAt,
		long processedCount,
		List<SourceProgress> sources) {

	public SyncJobStatusView {
		sources = List.copyOf(sources);
	}

	/**
	 * 소스 하나의 진행 상태.
	 *
	 * <h2>실패 사유를 어디까지 싣는가</h2>
	 * 이건 내부 API 라 진단에 필요한 만큼은 싣는다. 다만 <b>제공자 원문 오류는 싣지 않는다.</b>
	 * {@code errorCode} 는 {@code IntegrationErrorType} 을 우리 코드로 접은 값이고
	 * ({@code SliceFailure}), 제공자 코드(H1007 같은 것)가 아니다.
	 * {@code error_message} 도 내보내지 않는다 — 지금은 우리가 만든 고정 문구뿐이지만,
	 * 언젠가 제공자 문자열이 섞여 들어오면 그때부터 조용히 새기 시작한다.
	 *
	 * <h2>{@code retriable} 과 {@code status} 를 함께 봐야 한다</h2>
	 * 재시도 중인 것과 시도를 다 쓴 것은 다르다.
	 * <ul>
	 *   <li>{@code status = QUEUED} + {@code errorCode != null} → <b>실패했고 재시도 대기 중</b>.
	 *       사용자가 할 일은 없다</li>
	 *   <li>{@code status = FAILED} + {@code retriable = false} → <b>시도를 다 썼다.</b>
	 *       사용자 행동이 필요할 수 있다</li>
	 * </ul>
	 *
	 * @param dataSourceId 소스의 <b>공개</b> 식별자. {@code operation_scope} 에서 뽑는다 —
	 *     {@code sync_job} 은 내부 PK 만 들고 있고 그것을 밖에 내지 않는다
	 * @param partial 이 소스가 끝났지만 덜 받았는가
	 * @param errorCode 우리 오류 코드. 실패한 적이 없으면 {@code null}
	 * @param retriable 아직 재시도 여지가 있는가 ({@code attempt_no < max_retries})
	 */
	public record SourceProgress(
			String dataSourceId,
			SyncJobStatus status,
			boolean partial,
			long processedCount,
			String errorCode,
			boolean retriable) {
	}

	/**
	 * 형제 목록을 뷰로 접는다.
	 *
	 * @param requestedJobId 조회에 쓴 id
	 * @param siblings <b>한 번의 조회</b>로 가져온 형제 전체. {@code data_source_id} 오름차순
	 */
	static SyncJobStatusView of(String requestedJobId, List<SiblingSnapshot> siblings) {
		SiblingSnapshot representative = siblings.get(0);
		SyncJobStatus aggregated = SyncJobStatus.aggregate(
				siblings.stream().map(SiblingSnapshot::status).toList());

		return new SyncJobStatusView(
				representative.jobId(),
				requestedJobId,
				representative.type(),
				aggregated,
				siblings.stream().anyMatch(SiblingSnapshot::partial),
				representative.acceptedAt(),
				// 하나라도 안 끝났으면 완료 시각이 없다 — 가장 늦은 형제가 끝나야 이 요청이 끝난다.
				aggregated.terminal()
						? siblings.stream().map(SiblingSnapshot::completedAt)
								.filter(java.util.Objects::nonNull)
								.max(Comparator.naturalOrder()).orElse(null)
						: null,
				siblings.stream().mapToLong(SiblingSnapshot::processedCount).sum(),
				siblings.stream().map(SiblingSnapshot::toSourceProgress).toList());
	}

	/**
	 * 형제 한 건에서 뷰 조립에 필요한 값만 뽑아 둔 것.
	 *
	 * <p>엔티티를 그대로 들고 다니지 않는 이유는 {@code partial} 판정이 {@code stage_progress}
	 * JSON 파싱을 거쳐야 해서다. 그 파싱을 조립 시점에 흩어 두면 같은 행을 여러 번 파싱한다.
	 */
	record SiblingSnapshot(
			String jobId,
			String type,
			OperationScope operationScope,
			SyncJobStatus status,
			boolean partial,
			long processedCount,
			String errorCode,
			boolean retriable,
			Instant acceptedAt,
			Instant completedAt) {

		SourceProgress toSourceProgress() {
			return new SourceProgress(operationScope.dataSourcePublicId(), status, partial,
					processedCount, errorCode, retriable);
		}
	}

	/**
	 * {@code stage_progress} 로 부분 수집 여부를 판정한다.
	 *
	 * <p>끝나지 않은 Job 은 판정하지 않는다 — 진행 중에는 아직 안 받은 것과 못 받은 것이 같아 보인다.
	 *
	 * <p><b>JSON 을 파싱해야 알 수 있다는 것이 이 설계의 약한 고리다.</b> 컬럼 하나를 더하면
	 * 깔끔하지만 그건 마이그레이션이고, 이 값을 실제로 쓰는 곳이 생기기 전에 스키마를 늘리지
	 * 않는다. 파싱이 실패하면 <b>부분이 아니라고 답한다</b> — 모르는 것을 "덜 받았다" 로 단정하면
	 * 화면이 멀쩡한 수집에 경고를 띄운다.
	 */
	static boolean partialFrom(SyncJobStatus status, Optional<StageProgress> progress) {
		return status == SyncJobStatus.SUCCEEDED
				&& progress.map(value -> !value.complete()).orElse(false);
	}
}
