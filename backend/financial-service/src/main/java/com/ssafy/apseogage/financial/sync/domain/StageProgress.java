package com.ssafy.apseogage.financial.sync.domain;

import java.util.List;
import java.util.Objects;

/**
 * {@code financial.sync_job.stage_progress} (JSONB) 에 실리는 값.
 *
 * <p>V1 주석이 이 컬럼의 용도를 이미 정했다 —
 * "FR-JOB-009 단계별 처리 건수·완료·실패. <b>일부 실패 시 성공 데이터와 실패 범위를 구분한다</b>".
 * OI-024 가 요구하는 "불완전했다는 사실" 을 담을 자리가 이미 있었다는 뜻이다.
 *
 * <h2>왜 {@code sync_job.status} 에 {@code PARTIAL} 을 만들지 않았는가</h2>
 * {@code sync_job_status_ck} 가 다섯 값만 허용하고, 그걸 고치려면 마이그레이션이 필요하다.
 * 그런데 고칠 이유가 없다 — 불완전은 <b>Job 의 상태가 아니라 수집 결과의 성질</b>이다.
 * Job 은 끝났다({@link SyncJobStatus#SUCCEEDED}). 덜 받았을 뿐이다.
 * 사용자에게 보이는 자리는 {@code data_source.connection_status = PARTIAL} 이다.
 *
 * <h2>{@link #complete()} 가 참이 아니면 호출자가 지켜야 하는 것</h2>
 * <b>{@code data_source.collection_end_at} 을 전진시키지 않는다</b> (OI-024).
 * 전진시키면 다음 증분이 빠진 구간을 건너뛰고, 그 거래를 다시 가져올 기회가 사라진다.
 *
 * <h2>여기서 {@code collectionGaps} 가 나오지 않는다</h2>
 * 부분 슬라이스는 DS-01 의 {@code collectionGaps} 에 <b>아무 항목도 만들지 못한다.</b>
 * SSAFY 거래내역 API 에 페이징 파라미터가 없어({@code capability-matrix} §2.4)
 * 제공자가 어느 구간을 잘랐는지 특정할 수 없기 때문이다.
 * 없는 구간을 지어내지 않는다 (BR-045) — 모르는 것을 날짜 범위로 그리면
 * 화면이 사용자에게 틀린 이유를 설명한다.
 *
 * @param stage 이 기록이 속한 단계
 * @param slices 이 단계에서 수행한 조회들. 계좌 × 구간마다 1건
 */
public record StageProgress(SyncStage stage, List<SliceOutcome> slices) {

	public StageProgress {
		Objects.requireNonNull(stage, "stage");
		Objects.requireNonNull(slices, "slices");
		slices = List.copyOf(slices);
	}

	/**
	 * 모든 조회가 성공했고 제공자가 준 것을 다 받았는가.
	 *
	 * <p>조회가 하나도 없으면 참이다 — 연결된 계좌가 없거나 수집할 구간이 없었던 경우이고,
	 * 그건 "덜 받았다" 가 아니다. 그 상황은 {@code processed_count = 0} 으로 이미 드러난다.
	 */
	public boolean complete() {
		return slices.stream().allMatch(slice -> slice.succeeded() && slice.complete());
	}

	/**
	 * {@code data_source} 반영 경로를 고른다.
	 *
	 * <p><b>실패가 하나라도 있으면 전부 실패했을 때만 {@link CollectionOutcome#FAILED} 다.</b>
	 * 하나라도 받아왔으면 {@link CollectionOutcome#PARTIAL} 이고 그 데이터는 버리지 않는다
	 * (FR-DATA-002 — 부족 기간을 표시하려면 부분이라도 있어야 한다).
	 *
	 * <p><b>슬라이스가 하나도 없으면 {@link CollectionOutcome#NOTHING_COLLECTED} 다.</b>
	 * 실패는 아니지만 완전도 아니다 — 물어본 구간이 없으므로 확보한 구간도 없다.
	 * 여기서 {@code COMPLETE} 를 돌려주면 수집 지점이 36개월 통째로 전진해 버린다.
	 */
	public CollectionOutcome outcome() {
		if (slices.isEmpty()) {
			return CollectionOutcome.NOTHING_COLLECTED;
		}
		if (slices.stream().noneMatch(SliceOutcome::succeeded)) {
			return CollectionOutcome.FAILED;
		}
		return complete() ? CollectionOutcome.COMPLETE : CollectionOutcome.PARTIAL;
	}

	/**
	 * 실패한 슬라이스가 <b>전부</b> 재시도 가능한가.
	 *
	 * <p>하나라도 재시도 불가면 거짓이다 — 인증이 만료된 계좌를 끼고 몇 번을 다시 돌려도
	 * 그 계좌는 영원히 실패한다. 그동안 사용자는 재연결하라는 안내를 못 받는다.
	 *
	 * <p>실패가 없으면 거짓이다. 재시도할 이유가 없는 것을 "재시도 가능" 이라고 답하면
	 * 호출자가 성공한 Job 을 다시 큐에 넣는다.
	 */
	public boolean retryable() {
		return slices.stream().anyMatch(slice -> !slice.succeeded())
				&& slices.stream().filter(slice -> !slice.succeeded())
						.allMatch(slice -> slice.failure().retryable());
	}

	/** 재연결 등 사용자 조치가 필요한 실패를 우선한다. 일시 장애만 있을 때는 첫 실패다. */
	public SliceFailure failureForRetry() {
		return slices.stream()
				.filter(slice -> !slice.succeeded() && !slice.failure().retryable())
				.map(SliceOutcome::failure)
				.findFirst()
				.orElseGet(this::firstFailure);
	}

	private SliceFailure firstFailure() {
		return slices.stream()
				.filter(slice -> !slice.succeeded())
				.map(SliceOutcome::failure)
				.findFirst()
				.orElse(null);
	}

	/** 이 단계에서 실제로 받은 총 건수. {@code sync_job.processed_count} 의 근거다. */
	public long receivedCount() {
		return slices.stream().mapToLong(SliceOutcome::receivedCount).sum();
	}
}
