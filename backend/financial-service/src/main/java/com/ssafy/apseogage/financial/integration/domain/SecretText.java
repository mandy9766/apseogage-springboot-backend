package com.ssafy.apseogage.financial.integration.domain;

import java.util.Objects;

/**
 * 로그·덤프에 절대 나가면 안 되는 문자열을 담는다. 계좌번호 원문, apiKey, userKey 가 여기 들어간다.
 *
 * <p>{@code String} 을 그대로 들고 다니면 언젠가 누군가 {@code log.info("{}", account)} 를 쓴다.
 * record 의 자동 생성 {@code toString()} 도 마찬가지다 — 필드를 전부 펼친다.
 * 그래서 값 자체를 타입으로 감싸고 {@link #toString()} 을 마스킹으로 고정한다.
 * 원문이 필요한 지점(HTTP 요청 본문 조립)에서만 {@link #reveal()} 을 부른다.
 *
 * <p>이 규칙은 {@code MaskingRulesTest} 의 grep 검증이 함께 지킨다 (NFR-006, CLAUDE.md §9).
 */
public final class SecretText {

	private static final String MASK = "****";

	private final String value;

	private SecretText(String value) {
		this.value = value;
	}

	public static SecretText of(String value) {
		return new SecretText(Objects.requireNonNull(value, "SecretText 에 null 을 담지 않는다"));
	}

	/** 원문. 외부 요청 조립처럼 값이 실제로 필요한 곳에서만 부른다. */
	public String reveal() {
		return value;
	}

	public boolean isBlank() {
		return value.isBlank();
	}

	@Override
	public String toString() {
		return MASK;
	}

	/**
	 * 값 비교는 허용한다 — 같은 계좌인지 판정해야 할 때가 있다.
	 * 짧은 문자열이라 상수 시간 비교의 실익이 없어 단순 비교를 쓴다.
	 */
	@Override
	public boolean equals(Object o) {
		return o instanceof SecretText other && value.equals(other.value);
	}

	@Override
	public int hashCode() {
		return value.hashCode();
	}
}
