package com.ssafy.apseogage.simulation.card.presentation;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

/**
 * CARD-08 요청 본문 (docs/api-spec/endpoints/card.md [CARD-08] §1, BE-044).
 *
 * @param inputVersion 편집 세션의 로컬 입력 버전. 서버는 해석하지 않고 응답에 그대로 돌려준다 —
 *     프론트가 자기 최신 값과 다른 응답을 버려 늦게 도착한 과거 응답이 최신 그래프를 덮지 않게
 *     한다 (OQ-046 ③). <b>응답이 이 값을 돌려주도록 계약이 규정하므로 필수다.</b>
 * @param scenarioVersion 이 요청이 딛고 선 시나리오 버전. 실제 계산 버전과 다르면
 *     {@code previewStatus=STALE} 이다. 없으면 대조하지 않는다({@code READY})
 * @param twinVersion 기준 Twin 버전. 없으면 최신 확정 Twin 을 쓴다
 * @param placements 저장하지 않은 배치. 목록에 있는 카드는 저장된 시작 월 대신 이 달로 계산한다
 *     (Spec 2026-09-25-placement-recommendation-flow B-1). 없으면 저장된 배치 그대로다
 */
public record ScenarioPreviewRequest(
		@Schema(description = "편집 세션의 입력 버전. 응답에 그대로 돌아온다", example = "7")
		@NotNull @PositiveOrZero Long inputVersion,

		@Schema(description = "요청이 딛고 선 시나리오 버전. 다르면 previewStatus=STALE", example = "6")
		@Positive Long scenarioVersion,

		@Schema(description = "기준 Twin 버전. 미지정 시 최신 확정 Twin", example = "18")
		@Positive Long twinVersion,

		@Schema(description = "저장하지 않은 배치. 목록에 있는 카드만 이 시작 월로 계산하고 저장하지 않는다. 없으면 저장된 배치 그대로")
		List<@Valid Placement> placements) {

	/** 판에 올라간 카드 하나의 시작 월. 후보 월 포함 여부는 보지 않는다 — 잠긴 카드는 후보 밖에 있을 수 있다. */
	public record Placement(
			@Schema(description = "이 초안의 활성 카드 ID", example = "card_01JG2M7XKPZ9WY2RTBCDEF")
			@NotBlank String cardId,

			@Schema(description = "계산할 시작 월 (YYYY-MM). 기준 12개월 밖이면 422 INVALID_EXECUTION_MONTHS", example = "2026-11")
			@NotNull @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String executionMonth) {
	}
}
