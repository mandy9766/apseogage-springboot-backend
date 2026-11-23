package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link VerificationDecision} — DS-07 시작 · DS-08 검증 판정.
 *
 * <p><b>순서를 고정하는 것이 이 테스트의 목적이다.</b> 개별 거절이 맞는지보다,
 * 여러 조건에 동시에 걸릴 때 어느 것이 이기는지가 계약이다. §"순서 고정" 이 그것을 본다.
 */
class VerificationDecisionTest {

	private static final VerificationPolicy POLICY = VerificationPolicy.defaults();
	private static final Instant NOW = Instant.parse("2026-09-11T07:15:00Z");
	private static final Instant NOT_YET = Instant.parse("2026-09-11T07:20:00Z");
	private static final Instant ALREADY = Instant.parse("2026-09-11T07:10:00Z");

	// ── DS-07 시작 ──────────────────────────────────────────────

	@Nested
	@DisplayName("DS-07 시작")
	class Start {

		@Test
		@DisplayName("기록이 없으면 통과")
		void emptyQuotaProceeds() {
			assertThat(VerificationDecision.evaluateStart(AttemptQuota.empty(), POLICY))
					.isInstanceOf(VerificationDecision.Outcome.Proceed.class);
		}

		@Test
		@DisplayName("상한 직전까지는 통과 — 경계는 '미만' 이다")
		void oneBelowTheCapProceeds() {
			assertThat(VerificationDecision.evaluateStart(new AttemptQuota(0, 9), POLICY))
					.isInstanceOf(VerificationDecision.Outcome.Proceed.class);
		}

		@Test
		@DisplayName("시작 상한을 채우면 429 RATE_LIMITED — DS-08 의 429 와 코드가 다르다")
		void reachingTheCapIsRateLimited() {
			VerificationDecision.Outcome outcome =
					VerificationDecision.evaluateStart(new AttemptQuota(0, 10), POLICY);

			assertThat(outcome).isInstanceOf(VerificationDecision.Outcome.Reject.class);
			assertThat(((VerificationDecision.Outcome.Reject) outcome).errorCode())
					.isEqualTo(ErrorCode.RATE_LIMITED);
		}

		@Test
		@DisplayName("실패 카운터는 시작을 막지 않는다 — 두 상한은 별개다")
		void failedAttemptsDoNotBlockStart() {
			assertThat(VerificationDecision.evaluateStart(new AttemptQuota(999, 0), POLICY))
					.isInstanceOf(VerificationDecision.Outcome.Proceed.class);
		}
	}

	// ── DS-08 통과 ──────────────────────────────────────────────

	@Test
	@DisplayName("PENDING · 시한 내 · 시도 여유 → 통과")
	void pendingWithinWindowProceeds() {
		assertThat(VerificationDecision.evaluateVerify(pending().build()))
				.isInstanceOf(VerificationDecision.Outcome.Proceed.class);
	}

	@Test
	@DisplayName("이미 성공한 검증의 재요청 → Replay. 제공자를 부르지 않는다")
	void verifiedWithinWindowReplays() {
		assertThat(VerificationDecision.evaluateVerify(
				pending().state(VerificationState.VERIFIED).build()))
				.isInstanceOf(VerificationDecision.Outcome.Replay.class);
	}

	// ── DS-08 거절 ──────────────────────────────────────────────

	@Test
	@DisplayName("검증행이 없으면 404 RESOURCE_NOT_FOUND — 타 사업장도 같은 답이다")
	void invisibleVerificationIsNotFound() {
		assertRejects(pending().visible(false).build(), ErrorCode.RESOURCE_NOT_FOUND, 1);
	}

	@Test
	@DisplayName("성공했지만 연결 사용 기한이 지나면 410")
	void verifiedButPastConnectionDeadlineIsGone() {
		assertRejects(pending().state(VerificationState.VERIFIED).expiresAt(ALREADY).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 2);
	}

	@Test
	@DisplayName("FAILED 는 422 가 아니라 429 다 — 값 불일치가 아니라 시도 초과의 결과다")
	void failedStateIsAttemptsExceeded() {
		assertRejects(pending().state(VerificationState.FAILED).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED, 3);
	}

	@Test
	@DisplayName("EXPIRED 로 확정된 검증은 410")
	void expiredStateIsGone() {
		assertRejects(pending().state(VerificationState.EXPIRED).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 4);
	}

