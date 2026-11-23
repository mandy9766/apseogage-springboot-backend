package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.VerificationOutcome;
import java.time.Instant;
import java.util.List;

/**
 * 본인인증 검증 응답 (AUTH-09 §2).
 *
 * <p><b>CI 원문도 보호값도 이 응답에 없다</b> (NFR-032). 연결 가능 여부와 마스킹 정보뿐이다.
 *
 * <p>실패·미완료는 이 응답이 아니라 오류로 나간다 ({@code 422}·{@code 409}). 계약의
 * {@code status} 에 {@code FAILED}·{@code EXPIRED} 가 적혀 있지만 그 경우 상태 코드가
 * {@code 200} 이 아니므로 본문은 {@code ErrorResponse} 다 — 여기 오는 값은 항상
 * {@code VERIFIED} 다.
 */
public record VerificationResultResponse(
		String identityVerificationId,
		String status,
		Instant verifiedAt,
		boolean linkable,
		LinkCandidate linkCandidate,
		Instant linkExpiresAt) {

	public static VerificationResultResponse of(VerificationOutcome outcome) {
		VerificationOutcome.LinkCandidate candidate = outcome.linkCandidate();
		return new VerificationResultResponse(
				outcome.identityVerificationId(),
				outcome.status(),
				outcome.verifiedAt(),
				outcome.linkable(),
				candidate == null ? null : new LinkCandidate(
						candidate.userId(), candidate.maskedEmail(), candidate.providers()),
				outcome.linkExpiresAt());
	}

	public record LinkCandidate(String userId, String maskedEmail, List<String> providers) {
	}
}
