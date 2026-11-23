package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link AttemptQuota} — 사업장 단위 카운터의 경계. */
class AttemptQuotaTest {

	private static final VerificationPolicy POLICY = VerificationPolicy.defaults();

	@Test
	@DisplayName("경계는 '미만' 이다 — 상한과 같아지는 순간 막힌다")
	void capIsExclusive() {
		assertThat(new AttemptQuota(19, 0).attemptAllowed(POLICY)).isTrue();
		assertThat(new AttemptQuota(20, 0).attemptAllowed(POLICY)).isFalse();
		assertThat(new AttemptQuota(0, 9).startAllowed(POLICY)).isTrue();
		assertThat(new AttemptQuota(0, 10).startAllowed(POLICY)).isFalse();
	}

	@Test
	@DisplayName("두 카운터는 서로를 막지 않는다")
	void countersAreIndependent() {
		assertThat(new AttemptQuota(99, 0).startAllowed(POLICY)).isTrue();
		assertThat(new AttemptQuota(0, 99).attemptAllowed(POLICY)).isTrue();
	}

	@Test
	@DisplayName("음수는 만들 수 없다 — 그대로 두면 '상한 미만' 으로 통과해 제한이 사라진다")
	void negativeCountersAreRejected() {
		assertThatThrownBy(() -> new AttemptQuota(-1, 0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AttemptQuota(0, -1)).isInstanceOf(IllegalArgumentException.class);
	}
}
