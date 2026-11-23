package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * AUTH-10 계정 연결 응답 — <b>명세 전용 스키마</b>. 실제 본문은 Auth 가 만든다.
 *
 * <p>토큰이 든다. Gateway 는 {@code Cache-Control: no-store} 로 내보낸다.
 */
@Schema(name = "IdentityLinkResponse", description = "계정 연결 결과 (AUTH-10)")
public record IdentityLinkResponse(

		@Schema(description = "연결 후 사용할 사용자 공개 ID (대상 계정)",
				example = "usr_01JAV0K3M2Q8XZPWY4RTBCDEFG", requiredMode = Schema.RequiredMode.REQUIRED)
		String userId,

		@Schema(description = "이번에 연결된 제공자", example = "KAKAO",
				allowableValues = {"LOCAL", "TOSS", "KAKAO"}, requiredMode = Schema.RequiredMode.REQUIRED)
		String linkedProvider,

		@Schema(description = "연결 완료 후 전체 로그인 수단", requiredMode = Schema.RequiredMode.REQUIRED)
		List<IdentitiesResponse.Item> identities,

		@Schema(description = "대상 계정의 대표 사업장. 없으면 null",
				example = "biz_01JAV8K3M2Q8XZPWY4RTBCDEFG", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String businessId,

		@Schema(description = "대상 사용자 기준으로 재발급된 Access Token. 기존 계정의 세션은 모두 끊긴다",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String accessToken,

		@Schema(description = "재발급 Refresh Token", requiredMode = Schema.RequiredMode.REQUIRED)
		String refreshToken,

		@Schema(description = "연결 시각", example = "2026-09-05T12:15:00+09:00", format = "date-time",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String linkedAt) {
}
