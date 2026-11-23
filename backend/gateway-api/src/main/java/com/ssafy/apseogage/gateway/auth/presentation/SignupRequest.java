package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-02 회원가입 요청 — <b>명세 전용 스키마</b>.
 *
 * <p>Gateway 는 이 타입으로 역직렬화하지 않는다. 본문은 문자열 그대로 Auth 로 넘긴다
 * ({@link AuthGatewayController}). 검증 규칙은 Auth 가 소유하고, Gateway 가 같은 규칙을
 * 한 번 더 들고 있으면 두 곳이 어긋날 때 오류 상세가 계약과 달라진다.
 *
 * <p><b>그래도 타입이 필요한 이유.</b> 명세가 없으면 springdoc 이 {@code @RequestBody String}
 * 을 {@code application/json: string} 으로 적는다. 그 명세로 생성된
 * {@code frontend/src/shared/api/schema.d.ts} 는 프론트에 "본문은 문자열"이라고 알려준다 —
 * 실제 계약과 다른 값을 CI 가 통과시키는 상태가 된다.
 *
 * <p>계약 원본: {@code docs/api-spec/endpoints/auth.md} 의 AUTH-02.
 */
@Schema(name = "SignupRequest", description = "이메일 회원가입 요청 (AUTH-02)")
public record SignupRequest(

		@Schema(description = "로그인 이메일. RFC 5322 형식", format = "email",
				example = "owner@example.com",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String email,

		@Schema(description = "비밀번호. 8~64자, 영문·숫자·특수문자 중 2종 이상",
				example = "Example!2026",
				minLength = 8,
				maxLength = 64,
				requiredMode = Schema.RequiredMode.REQUIRED)
		String password,

		@Schema(description = "표시명 (1~20자)",
				example = "김사장",
				minLength = 1,
				maxLength = 20,
				requiredMode = Schema.RequiredMode.REQUIRED)
		String nickname,

		@Schema(description = "이용약관 동의. true여야 한다",
				example = "true",
				requiredMode = Schema.RequiredMode.REQUIRED)
		boolean termsAgreed,

		@Schema(description = "가입 전 본인인증(AUTH-15·16)에서 VERIFIED 된 식별자. "
						+ "보내면 그 CI 로 본인인증 정보를 함께 저장한다. "
						+ "이미 그 CI 로 가입한 계정이 있으면 409 CI_ALREADY_REGISTERED 다",
				example = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String identityVerificationId) {
}
