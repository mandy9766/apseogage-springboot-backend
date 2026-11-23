package com.ssafy.apseogage.financial.sync.domain;

import java.util.Collection;
import java.util.Optional;

/**
 * {@code financial.sync_job.status}.
 *
 * <p>값은 {@code sync_job_status_ck} 가 강제하는 다섯 개가 전부다.
 *
 * <pre>
 * CHECK (status IN ('QUEUED','RUNNING','SUCCEEDED','FAILED','CANCELLED'))
 * </pre>
 *
 * <h2>{@code PARTIAL} 이 여기 없다</h2>
 * OI-024 의 원문은 "{@code sync_job} 을 {@code PARTIAL} 로 남기고" 였지만
 * <b>DDL 에 그 값이 없다.</b> 제약을 고치지 않고 표현 자리를 옮겼다 — 불완전 수집은
 * <ul>
 *   <li>{@code sync_job.status} = {@link #SUCCEEDED} — Job 은 할 수 있는 일을 끝냈다. 실패가 아니다</li>
 *   <li>{@code sync_job.stage_progress} = 슬라이스별 기록 ({@link StageProgress})</li>
 *   <li>{@code data_source.connection_status} = {@code PARTIAL} (그쪽은 CHECK 제약이 없고
 *       컬럼 주석이 이미 이 값을 정의한다. {@code ConnectionStatus.PARTIAL} 도 이미 있다)</li>
 *   <li>{@code data_source.collection_end_at} 을 <b>전진시키지 않는다</b></li>
 * </ul>
 * 로 나눠 적는다.
 *
 * <p><b>{@link #FAILED} 로 하지 않은 이유</b>는 그게 틀린 값을 만들기 때문이다.
 * DS-01 의 {@code collectionGaps[CONNECTION_FAILED]} 는 실패 Job 의
 * {@code range_start_at ~ range_end_at} 전체에서 유도된다 — 부분 수집을 FAILED 로 남기면
 * <b>실제로 받아온 거래까지 "실패 구간" 으로 칠해진다.</b>
 */
public enum SyncJobStatus {

	QUEUED,
	RUNNING,
	SUCCEEDED,
	FAILED,
	CANCELLED;

	/** 더 이상 상태가 바뀌지 않는가. 폴링을 멈춰도 되는 지점이다. */
	public boolean terminal() {
		return this == SUCCEEDED || this == FAILED || this == CANCELLED;
	}

	/**
	 * 형제 Job 들의 상태를 하나로 합친다 (SYNC-01 응답·조회의 {@code status}).
	 *
	 * <h2>왜 대표 행 자신의 상태를 쓰지 않는가</h2>
	 * 복수 소스 요청은 소스별로 {@code sync_job} 1행이 되고 응답 {@code jobId} 는 그중 하나다.
	 * 대표 행만 보면 <b>형제 하나가 FAILED 여도 SUCCEEDED 가 나간다.</b> 사용자는
	 * "수집 끝났다" 를 보고 계좌 목록을 열었는데 한 계좌가 비어 있다.
	 *
	 * <p>이 값은 조회 시점 계산이며 <b>{@code sync_job} 행에 쓰지 않는다.</b>
	 * 저장하면 형제가 상태를 바꿀 때마다 대표 행을 함께 갱신해야 하고, 그 갱신이
	 * 실패하는 순간 두 정본이 생긴다.
	 *
	 * <h2>우선순위</h2>
	 * <ol>
	 *   <li>전부 {@link #QUEUED} → {@code QUEUED} (아직 아무것도 시작하지 않았다)</li>
	 *   <li>하나라도 {@link #QUEUED}·{@link #RUNNING} → {@code RUNNING}</li>
	 *   <li>(전부 종료됨) 하나라도 {@link #FAILED} → {@code FAILED}</li>
	 *   <li>하나라도 {@link #CANCELLED} → {@code CANCELLED}</li>
	 *   <li>전부 {@link #SUCCEEDED} → {@code SUCCEEDED}</li>
	 * </ol>
	 *
	 * <p><b>진행 중이 실패보다 우선한다.</b> 형제 하나가 이미 실패했어도 다른 형제가 돌고 있으면
	 * {@code RUNNING} 이다 — 여기서 {@code FAILED} 를 내면 프런트가 종료로 보고 폴링을 멈추는데
	 * 그 사이 남은 형제가 계속 수집을 이어간다. 사용자는 나중에 새로고침해야 결과를 본다.
	 *
	 * @throws IllegalArgumentException 형제가 하나도 없을 때. 접수는 최소 1건을 만들므로
	 *     빈 입력은 조회 범위가 잘못된 것이지 정상 상태가 아니다
	 */
	public static SyncJobStatus aggregate(Collection<SyncJobStatus> siblings) {
		if (siblings == null || siblings.isEmpty()) {
			throw new IllegalArgumentException(
					"형제 Job 이 없다 — 접수는 최소 1행을 만든다. 조회 범위가 잘못됐다");
		}
		if (siblings.stream().allMatch(status -> status == QUEUED)) {
			return QUEUED;
		}
		if (siblings.contains(QUEUED) || siblings.contains(RUNNING)) {
			return RUNNING;
		}
		if (siblings.contains(FAILED)) {
			return FAILED;
		}
		if (siblings.contains(CANCELLED)) {
			return CANCELLED;
		}
		return SUCCEEDED;
	}

	/**
	 * DB 문자열을 상태로 바꾼다.
	 *
	 * <p>{@link Optional} 인 이유는 {@code ConnectionStatus.fromStorage} 와 같다 —
	 * 컬럼이 {@code VARCHAR(20)} 이고 CHECK 가 있긴 하지만, 우리가 모르는 값이 들어와도
	 * 목록 조회 전체가 무너지지 않아야 한다.
	 */
	public static Optional<SyncJobStatus> fromStorage(String stored) {
		if (stored == null || stored.isBlank()) {
			return Optional.empty();
		}
		for (SyncJobStatus status : values()) {
			if (status.name().equals(stored)) {
				return Optional.of(status);
			}
		}
		return Optional.empty();
	}
}
