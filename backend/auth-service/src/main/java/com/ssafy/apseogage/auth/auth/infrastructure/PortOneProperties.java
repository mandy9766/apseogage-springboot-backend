package com.ssafy.apseogage.auth.auth.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * PortOne V2 본인인증 설정 (AUTH-08 · AUTH-09).
 *
 * <p><b>실제 값은 Git 에 없다.</b> 환경변수로만 들어온다 (CLAUDE.md §9).
 * 설정이 비어도 기동을 막지 않고 호출 시점에 {@code 502} 로 답한다 —
 * 상점 발급이 끝나지 않았다고 서비스 전체가 못 뜨면 안 된다
 * ({@link SocialProviderProperties} 와 같은 판단).
 *
 * <p>CI 보호 키는 여기에 없다. 상점 연동과 수명이 다른 값이라
 * {@code apseogage.auth.identity.ci-pepper} 로 따로 두고 {@code IdentityVerificationService}
 * 가 직접 읽는다.
 *
 * @param apiBaseUrl PortOne REST API 주소
 * @param apiSecret {@code Authorization: PortOne {secret}} 에 쓰는 값
 * @param storeId 상점 ID. SDK 호출에 그대로 나간다
 * @param channelKey 본인인증 채널 키. SDK 호출에 그대로 나간다
 */
@ConfigurationProperties(prefix = "apseogage.portone")
public record PortOneProperties(
		String apiBaseUrl, String apiSecret, String storeId, String channelKey) {

	/** SDK 호출 정보를 줄 수 있는가 (AUTH-08). */
	public boolean hasStoreChannel() {
		return hasText(storeId) && hasText(channelKey);
	}

	/** 서버 조회를 할 수 있는가 (AUTH-09). */
	public boolean canQuery() {
		return hasText(apiBaseUrl) && hasText(apiSecret);
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}

	/** Secret 이 로그·에러에 찍히지 않게 막는다 (NFR-008). */
	@Override
	public String toString() {
		return "PortOneProperties[apiBaseUrl=" + apiBaseUrl
				+ ", apiSecret=***, storeId=***, channelKey=***]";
	}
}
