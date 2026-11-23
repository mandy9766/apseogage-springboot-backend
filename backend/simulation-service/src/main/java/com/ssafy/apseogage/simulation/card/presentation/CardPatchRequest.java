package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardPatch;
import com.ssafy.apseogage.simulation.card.domain.CardPatch.Change;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CARD-03 카드 수정 요청 → {@link CardPatch} ({@code card.md} [CARD-03] §1).
 *
 * <p><b>필드 부재와 {@code null} 을 구분해야 해서 타입이 아니라 {@link JsonNode} 를 받는다.</b>
 * 부재는 "바꾸지 않는다"이고 {@code null} 은 {@code Change.of(null)} 이다 — 저장 계층은
 * {@code runDurationMonths} 만 {@code null} 로 지우는 것을 허용하고 나머지는 {@code 400} 으로 거절한다
 * ({@code CardStorageService.merge}). 그 판정은 저장 계층 것이므로 여기서 미리 걸러 다른 답을 만들지 않는다.
 *
 * <p>{@code status} 는 공개 계약의 {@code READY | INACTIVE} 인데 저장 계층에는 {@code enabled} 만 있다.
 * {@code INACTIVE → enabled=false}, {@code READY → enabled=true}. 최종 상태는 저장 계층이 다시 계산한다 —
 * {@code READY} 를 강제하지 않는다.
 */
final class CardPatchRequest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private CardPatchRequest() {
	}

	/**
	 * @param current 현재 카드. 실행 월만 바뀌고 {@code scheduleMode} 가 함께 오지 않으면 일정 검증의 기준
	 *                모드·회차 길이를 여기서 가져온다 — {@code CardStorageService.schedule} 이 둘을 요구한다
	 */
	static CardPatch from(JsonNode body, CardSnapshot current, OffsetDateTime now) {
		if (body == null || !body.isObject()) invalid();
		var b = CardPatch.builder();

		if (body.has("title")) b.title(Change.of(text(body.get("title"))));
		if (body.has("locked")) b.locked(Change.of(bool(body.get("locked"))));
		if (body.has("status")) {
			String status = text(body.get("status"));
			if ("INACTIVE".equals(status)) b.enabled(Change.of(false));
			else if ("READY".equals(status)) b.enabled(Change.of(true));
			else invalid();
		}
		if (body.has("scheduleMode")) b.scheduleMode(Change.of(text(body.get("scheduleMode"))));
		if (body.has("runDurationMonths")) {
			JsonNode node = body.get("runDurationMonths");
			b.runDurationMonths(Change.of(node.isNull() ? null : integer(node)));
		}
		if (body.has("effects")) {
			JsonNode effects = body.get("effects");
			if (!effects.isArray()) invalid();
			var stored = new ArrayList<CardEffectSnapshot>();
			var payloads = new ArrayList<CardEffectPayload>();
			for (int i = 0; i < effects.size(); i++) {
				CardEffectPayload payload = effect(effects.get(i));
				payloads.add(payload);
				stored.add(payload.toDomain(i));
			}
			b.effects(Change.of(List.copyOf(stored)));
			b.userConfirmed(Change.of(CardCreateRequest.confirmed(payloads)));
		}

		boolean schedulePresent = body.has("executionMonths") || body.has("allowedMonths")
				|| body.has("runDurationMonths") || body.has("scheduleMode");
		// 잠금만 푸는 요청도 일정 검사를 받는다 — 후보 밖에 잠가 둔 카드를 그대로 풀면 탐색할 수 없는
		// 저장 상태가 된다. 화면은 풀 때 가장 가까운 후보 달로 함께 옮긴다 (BR-041, 2026-09-25).
		boolean unlocking = body.has("locked") && !bool(body.get("locked")) && current.locked();
		if (schedulePresent || unlocking) {
			String mode = body.has("scheduleMode") ? text(body.get("scheduleMode")) : current.scheduleMode();
			Integer runDuration = body.has("runDurationMonths")
					? (body.get("runDurationMonths").isNull() ? null : integer(body.get("runDurationMonths")))
					: current.runDurationMonths();
			List<YearMonth> execution = body.has("executionMonths")
					? months(body.get("executionMonths"))
					: current.executionMonths().stream().map(CardSnapshot.ExecutionMonth::month).toList();
			List<YearMonth> allowed = body.has("allowedMonths")
					? months(body.get("allowedMonths"))
					: current.allowedMonths().stream().map(CardSnapshot.AllowedMonth::month).toList();
			// Match CardStorageService.merge: a mode change clears omitted schedules.
			if (!java.util.Objects.equals(mode, current.scheduleMode())) {
				if ("AUTO_PLACED".equals(mode) && !body.has("executionMonths")) execution = List.of();
				if ("USER_SELECTED".equals(mode) && !body.has("allowedMonths")) allowed = List.of();
			}
			boolean locked = body.has("locked") ? bool(body.get("locked")) : current.locked();
			var schedule = CardStorageService.schedule(mode, execution, allowed, runDuration, locked, now);
			if (body.has("executionMonths")) b.executionMonths(Change.of(schedule.executionMonths()));
			if (body.has("allowedMonths")) b.allowedMonths(Change.of(schedule.allowedMonths()));
		}
		return b.build();
	}

	private static CardEffectPayload effect(JsonNode node) {
		if (node == null || !node.isObject()) invalid();
		try {
			return JSON.treeToValue(node, CardEffectPayload.class);
		} catch (DatabindException malformed) {
			invalid();
			return null;
		}
	}

	private static List<YearMonth> months(JsonNode node) {
		if (!node.isArray()) invalid();
		var months = new ArrayList<YearMonth>(node.size());
		for (JsonNode value : node) months.add(CardCreateRequest.month(text(value)));
		return months;
	}

	private static String text(JsonNode node) {
		if (node == null || node.isNull()) return null;
		if (!node.isString()) invalid();
		return node.asString();
	}

	private static Boolean bool(JsonNode node) {
		if (node == null || node.isNull()) return null;
		if (!node.isBoolean()) invalid();
		return node.asBoolean();
	}

	private static Integer integer(JsonNode node) {
		if (!node.isIntegralNumber() || !node.canConvertToInt()) invalid();
		return node.asInt();
	}

	private static void invalid() {
		throw new BusinessException(ErrorCode.VALIDATION_ERROR);
	}
}
