package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;

/**
 * DS-04 요청 본문. 세 필드 모두 조건부라 {@code @NotNull} 이 없다 —
 * 무엇이 필요한지는 <b>기존 소스의 유형</b>에 달려 있고, 그 판정은
 * {@code ReconnectDecision} 의 4단계가 한다.
 *
 * <p>{@code authorizationCode} 는 {@link ConnectRequest} 와 같은 이유로 command에 원문을 넣지 않고
 * 존재 여부를 전한다. 원문은 전체 요청 fingerprint 계산에만 잠시 사용한다 (NFR-008).
 *
 * @param adapterMode 기존 연동 방식 확인용. 생략하면 기존 값을 쓴다.
 *        다른 값을 주면 {@code 409} 다 — 전환은 연결 해제 후 신규 연결로 한다
 */
public record ReconnectRequest(
		String ownershipVerificationId,
		String authorizationCode,
		AdapterExposure adapterMode) {

	public boolean hasAuthorizationCode() {
		return authorizationCode != null && !authorizationCode.isBlank();
	}
}
