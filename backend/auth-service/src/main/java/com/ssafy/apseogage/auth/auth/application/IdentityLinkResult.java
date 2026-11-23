package com.ssafy.apseogage.auth.auth.application;

import java.time.Instant;
import java.util.List;

/**
 * 계정 연결 결과 (AUTH-10 §2). 그대로 응답 본문이다.
 *
 * @param userId 연결 후 쓸 사용자 — 대상(기존) 계정의 {@code usr_}
 * @param linkedProvider 이번에 옮겨진 제공자. 여러 개면 첫 번째
 * @param businessId 대상의 대표 사업장. 없으면 {@code null}
 * @param accessToken 대상 사용자 기준 새 세션. 호출자의 기존 세션은 모두 끊겼다
 */
public record IdentityLinkResult(
		String userId,
		String linkedProvider,
		List<LinkedIdentities.Item> identities,
		String businessId,
		String accessToken,
		String refreshToken,
		Instant linkedAt) {

	/** 로그에 Token 이 섞여 나가지 않게 막는다 (NFR-008). */
	@Override
	public String toString() {
		return "IdentityLinkResult[userId=" + userId + ", linkedProvider=" + linkedProvider
				+ ", accessToken=***, refreshToken=***]";
	}
}
