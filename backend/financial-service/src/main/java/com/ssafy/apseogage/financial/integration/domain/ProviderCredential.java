package com.ssafy.apseogage.financial.integration.domain;

/**
 * 제공자 호출에 필요한 사용자 단위 자격증명.
 *
 * <p>MVP 는 PoC 사용자 1명이라 {@code SSAFY_FINANCE_USER_KEY} 를 설정에서 읽는다.
 * 다중 사용자 단계에서는 {@code data_source.credential_ref} 가 가리키는 보관소에서
 * 꺼내 오게 된다 — 그때 바뀌는 것은 <b>이 객체를 만드는 쪽</b>이지 포트 시그니처가 아니다
 * (open-issues OI-005).
 *
 * <p>앱 단위 키({@code apiKey})는 여기 없다. 그것은 사용자마다 달라지지 않으므로
 * Adapter 설정에 둔다.
 *
 * @param userKey 사용자별 키. Mock Adapter 는 쓰지 않는다
 */
public record ProviderCredential(SecretText userKey) {

	/** Mock 경로용. 자격증명이 필요 없다는 뜻을 타입으로 남긴다. */
	public static ProviderCredential none() {
		return new ProviderCredential(SecretText.of(""));
	}
}
