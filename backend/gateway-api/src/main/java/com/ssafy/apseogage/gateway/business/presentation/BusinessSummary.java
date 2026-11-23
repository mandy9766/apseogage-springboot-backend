package com.ssafy.apseogage.gateway.business.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * BIZ-04 목록의 한 항목 — <b>명세 전용 스키마</b>.
 *
 * <p>상세({@link BusinessResponse})와 필드가 다르다. 목록은 사업장을 <b>고르기 위한</b>
 * 최소 정보만 준다 — 금액·개업일·Twin 버전은 상세에서 읽는다.
 *
 * <p>계약 원본: {@code docs/api-spec/endpoints/biz.md} 의 BIZ-04.
 */
@Schema(name = "BusinessSummary", description = "접근 가능한 사업장 한 건 (BIZ-04)")
public record BusinessSummary(

		@Schema(description = "사업장 공개 ID", example = "biz_01JAV8K3M2Q8XZPWY4RTBCDEFG",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String businessId,

		@Schema(description = "사업장명", example = "로컬카페 역삼점",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String name,

		@Schema(description = "인증 사용자의 현재 멤버십 역할", example = "OWNER",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String role,

		@Schema(description = "대표 매장. 미등록이면 null",
				example = "str_01JAV8K3M2Q8XZPWY4RTBCDEFG",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String primaryStoreId) {
}
