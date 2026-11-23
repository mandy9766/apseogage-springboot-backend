package com.ssafy.apseogage.gateway.business.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * BIZ-01·02·03 사업장 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>{@link BusinessCreateRequest} 와 같은 이유로 존재한다. Gateway 는 Auth 응답 본문을
 * 파싱하지 않고 그대로 보존한다.
 *
 * <p>계약 원본: {@code docs/api-spec/endpoints/biz.md} 의 BIZ-01·02·03.
 */
@Schema(name = "BusinessResponse", description = "사업장 상세 (BIZ-01·02·03)")
public record BusinessResponse(

		@Schema(description = "사업장 공개 ID", example = "biz_01JAV8K3M2Q8XZPWY4RTBCDEFG",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String businessId,

		@Schema(description = "사업장명", example = "로컬카페 역삼점",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String name,

		@Schema(description = "업종", example = "CAFE",
				allowableValues = {"CAFE", "RESTAURANT", "BAKERY", "BAR", "OTHER"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String industry,

		@Schema(description = "최소 유지 희망 잔액. 원 단위 정수", example = "3000000",
				requiredMode = Schema.RequiredMode.REQUIRED)
		Long minimumReserveAmount,

		@Schema(description = "개업일. 미등록이면 null", format = "date", example = "2024-03-02",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String openedOn,

		@Schema(description = "최신 Financial Twin 버전. 미생성이면 null", example = "3",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		Long twinVersion,

		@Schema(description = "생성 시각 (offset 포함)", format = "date-time",
				example = "2026-09-05T10:23:11+09:00",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String createdAt) {
}
