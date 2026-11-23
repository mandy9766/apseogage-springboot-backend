package com.ssafy.apseogage.auth.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** CI 보호값의 성질 (NFR-032). */
class ProtectedCiTest {

	/** 실제 CI 는 88자 base64 다. 값 자체는 중요하지 않고 길이·형식만 닮게 둔다. */
	private static final String CI = "kE7pQ2mXvR4tYuIoPaSdFgHjKlZxCvBnM1234567890AbCdEfGhIjKlMnOpQrStUvWxYz+/AbCdEfGhIjKlMn=";
	private static final String PEPPER = "test-pepper-9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";

	@Test
	@DisplayName("같은 CI 와 같은 pepper 는 항상 같은 값이다 — 그래야 조회로 계정을 찾을 수 있다")
	void isDeterministic() {
		assertThat(ProtectedCi.of(CI, PEPPER)).isEqualTo(ProtectedCi.of(CI, PEPPER));
	}

	@Test
	@DisplayName("CI 가 다르면 값이 다르다")
	void differsByCi() {
		assertThat(ProtectedCi.of(CI, PEPPER))
				.isNotEqualTo(ProtectedCi.of(CI.replace('k', 'm'), PEPPER));
	}

	@Test
	@DisplayName("pepper 가 다르면 값이 다르다 — 다른 곳의 해시와 대조되지 않는 이유다")
	void differsByPepper() {
		assertThat(ProtectedCi.of(CI, PEPPER)).isNotEqualTo(ProtectedCi.of(CI, "other-pepper-that-is-also-long-enough-2026"));
	}

	@Test
	@DisplayName("HMAC-SHA256 의 hex 64자다")
	void isHexOfFixedLength() {
		assertThat(ProtectedCi.of(CI, PEPPER).value()).matches("[0-9a-f]{64}");
	}

	@Test
	@DisplayName("보호값에 CI 원문이 들어 있지 않다")
	void doesNotContainRawCi() {
		assertThat(ProtectedCi.of(CI, PEPPER).value()).doesNotContain(CI);
	}

	@Test
	@DisplayName("toString 이 값을 노출하지 않는다 — 로그에 찍히면 사람을 추적하는 데 쓸 수 있다")
	void hidesValueInToString() {
		ProtectedCi protectedCi = ProtectedCi.of(CI, PEPPER);

		assertThat(protectedCi.toString())
				.doesNotContain(protectedCi.value())
				.doesNotContain(CI);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = "   ")
	@DisplayName("빈 CI 는 거부한다 — 저장하면 서로 다른 사람이 같은 값으로 묶인다")
	void rejectsBlankCi(String blank) {
		assertThatThrownBy(() -> ProtectedCi.of(blank, PEPPER))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"short", "exactly-thirty-one-bytes-long!!"})
	@DisplayName("pepper 가 없거나 32바이트보다 짧으면 보호 없이 저장하지 않고 멈춘다")
	void rejectsMissingOrShortPepper(String weak) {
		assertThatThrownBy(() -> ProtectedCi.of(CI, weak))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("정확히 32바이트인 pepper 는 받는다")
	void acceptsMinimumLengthPepper() {
		String exactly32 = "exactly-thirty-two-bytes-long!!!";

		assertThat(exactly32.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(32);
		assertThat(ProtectedCi.of(CI, exactly32).value()).matches("[0-9a-f]{64}");
	}
}
