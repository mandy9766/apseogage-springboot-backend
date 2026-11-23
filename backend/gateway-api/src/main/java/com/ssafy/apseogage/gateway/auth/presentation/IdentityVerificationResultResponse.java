package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * AUTH-09 본인인증 검증 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>실제 본문은 Auth 가 만들고 Gateway 는 그대로 보존한다.
 * <b>CI 원문·보호값은 이 응답에 없다</b> (NFR-032).
 */
@Schema(name = "IdentityVerificationResultResponse", description = "본인인증 검증 응답 (AUTH-09)")
public record IdentityVerificationResultResponse(

		@Schema(description = "본인인증 식별자", example = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String identityVerificationId,

		@Schema(description = "서버 검증 결과. 200 이면 항상 VERIFIED — 실패·미완료는 오류 응답이다",
				example = "VERIFIED", allowableValues = {"VERIFIED"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String status,

		@Schema(description = "인증 완료 시각", example = "2026-09-05T12:14:00+09:00",
				format = "date-time", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String verifiedAt,

		@Schema(description = "CI 가 같은 기존 계정이 있는가. 있어도 아직 연결되지 않았다 (AUTH-10 에서 동의 후 연결)",
				example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
		boolean linkable,

		@Schema(description = "연결 후보 요약. linkable 이 false 면 없다",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		LinkCandidate linkCandidate,

		@Schema(description = "연결 절차 유효 시각 (검증 후 10분). 지나면 본인인증부터 다시 시작",
				example = "2026-09-05T12:24:00+09:00", format = "date-time",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String linkExpiresAt) {

	@Schema(name = "IdentityVerificationLinkCandidate",
			description = "CI 가 같은 기존 계정. 마스킹 정보만 준다")
	public record LinkCandidate(

			@Schema(description = "연결 대상 사용자 공개 ID", example = "usr_01JAV0K3M2Q8XZPWY4RTBCDEFG",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String userId,

			@Schema(description = "마스킹 이메일. 앞 3자만 남기고 최소 1자는 가린다",
					example = "own***@example.com",
					requiredMode = Schema.RequiredMode.NOT_REQUIRED)
			String maskedEmail,

			@Schema(description = "그 계정의 로그인 수단", example = "[\"LOCAL\"]",
					allowableValues = {"LOCAL", "TOSS", "KAKAO"},
					requiredMode = Schema.RequiredMode.REQUIRED)
			List<String> providers) {
	}
}
