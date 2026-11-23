package com.ssafy.apseogage.auth.auth.application;

import java.time.Instant;
import java.util.List;

/**
 * 본인인증 서버 검증 결과 (AUTH-09).
 *
 * <p><b>CI 원문도 보호값도 들어 있지 않다</b> (NFR-032). 연결 가능 여부와 마스킹 요약만
 * 나간다.
 *
 * <p>이 응답을 받았다고 아무것도 연결되지 않는다. 연결은 사용자가 동의를 담아 AUTH-10 을
 * 부를 때만 일어난다 (BR-025).
 *
 * @param linkCandidate CI 가 같은 <b>다른</b> 사용자. 없으면 {@code null}
 * @param linkExpiresAt 연결 절차 유효 시각 (검증 후 10분)
 */
public record VerificationOutcome(
		String identityVerificationId,
		String status,
		Instant verifiedAt,
		boolean linkable,
		LinkCandidate linkCandidate,
		Instant linkExpiresAt) {

	public static VerificationOutcome verified(
			String identityVerificationId,
			Instant verifiedAt,
			LinkCandidate candidate,
			Instant linkExpiresAt) {
		return new VerificationOutcome(
				identityVerificationId, "VERIFIED", verifiedAt,
				candidate != null, candidate, linkExpiresAt);
	}

	/**
	 * @param userId 연결 대상 사용자의 {@code usr_} 공개 ID
	 * @param maskedEmail 앞 3자만 남긴 이메일. 없으면 {@code null}
	 * @param providers 그 계정의 로그인 수단
	 */
	public record LinkCandidate(String userId, String maskedEmail, List<String> providers) {
	}
}
