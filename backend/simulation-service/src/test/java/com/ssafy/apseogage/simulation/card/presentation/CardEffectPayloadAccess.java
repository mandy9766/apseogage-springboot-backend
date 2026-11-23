package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;

/**
 * 테스트 전용. {@link CardEffectPayload} 의 패키지 전용 변환을 다른 테스트 패키지에 연다.
 * 운영 코드의 가시성을 넓히지 않기 위해 테스트 소스에 둔다.
 */
public final class CardEffectPayloadAccess {
	private CardEffectPayloadAccess() {
	}

	public static CardEffectSnapshot toDomain(CardEffectPayload payload, int order) {
		return payload.toDomain(order);
	}

	public static CardEffectPayload from(CardEffectSnapshot stored) {
		return CardEffectPayload.from(stored);
	}
}