	@Test
	@DisplayName("PENDING 인데 시한이 지나면 410")
	void pendingPastDeadlineIsGone() {
		assertRejects(pending().expiresAt(ALREADY).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 5);
	}

	@Test
	@DisplayName("만료 경계는 포함하지 않는다 — now == expiresAt 이면 이미 만료다")
	void deadlineBoundaryIsExclusive() {
		assertRejects(pending().expiresAt(NOW).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 5);
	}

	@Test
	@DisplayName("이 검증의 시도를 다 쓰면 429")
	void exhaustedAttemptsAreRejected() {
		assertRejects(pending().attemptCount(5).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED, 6);
	}

	@Test
	@DisplayName("사업장 실패 상한을 넘으면 429 — 계좌를 바꿔가며 시도하는 경로를 막는 자리다")
	void businessQuotaBlocksAccountHopping() {
		// 계좌를 바꾸면 새 행이라 attemptCount 는 0이다. 6단계로는 절대 걸리지 않는다.
		assertRejects(pending().attemptCount(0).quota(new AttemptQuota(20, 0)).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED, 7);
	}

	// ── 순서 고정 ───────────────────────────────────────────────

	@Nested
	@DisplayName("순서 고정 — 여러 조건에 동시에 걸릴 때 어느 것이 이기는가")
	class Ordering {

		@Test
		@DisplayName("없는 검증행 + 사업장 상한 초과 → 404 가 이긴다 (존재를 드러내지 않는다)")
		void invisibilityBeatsQuota() {
			assertRejects(pending().visible(false).quota(new AttemptQuota(99, 99)).build(),
					ErrorCode.RESOURCE_NOT_FOUND, 1);
		}

		@Test
		@DisplayName("이미 성공 + 사업장 상한 초과 → Replay 가 이긴다. 재요청은 시도를 소모하지 않는다")
		void replayBeatsQuota() {
			assertThat(VerificationDecision.evaluateVerify(pending()
					.state(VerificationState.VERIFIED)
					.quota(new AttemptQuota(99, 99))
					.build()))
					.isInstanceOf(VerificationDecision.Outcome.Replay.class);
		}

		@Test
		@DisplayName("만료 + 시도 초과 → 410 이 이긴다. 기다려도 풀리지 않으니 재시작을 안내한다")
		void expiryBeatsAttemptCap() {
			assertRejects(pending().expiresAt(ALREADY).attemptCount(5).build(),
					ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 5);
		}

		@Test
		@DisplayName("행 시도 초과 + 사업장 상한 초과 → 좁은 근거(6단계)가 먼저 답한다")
		void rowCapBeatsBusinessCap() {
			assertRejects(pending().attemptCount(5).quota(new AttemptQuota(99, 0)).build(),
					ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED, 6);
		}
	}

	// ── 도우미 ──────────────────────────────────────────────────

	private static void assertRejects(VerificationContext ctx, ErrorCode expected, int step) {
		VerificationDecision.Outcome outcome = VerificationDecision.evaluateVerify(ctx);

		assertThat(outcome).isInstanceOf(VerificationDecision.Outcome.Reject.class);
		VerificationDecision.Outcome.Reject reject = (VerificationDecision.Outcome.Reject) outcome;
		assertThat(reject.errorCode()).isEqualTo(expected);
		assertThat(reject.step()).isEqualTo(step);
	}

	private static Builder pending() {
		return new Builder();
	}

	private static final class Builder {

		private boolean visible = true;
		private VerificationState state = VerificationState.PENDING;
		private Instant expiresAt = NOT_YET;
		private int attemptCount = 0;
		private AttemptQuota quota = AttemptQuota.empty();

		Builder visible(boolean value) {
			this.visible = value;
			return this;
		}

		Builder state(VerificationState value) {
			this.state = value;
			return this;
		}

		Builder expiresAt(Instant value) {
			this.expiresAt = value;
			return this;
		}

		Builder attemptCount(int value) {
			this.attemptCount = value;
			return this;
		}

		Builder quota(AttemptQuota value) {
			this.quota = value;
			return this;
		}

		VerificationContext build() {
			return new VerificationContext(visible, state, expiresAt, attemptCount,
					POLICY.maxAttemptsPerVerification(), quota, POLICY, NOW);
		}
	}
}
