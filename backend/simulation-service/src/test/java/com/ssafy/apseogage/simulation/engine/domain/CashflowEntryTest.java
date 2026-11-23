package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link CashflowEntry} 생성 규칙 회귀 (Spec 2026-09-11-simulation-input-integrity §핵심 설계 3).
 *
 * <p>이 클래스가 새로 만드는 것은 없다 — {@code origin} 필수화는 이미 동작하는 규칙이고, 여기서는
 * 그 규칙이 사라지지 않게 계약 테스트로 고정한다.
 */
class CashflowEntryTest {

	private static final LocalDate DATE = LocalDate.of(2026, 9, 1);

	@Test
	@DisplayName("origin 이 null 이면 CashflowEntry 를 만들 수 없다 (BR-013, FR-SIM-014 근거)")
	void originNullRejected() {
		assertThatThrownBy(() -> new CashflowEntry(DATE, Money.of(1_000L), null, "e1", "BANK_ACCOUNT", null))
				.isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("origin 이 null 이면 축약 생성자로도 만들 수 없다")
	void originNullRejectedViaShorthandConstructor() {
		assertThatThrownBy(() -> new CashflowEntry(DATE, Money.of(1_000L), null))
				.isInstanceOf(NullPointerException.class);
	}
}
