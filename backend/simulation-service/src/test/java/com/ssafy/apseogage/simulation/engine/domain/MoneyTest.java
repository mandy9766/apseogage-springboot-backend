package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link Money} — 원 단위 정수 강제 (FR-NORM-003). */
class MoneyTest {

	@Test
	@DisplayName("나눗셈 메서드를 제공하지 않는다 (FR-NORM-003 — 나머지 처리는 부르는 쪽 규칙이다)")
	void hasNoDivideMethod() {
		boolean hasDivide = Arrays.stream(Money.class.getDeclaredMethods())
				.map(Method::getName)
				.anyMatch(n -> n.equals("divide") || n.equals("dividedBy") || n.equals("div"));

		assertThat(hasDivide)
				.as("divide 를 열면 나머지 처리 규칙이 하나로 고정돼 부르는 쪽이 자기 규칙을 못 쓴다")
				.isFalse();
	}

	@Test
	@DisplayName("금액은 long 하나로만 표현된다 — 실수 필드가 없다")
	void holdsOnlyIntegerWon() {
		assertThat(Money.class.getRecordComponents()).hasSize(1);
		assertThat(Money.class.getRecordComponents()[0].getType()).isEqualTo(long.class);
	}

	@Test
	@DisplayName("더하기·빼기·정수배는 원 단위 오차 없이 계산된다")
	void arithmeticIsExact() {
		Money a = Money.of(1_234_567L);
		Money b = Money.of(765_433L);

		assertThat(a.plus(b)).isEqualTo(Money.of(2_000_000L));
		assertThat(a.minus(b)).isEqualTo(Money.of(469_134L));
		assertThat(a.times(3)).isEqualTo(Money.of(3_703_701L));
	}

	@Test
	@DisplayName("오버플로는 조용히 넘어가지 않고 예외로 터진다")
	void overflowThrowsInsteadOfWrapping() {
		Money huge = Money.of(Long.MAX_VALUE);

		assertThatThrownBy(() -> huge.plus(Money.of(1L)))
				.isInstanceOf(ArithmeticException.class);
	}

	@Test
	@DisplayName("절댓값과 부호 판정")
	void absAndSign() {
		assertThat(Money.of(-500_000L).abs()).isEqualTo(Money.of(500_000L));
		assertThat(Money.of(-1L).isNegative()).isTrue();
		assertThat(Money.ZERO.isNegative()).isFalse();
		assertThat(Money.of(500_000L).isAtLeast(Money.of(500_000L))).isTrue();
		assertThat(Money.of(499_999L).isAtLeast(Money.of(500_000L))).isFalse();
	}
}
