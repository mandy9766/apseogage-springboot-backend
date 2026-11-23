package com.ssafy.apseogage.simulation.ai.commercialarea.domain;

import java.util.Objects;

/**
 * 외부 상권 자료의 출처 ({@code simulation.commercial_area_dataset}).
 *
 * <p>{@code BR-045} — "외부 상권 데이터 답변은 제공 기관·지역·기간·갱신 시점을 표시한다."
 * 그 중 제공 기관·자료명·원본 링크가 여기서 온다.
 *
 * <p><b>{@code url} 을 응답에서 서버가 준다.</b> {@code AI-11} 계약이 못박는다 —
 * "{@code navigation.href} 는 Backend 가 생성한 허용된 내부 경로 또는 외부 제공기관
 * URL 만 반환하며 LLM 이 임의 URL 을 만들지 못하게 한다."
 *
 * @param provider    제공 기관. 예: {@code 서울열린데이터광장}
 * @param name        자료명. {@code sources[].dataset}
 * @param url         원본 페이지. {@code sources[].navigation.href}
 * @param license     이용허락범위. 출처표시 의무를 추적한다
 */
public record CommercialAreaDataset(String provider, String name, String url, String license) {

	public CommercialAreaDataset {
		Objects.requireNonNull(provider, "provider");
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(url, "url");
	}
}
