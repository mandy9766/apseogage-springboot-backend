package com.ssafy.apseogage.financial.integration.domain;

/**
 * 1원 입금 거래내역에 찍히는 기업명 (FR-DATA-024, DS-07).
 *
 * <h2>왜 타입인가 — 길이 제약이 제공자 쪽에 있다</h2>
 * SSAFY {@code openAccountAuth} 의 {@code authText} 는 <b>20자 이하</b>다
 * ({@code capability-matrix.md} §2.9.1). 넘기면 제공자가 거절하는데, 그 시점에는
 * 이미 요청이 나간 뒤라 원인을 따라가기 번거롭다. 설정을 읽는 순간 막는다.
 *
 * <h2>왜 저장하지 않는가</h2>
 * {@code checkAuthCode} 가 같은 {@code authText} 를 <b>다시</b> 요구하는데
 * {@code account_verification} 에 담을 칸이 없다. 그래서 값을 인증마다 다르게 만들지 않고
 * <b>설정값 하나로 고정</b>한다 — 고정하면 DS-08 에서 다시 만들 수 있어 저장할 이유가
 * 사라진다 (BE-004 결정, 2026-09-11).
 *
 * <p>그 대신 이 값은 <b>운영 중에 바꾸면 안 된다.</b> 바꾸는 순간 진행 중이던
 * {@code PENDING} 검증이 전부 검증 불가가 된다 — 제공자가 옛 {@code authText} 로 기록한
 * 거래를 새 값으로 조회하기 때문이다. 바꿔야 하면 진행 중 검증이 모두 만료된 뒤에 한다.
 *
 * <p>비밀이 아니다 — 사용자 거래내역에 그대로 찍히는 값이라 {@link SecretText} 가 아니다.
 */
public final class OwnershipAuthText {

	/** 제공자 제약 (§2.9.1). */
	public static final int MAX_LENGTH = 20;

	private final String value;

	private OwnershipAuthText(String value) {
		this.value = value;
	}

	/**
	 * @throws IllegalStateException 비어 있거나 20자를 넘을 때. 설정 오류를 첫 사용 시점에
	 *         드러낸다 — 제공자가 거절한 뒤에 알면 원인이 멀다
	 */
	public static OwnershipAuthText of(String raw) {
		String trimmed = raw == null ? "" : raw.trim();
		if (trimmed.isEmpty()) {
			throw new IllegalStateException(
					"소유 확인 표시명(apseogage.integration.financial.ssafy.auth-text)이 비어 있다. "
							+ "이 값이 없으면 사용자가 거래내역에서 어느 1원 입금인지 구분할 수 없다");
		}
		if (trimmed.length() > MAX_LENGTH) {
			throw new IllegalStateException(
					"소유 확인 표시명이 %d자다. 제공자 제약은 %d자 이하다 (capability-matrix §2.9.1)"
							.formatted(trimmed.length(), MAX_LENGTH));
		}
		return new OwnershipAuthText(trimmed);
	}

	public String value() {
		return value;
	}

	@Override
	public String toString() {
		return value;
	}
}
