package com.ssafy.apseogage.simulation.card;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.presentation.CardEffectPayload;
import com.ssafy.apseogage.simulation.card.presentation.CardEffectPayloadAccess;

/** {@link CardEffectPayloadTest} 가 presentation 패키지의 패키지 전용 변환에 닿는 통로. */
final class Adapter {
	private Adapter() {
	}

	static CardEffectSnapshot toDomain(CardEffectPayload payload, int order) {
		return CardEffectPayloadAccess.toDomain(payload, order);
	}

	static CardEffectPayload from(CardEffectSnapshot stored) {
		return CardEffectPayloadAccess.from(stored);
	}
}
