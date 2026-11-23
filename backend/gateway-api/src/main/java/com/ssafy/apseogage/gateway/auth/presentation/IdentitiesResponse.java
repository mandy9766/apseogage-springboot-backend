package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * AUTH-11 연결된 로그인 수단 응답 — <b>명세 전용 스키마</b>. 실제 본문은 Auth 가 만든다.
 */
@Schema(name = "IdentitiesResponse", description = "연결된 로그인 수단 목록 (AUTH-11)")
public record IdentitiesResponse(

		@Schema(description = "로그인 수단 목록. 연결 순서", requiredMode = Schema.RequiredMode.REQUIRED)
		List<Item> identities,

		@Schema(description = "본인인증 완료 여부", example = "true",
				requiredMode = Schema.RequiredMode.REQUIRED)
		boolean identityVerified) {

	@Schema(name = "IdentityItem", description = "로그인 수단 하나")
	public record Item(

			@Schema(description = "로그인 수단 공개 ID", example = "aid_01JT5AM7XKPZ9WY2RTBCDEFGH",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String authIdentityId,

			@Schema(description = "제공자", example = "KAKAO", allowableValues = {"LOCAL", "TOSS", "KAKAO"},
					requiredMode = Schema.RequiredMode.REQUIRED)
			String provider,

			@Schema(description = "마스킹 로그인 식별자. LOCAL 은 이메일, 소셜은 제공자 ID 앞 2자 + 제공자명",
					example = "own***@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
			String maskedIdentifier,

			@Schema(description = "연결 상태. 해제된 수단은 목록에서 사라지므로 항상 ACTIVE",
					example = "ACTIVE", allowableValues = {"ACTIVE"},
					requiredMode = Schema.RequiredMode.REQUIRED)
			String status,

			@Schema(description = "연결 시각", example = "2026-09-05T12:15:00+09:00", format = "date-time",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String linkedAt,

			@Schema(description = "마지막 로그인 시각. 없으면 null", example = "2026-09-05T12:15:00+09:00",
					format = "date-time", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
			String lastUsedAt,

			@Schema(description = "해제 가능 여부. 수단이 1개면 false", example = "true",
					requiredMode = Schema.RequiredMode.REQUIRED)
			boolean removable) {
	}
}
