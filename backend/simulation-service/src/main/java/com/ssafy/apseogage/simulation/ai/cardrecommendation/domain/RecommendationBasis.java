package com.ssafy.apseogage.simulation.ai.cardrecommendation.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * 추천의 근거 시점 ({@code CARD-10} 응답의 {@code context}).
 *
 * <p><b>확인된 값만 담는다.</b> Twin 을 조회하지 못했으면 이 객체 자체가 없다
 * ({@code null}) — 현재 시각이나 요청에서 온 {@code twinVersion} 을 채우면 검증되지 않은
 * 값이 근거 시점으로 표시된다. 요청값은 우리가 확인한 것이 아니라 사용자가 보낸 것이다.
 *
 * @param twinVersion 확인된 Twin 버전 번호
 * @param dataAsOf    Twin 조회 응답의 {@code asOf}. 우리가 만든 시각이 아니다
 */
public record RecommendationBasis(int twinVersion, Instant dataAsOf) {

	public RecommendationBasis {
		Objects.requireNonNull(dataAsOf, "dataAsOf");
	}
}
