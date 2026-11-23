package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import java.util.Comparator;
import java.util.List;

/**
 * CARD-02·03 응답 본문 ({@code card.md} [CARD-02] §2 · [CARD-03] §2).
 *
 * <p>내부 PK 는 없다 — {@code cardId}·{@code effectId} 는 공개 식별자다. {@code missingFields} 는
 * 이 카드 것만이다 (저장 계층의 {@code Snapshot} 은 카드별 맵을 준다).
 */
public record CardResponse(
		String cardId,
		String presetId,
		String kind,
		String actionType,
		String title,
		String status,
		boolean locked,
		List<CardEffectPayload> effects,
		String scheduleMode,
		List<String> executionMonths,
		List<String> allowedMonths,
		Integer runDurationMonths,
		List<String> missingFields,
		long scenarioVersion) {

	public static CardResponse from(Snapshot snapshot, String cardId) {
		CardSnapshot card = snapshot.cards().stream()
				.filter(c -> cardId.equals(c.cardId()))
				.findFirst()
				.orElseThrow(BusinessException::notFound);
		return new CardResponse(
				card.cardId(), card.presetId(), card.kind(), card.actionType(), card.title(),
				card.status(), card.locked(),
				card.effects().stream()
						.sorted(Comparator.comparingInt(e -> e.displayOrder()))
						.map(CardEffectPayload::from).toList(),
				card.scheduleMode(),
				card.executionMonths().stream()
						.sorted(Comparator.comparingInt(CardSnapshot.ExecutionMonth::displayOrder))
						.map(m -> m.month().toString()).toList(),
				card.allowedMonths().stream().map(m -> m.month().toString()).sorted().toList(),
				card.runDurationMonths(),
				snapshot.missingFields().getOrDefault(card.cardId(), List.of()),
				snapshot.scenarioVersion());
	}
}
