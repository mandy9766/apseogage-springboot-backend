package com.ssafy.apseogage.auth.auth.application;

/**
 * 제공자에게서 확인한 소셜 계정 (AUTH-04).
 *
 * <p>제공자 Access Token 은 여기 없다. 인가 코드를 교환해 사용자를 조회하는 데에만 쓰고
 * 버린다 — 저장하면 폐기·만료 관리가 따라붙는데 지금 다시 쓸 곳이 없다.
 * 외부 API Access Token 캐시는 {@code S15P21A308-230} 범위다.
 *
 * @param providerUserId 제공자 계정 식별자. 이메일이 아니다
 * @param email 제공자가 준 이메일. 동의하지 않았으면 {@code null}
 * @param nickname 제공자가 준 표시명. 없으면 {@code null}
 */
public record SocialProfile(String providerUserId, String email, String nickname) {

	/** 로그에 이메일이 섞여 나가지 않게 막는다 (NFR-008). */
	@Override
	public String toString() {
		return "SocialProfile[providerUserId=" + providerUserId + ", email=***, nickname=***]";
	}
}
