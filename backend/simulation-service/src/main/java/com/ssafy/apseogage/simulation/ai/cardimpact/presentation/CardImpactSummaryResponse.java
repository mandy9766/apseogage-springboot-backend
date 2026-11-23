package com.ssafy.apseogage.simulation.ai.cardimpact.presentation;

import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactSummary;
import java.util.List;

/**
 * {@code CARD-09} 응답 본문.
 *
 * <p><b>내부 3상태를 외부 2상태로 줄인다.</b> {@code DISCARDED}(숫자가 어긋나 버렸다)와
 * {@code UNAVAILABLE}(AI 를 쓸 수 없었다)은 화면에서 같은 결과다 — 요약을 보여주지
 * 않는다. 계약이 정한 값이 둘뿐이므로 여기서 합친다.
 *
 * <p><b>로그에서는 합치지 않는다.</b> 두 경우는 원인이 다르고, 요청 ID 로 단계별 상태와
 * 오류를 구분하라는 것이 {@code FR-AI-015} 의 요구다. 화면이 두 경우를 다르게 안내할
 * 필요가 생기면 그때 계약을 바꾼다. 지금 임의로 늘리지 않는다.
 *
 * <p>도메인 타입을 그대로 직렬화하지 않는다. 도메인은 판정에 편한 모양이고 응답은 계약이
 * 정한 모양이다 — 도메인을 고칠 때 프런트가 같이 깨지면 안 된다.
 *
 * @param status      {@code AVAILABLE} 또는 {@code UNAVAILABLE}
 * @param summary     요약 문장. {@code UNAVAILABLE} 이면 {@code null}
 * @param limitations 직접 입력·예측 미실행이라는 한계
 */
public record CardImpactSummaryResponse(
	Status status,
	String summary,
	List<String> limitations) {

	/** 공개 계약의 상태값. 내부 {@code SummaryStatus} 와 다른 타입이다. */
	public enum Status {

		/** 문장을 보여줄 수 있다. */
		AVAILABLE,

		/** 요약을 보여주지 않는다. AI 장애이거나 입력과 어긋난 출력이다. */
		UNAVAILABLE
	}

	public static CardImpactSummaryResponse from(CardImpactSummary summary) {
		if (!summary.available()) {
			// 폐기된 문장의 한계 문구는 근거가 없다. 함께 버린다.
			return new CardImpactSummaryResponse(Status.UNAVAILABLE, null, List.of());
		}
		return new CardImpactSummaryResponse(
			Status.AVAILABLE, summary.summary(), summary.limitations());
	}
}
