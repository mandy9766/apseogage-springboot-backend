package com.ssafy.apseogage.financial.sync.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 슬라이스 조합이 어느 반영 경로로 가는가.
 *
 * <p>DB 도 제공자도 띄우지 않는다 — 이 판정은 값만 보고 정해지고, 조합이 많아
 * 매번 컨테이너를 띄우면 확인하지 않게 된다.
 */
class CollectionOutcomeTest {

	private static final LocalDate FROM = LocalDate.of(2023, 9, 15);
	private static final LocalDate TO = LocalDate.of(2026, 9, 15);

	@Test
	@DisplayName("슬라이스가 없으면 NOTHING_COLLECTED — 물어본 구간이 없으면 확보한 구간도 없다")
	void noSlicesMeansNothingCollected() {
		StageProgress progress = new StageProgress(SyncStage.ACCOUNT_FETCH, List.of());

		// COMPLETE 로 두면 recordCompleteCollection 이 돌아 36개월이 통째로 전진한다.
		// 한 번도 물어본 적 없는 기간을 확보했다고 기록하는 셈이다 (BR-045).
		assertThat(progress.outcome()).isEqualTo(CollectionOutcome.NOTHING_COLLECTED);
	}

	@Test
	@DisplayName("전부 성공하고 전부 완전하면 COMPLETE")
	void allCompleteMeansComplete() {
		StageProgress progress = new StageProgress(SyncStage.ACCOUNT_FETCH,
				List.of(collected("tok-1", 10, 10, true), collected("tok-2", 3, 3, true)));

		assertThat(progress.outcome()).isEqualTo(CollectionOutcome.COMPLETE);
		assertThat(progress.receivedCount()).isEqualTo(13);
	}

	@Test
	@DisplayName("하나라도 잘렸으면 PARTIAL — 수집 지점을 전진시키지 않는 경로다")
	void truncatedSliceMeansPartial() {
		StageProgress progress = new StageProgress(SyncStage.ACCOUNT_FETCH,
				List.of(collected("tok-1", 10, 10, true), collected("tok-2", 10, 8, false)));

		assertThat(progress.outcome()).isEqualTo(CollectionOutcome.PARTIAL);
	}

	@Test
	@DisplayName("일부만 실패해도 PARTIAL — 성공한 계좌가 덮은 구간까지 실패로 칠하지 않는다")
	void partialFailureMeansPartial() {
		StageProgress progress = new StageProgress(SyncStage.ACCOUNT_FETCH,
				List.of(collected("tok-1", 10, 10, true), failed("tok-2", retryable())));

		assertThat(progress.outcome()).isEqualTo(CollectionOutcome.PARTIAL);
	}

	@Test
	@DisplayName("전부 실패하면 FAILED — 이때는 구간 전체가 gap 인 것이 사실과 맞다")
	void allFailedMeansFailed() {
		StageProgress progress = new StageProgress(SyncStage.ACCOUNT_FETCH,
				List.of(failed("tok-1", retryable()), failed("tok-2", retryable())));

		assertThat(progress.outcome()).isEqualTo(CollectionOutcome.FAILED);
	}

	@Test
	@DisplayName("실패가 전부 재시도 가능할 때만 retryable 이다")
	void retryableOnlyWhenEveryFailureIs() {
		assertThat(new StageProgress(SyncStage.ACCOUNT_FETCH,
				List.of(failed("tok-1", retryable()), failed("tok-2", retryable()))).retryable())
				.isTrue();

		// 인증 만료가 섞이면 몇 번을 다시 돌려도 그 계좌는 영원히 실패한다.
		// 그동안 사용자는 재연결하라는 안내를 못 받는다.
		assertThat(new StageProgress(SyncStage.ACCOUNT_FETCH,
				List.of(failed("tok-1", retryable()), failed("tok-2", notRetryable()))).retryable())
				.isFalse();

		// 실패가 없으면 재시도할 이유가 없다 — 성공한 Job 을 큐에 다시 넣으면 안 된다.
		assertThat(new StageProgress(SyncStage.ACCOUNT_FETCH,
				List.of(collected("tok-1", 1, 1, true))).retryable())
				.isFalse();
	}

	// ── 보조 ────────────────────────────────────────────────────

	private static SliceOutcome collected(String token, int declared, int received, boolean complete) {
		return SliceOutcome.collected(token, FROM, TO, declared, received, complete);
	}

	private static SliceOutcome failed(String token, SliceFailure failure) {
		return SliceOutcome.failed(token, FROM, TO, failure);
	}

	private static SliceFailure retryable() {
		return SliceFailure.of(
				com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType.RATE_LIMITED);
	}

	private static SliceFailure notRetryable() {
		return SliceFailure.of(
				com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType.CREDENTIAL_INVALID);
	}
}
