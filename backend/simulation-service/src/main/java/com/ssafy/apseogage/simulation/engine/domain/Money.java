package com.ssafy.apseogage.simulation.engine.domain;

/**
 * 원 단위 정수 금액 (FR-NORM-003).
 *
 * <p>이 프로젝트의 모든 금액은 원 단위 정수다. {@code double} · {@code float} ·
 * {@code BigDecimal} 소수부를 쓰지 않는다. 반올림으로 원 단위 오차가 나면
 * "동일 입력 → 동일 결과"(NFR-001, FR-SIM-002)가 깨진다.
 *
 * <p><b>나눗셈을 제공하지 않는다.</b> 나누는 순간 나머지를 어떻게 처리할지 결정해야 하고,
 * 그 결정은 도메인마다 다르다 (분할 납부는 마지막 회차에 몰고, 배분은 큰 쪽부터 준다).
 * 여기서 하나로 정해버리면 부르는 쪽이 자기 규칙을 표현할 수 없다.
 * 나눠야 한다면 부르는 쪽이 {@link #won()} 을 꺼내 자기 규칙으로 나누고 다시 {@link #of(long)} 한다.
 */
public record Money(long won) implements Comparable<Money> {

	public static final Money ZERO = new Money(0L);

	public static Money of(long won) {
		return won == 0L ? ZERO : new Money(won);
	}

	public Money plus(Money other) {
		return of(Math.addExact(this.won, other.won));
	}

	public Money minus(Money other) {
		return of(Math.subtractExact(this.won, other.won));
	}

	/** 정수배만 허용한다. 배율을 실수로 받지 않는 이유는 클래스 주석 참조. */
	public Money times(long factor) {
		return of(Math.multiplyExact(this.won, factor));
	}

	public Money negated() {
		return of(Math.negateExact(this.won));
	}

	public Money abs() {
		return won < 0 ? negated() : this;
	}

	public boolean isNegative() {
		return won < 0;
	}

	public boolean isLessThan(Money other) {
		return this.won < other.won;
	}

	public boolean isAtLeast(Money other) {
		return this.won >= other.won;
	}

	@Override
	public int compareTo(Money other) {
		return Long.compare(this.won, other.won);
	}

	@Override
	public String toString() {
		return won + "원";
	}
}
