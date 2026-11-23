package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link VerificationPolicy} — 2단계 시계와 상한값.
 *
 * <p><b>이 테스트가 지키는 것은 DDL 제약이다.</b> {@code expires_at} 을 두 국면에서 다시
 * 쓰기로 했는데(OI-017), 그 결과가 {@code account_verification_expiry_ck} 와
 * {@code account_verification_consumption_ck} 를 계속 만족하는지는 눈으로 확인할 수 없다.
 * 제약을 깨면 런타임에 {@code 500} 으로 나타난다.
 */
class VerificationPolicyTest {

	private static final Instant REQUESTED_AT = Instant.parse("2026-09-11T07:10:00Z");

	// ── 2단계 시계 ──────────────────────────────────────────────

	@Test
	@DisplayName("DS-07 만료는 요청 시각 + 코드 입력 창")
	void codeEntryDeadlineIsRequestedAtPlusWindow() {
		assertThat(VerificationPolicy.defaults().codeEntryDeadline(REQUESTED_AT))
				.isEqualTo(Instant.parse("2026-09-11T07:20:00Z"));
	}

	@Test
	@DisplayName("DS-08 성공은 만료를 검증 시각 + 연결 창으로 다시 쓴다")
	void connectionDeadlineIsVerifiedAtPlusWindow() {
		Instant verifiedAt = Instant.parse("2026-09-11T07:13:00Z");

		assertThat(VerificationPolicy.defaults().connectionDeadline(verifiedAt))
				.isEqualTo(Instant.parse("2026-09-11T07:23:00Z"));
	}

	@Test
	@DisplayName("ds.md 의 두 예시값(16:20 / 16:23)이 같은 컬럼에서 나온다")
	void contractExampleValuesComeFromOneColumn() {
		// 계약 예시: 요청 16:10 → expiresAt 16:20, 검증 16:13 → usableUntil 16:23.
		// 두 값이 다르다는 사실이 "한 칸이 두 시한을 겸한다" 의 근거다.
		VerificationPolicy policy = VerificationPolicy.defaults();
		Instant codeEntry = policy.codeEntryDeadline(REQUESTED_AT);
		Instant connection = policy.connectionDeadline(Instant.parse("2026-09-11T07:13:00Z"));

		assertThat(connection).isAfter(codeEntry);
	}

	// ── DDL 제약 ────────────────────────────────────────────────

	@Test
	@DisplayName("두 국면 모두 expires_at > requested_at 을 지킨다 (expiry_ck)")
	void bothPhasesKeepExpiryConstraint() {
		VerificationPolicy policy = VerificationPolicy.defaults();
		// 검증은 반드시 요청 이후에 일어난다. 그중 가장 이른 경우(같은 순간)로 확인한다.
		Instant verifiedAt = REQUESTED_AT;

		assertThat(policy.codeEntryDeadline(REQUESTED_AT)).isAfter(REQUESTED_AT);
		assertThat(policy.connectionDeadline(verifiedAt)).isAfter(REQUESTED_AT);
	}

	@Test
	@DisplayName("연결 창이 양수라 used_at < expires_at 을 만족할 여지가 남는다 (consumption_ck)")
	void connectionWindowLeavesRoomForConsumption() {
		Instant verifiedAt = Instant.parse("2026-09-11T07:13:00Z");

		assertThat(VerificationPolicy.defaults().connectionDeadline(verifiedAt)).isAfter(verifiedAt);
	}

	// ── 설정 오류를 값으로 만드는 시점에 잡는다 ──────────────────

	@Test
	@DisplayName("창이 0이면 만료가 요청 시각과 같아져 expiry_ck 를 깬다 — 만들지 못하게 한다")
	void zeroWindowIsRejected() {
		assertThatThrownBy(() -> new VerificationPolicy(
				Duration.ZERO, Duration.ofMinutes(10), 5, 20, 10, Duration.ofHours(1)))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("codeEntryWindow");
	}

	@Test
	@DisplayName("max_attempts 는 0이 될 수 없다 — DDL 제약이 > 0 을 요구한다")
	void zeroMaxAttemptsIsRejected() {
		assertThatThrownBy(() -> new VerificationPolicy(
				Duration.ofMinutes(10), Duration.ofMinutes(10), 0, 20, 10, Duration.ofHours(1)))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("maxAttemptsPerVerification");
	}

	@Test
	@DisplayName("사업장 상한이 계좌 상한보다 낮으면 거절한다 — 계좌 하나가 사업장을 잠근다")
	void businessCapBelowAccountCapIsRejected() {
		assertThatThrownBy(() -> new VerificationPolicy(
				Duration.ofMinutes(10), Duration.ofMinutes(10), 5, 3, 10, Duration.ofHours(1)))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("사업장 상한");
	}

	// ── 승인값 ──────────────────────────────────────────────────

	@Test
	@DisplayName("기본값은 2026-09-11 승인값이다")
	void defaultsMatchTheApprovedTable() {
		VerificationPolicy policy = VerificationPolicy.defaults();

		assertThat(policy.codeEntryWindow()).isEqualTo(Duration.ofMinutes(10));
		assertThat(policy.connectionWindow()).isEqualTo(Duration.ofMinutes(10));
		assertThat(policy.maxAttemptsPerVerification()).isEqualTo(5);
		assertThat(policy.maxFailedAttemptsPerBusiness()).isEqualTo(20);
		assertThat(policy.maxStartsPerBusiness()).isEqualTo(10);
		assertThat(policy.businessWindow()).isEqualTo(Duration.ofHours(1));
	}

	@Test
	@DisplayName("사업장 창 시작은 현재 시각에서 창 길이를 뺀 값")
	void businessWindowStartSubtractsTheWindow() {
		assertThat(VerificationPolicy.defaults().businessWindowStart(Instant.parse("2026-09-11T08:00:00Z")))
				.isEqualTo(Instant.parse("2026-09-11T07:00:00Z"));
	}
}
