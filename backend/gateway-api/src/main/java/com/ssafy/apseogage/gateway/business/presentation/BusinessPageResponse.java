package com.ssafy.apseogage.gateway.business.presentation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * BIZ-04 목록 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>{@link com.ssafy.apseogage.gateway.common.api.PageResponse} 와 모양이 같다. 그쪽은
 * 제네릭이라 {@code @Schema(implementation = ...)} 에 항목 타입을 실을 수 없어, 명세에는
 * 이 구체 타입을 쓴다. 값을 만들지 않는다 — Gateway 는 Auth 응답 본문을 그대로 보존한다.
 *
 * <p>페이지 형식은 공통규약 §4 다. 계약 원본: {@code docs/api-spec/endpoints/biz.md} 의 BIZ-04.
 */
@Schema(name = "BusinessPageResponse", description = "접근 가능한 사업장 목록 (BIZ-04)")
public record BusinessPageResponse(

		@Schema(description = "사업장 목록. 없으면 빈 배열",
				requiredMode = Schema.RequiredMode.REQUIRED)
		List<BusinessSummary> content,

		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		PageInfo page) {

	/** 공통규약 §4 의 페이지 메타데이터. */
	@Schema(name = "PageInfo", description = "페이지 메타데이터 (공통규약 §4)")
	public record PageInfo(

			@Schema(description = "페이지 번호 (0부터)", example = "0",
					requiredMode = Schema.RequiredMode.REQUIRED)
			int number,

			@Schema(description = "페이지 크기", example = "20",
					requiredMode = Schema.RequiredMode.REQUIRED)
			int size,

			@Schema(description = "전체 건수", example = "1",
					requiredMode = Schema.RequiredMode.REQUIRED)
			long totalElements,

			@Schema(description = "전체 페이지 수", example = "1",
					requiredMode = Schema.RequiredMode.REQUIRED)
			int totalPages,

			@Schema(description = "다음 페이지 존재 여부", example = "false",
					requiredMode = Schema.RequiredMode.REQUIRED)
			boolean hasNext) {
	}
}
