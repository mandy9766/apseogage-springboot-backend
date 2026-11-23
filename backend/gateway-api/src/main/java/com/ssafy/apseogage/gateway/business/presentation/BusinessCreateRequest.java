package com.ssafy.apseogage.gateway.business.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * BIZ-01 사업장 생성 요청 — <b>명세 전용 스키마</b>.
 *
 * <p>Gateway 는 이 타입으로 역직렬화하지 않는다. 본문은 문자열 그대로 Auth 로 넘긴다
 * ({@link BusinessGatewayController}). 검증 규칙은 Auth 가 소유한다.
 *
 * <p><b>그래도 타입이 필요한 이유.</b> 명세가 없으면 springdoc 이 {@code @RequestBody String}
 * 을 {@code application/json: string} 으로 적고, 그 명세로 생성된
 * {@code frontend/src/shared/api/schema.d.ts} 가 프론트에 "본문은 문자열"이라고 알려준다.
 * 같은 이유로 Auth 쪽에도 명세 전용 스키마가 있다
 * ({@link com.ssafy.apseogage.gateway.auth.presentation.SignupRequest}).
 *
 * <p>계약 원본: {@code docs/api-spec/endpoints/biz.md} 의 BIZ-01.
 */
@Schema(name = "BusinessCreateRequest", description = "사업장 생성 요청 (BIZ-01)")
public record BusinessCreateRequest(

		@Schema(description = "사업장명 (1~50자)",
				example = "로컬카페 역삼점",
				minLength = 1,
				maxLength = 50,
				requiredMode = Schema.RequiredMode.REQUIRED)
		String name,

		@Schema(description = "업종",
				example = "CAFE",
				allowableValues = {"CAFE", "RESTAURANT", "BAKERY", "BAR", "OTHER"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String industry,

		@Schema(description = "최소 유지 희망 잔액. 원 단위 정수, 0 이상",
				example = "3000000",
				minimum = "0",
				requiredMode = Schema.RequiredMode.REQUIRED)
		Long minimumReserveAmount,

		@Schema(description = "개업일 (ISO-8601 날짜). 없으면 생략한다",
				format = "date",
				example = "2024-03-02",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String openedOn) {
}
