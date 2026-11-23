package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/**
 * CARD-07 응답 (docs/api-spec/endpoints/card.md [CARD-07]).
 *
 * <p>저장된 일정만 돌려준다 — 이 API 는 계산하지 않으므로 {@code goalEvaluation} 같은
 * Engine 산출물을 담지 않는다. 미완성 입력은 {@code missingFields} 로 그대로 노출한다
 * (숫자를 만들어 채우지 않는다).
 */
public record TimelineApprovalResponse(
		@Schema(description = "저장 뒤 올라간 시나리오 버전. 다음 요청의 expectedScenarioVersion 에 이 값을 쓴다",
				example = "4")
		long scenarioVersion,

		@Schema(description = "저장된 뒤의 전체 카드 일정. 요청에 담지 않은 카드도 현재 상태 그대로 포함된다")
		List<Card> cards,

		@Schema(description = """
				아직 값이 비어 있는 카드와 그 항목. 카드 ID 를 키로, 빠진 필드 이름 목록을 값으로 갖는다.
				빈 값을 서버가 지어내 채우지 않는다 — 비어 있다는 사실을 그대로 돌려주고 화면이 사용자에게 묻는다""",
				example = "{\"card_01JG...\": [\"amount\"]}")
		Map<String, List<String>> missingFields) {

	public record Card(
			@Schema(description = "카드 공개 식별자", example = "card_01JG2M7XKPZ9WY2RTBCDEF")
			String cardId,

			@Schema(description = "USER_SELECTED(직접 지정) 또는 AUTO_PLACED(탐색에 위임)",
					allowableValues = {"USER_SELECTED", "AUTO_PLACED"}, example = "USER_SELECTED")
			String scheduleMode,

			@Schema(description = "확정된 실행 월 (YYYY-MM)", example = "[\"2026-11\"]")
			List<String> executionMonths,

			@Schema(description = "위임 카드가 배치될 수 있는 월 범위 (YYYY-MM)")
			List<String> allowedMonths,

			@Schema(description = "한 번 실행하면 이어지는 개월 수", example = "1")
			Integer runDurationMonths,

			@Schema(description = "잠긴 카드인지. true 면 일정을 옮기려는 요청이 422 로 거절된다", example = "false")
			boolean locked,

			@Schema(description = "카드 상태", example = "CONFIRMED")
			String status) {}

	public static TimelineApprovalResponse from(Snapshot snapshot) {
		return new TimelineApprovalResponse(
				snapshot.scenarioVersion(),
				snapshot.cards().stream().map(TimelineApprovalResponse::card).toList(),
				snapshot.missingFields());
	}

	private static Card card(CardSnapshot card) {
		return new Card(card.cardId(), card.scheduleMode(),
				card.executionMonths().stream().map(m -> m.month().toString()).toList(),
				card.allowedMonths().stream().map(m -> m.month().toString()).toList(),
				card.runDurationMonths(), card.locked(), card.status());
	}
}
