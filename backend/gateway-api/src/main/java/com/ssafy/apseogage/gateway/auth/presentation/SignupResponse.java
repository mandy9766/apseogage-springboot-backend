package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * AUTH-02 회원가입 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>{@link SignupRequest} 와 같은 이유로 둔다. Gateway 는 Auth 응답 본문을 파싱하지 않고
 * 상태·Content-Type·본문을 그대로 보존한다.
 *
 * <p><b>Auth 가 지금 실제로 돌려주는 필드만 적는다.</b> 계약(AUTH-02)의
 * {@code user.businessId} 와 {@code onboardingStep} 은 아직 응답에 없다 — 대표 사업장은
 * 사업장 조회·선택(S15P21A308-333)이, 온보딩 단계는 Financial 연동이 채운다.
 * 여기에 미리 적으면 프론트 타입이 없는 필드를 있다고 알려준다.
 */
@Schema(name = "SignupResponse", description = "회원가입·중복 요청 재시도 공통 응답 (AUTH-02)")
public record SignupResponse(

		@Schema(description = "액세스 토큰 (30분)", example = "eyJhbGciOiJSUzI1NiJ9...",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String accessToken,

		@Schema(description = "리프레시 토큰 (14일). 형식에 의존하지 않는 불투명 값",
				example = "8xKq2mVnR4tZ7yBw1cLdE6sHgJfKpQnM3vXaYuTiObP",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String refreshToken,

		@Schema(description = "토큰 타입. 항상 Bearer", example = "Bearer",
				allowableValues = "Bearer", requiredMode = Schema.RequiredMode.REQUIRED)
		String tokenType,

		@Schema(description = "액세스 토큰 만료까지 남은 초", example = "1800",
				minimum = "1", requiredMode = Schema.RequiredMode.REQUIRED)
		long expiresIn,

		@Schema(description = "이번 요청으로 새로 만들어진 계정인지. 회원가입은 항상 true", example = "true",
				requiredMode = Schema.RequiredMode.REQUIRED)
		boolean isNewUser,

		@Schema(description = "가입한 사용자", requiredMode = Schema.RequiredMode.REQUIRED)
		User user,

		@ArraySchema(
				arraySchema = @Schema(description = "연결된 로그인 수단", example = "[\"LOCAL\"]",
						requiredMode = Schema.RequiredMode.REQUIRED),
				schema = @Schema(allowableValues = {"LOCAL", "TOSS", "KAKAO"}))
		List<String> linkedProviders) {

	@Schema(name = "SignupResponseUser", description = "가입한 사용자")
	public record User(

			@Schema(description = "사용자 공개 ID. 내부 PK 를 노출하지 않는다 (공통규약 §5)",
					example = "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String userId,

			@Schema(description = "가입 이메일", format = "email", example = "owner@example.com",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String email,

			@Schema(description = "표시명", example = "김사장",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String nickname) {
	}
}
