package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link ChallengeHint} — DS-07 안내 문구. */
class ChallengeHintTest {

	private static final OwnershipAuthText AUTH_TEXT = OwnershipAuthText.of("앞서가게");

	@Test
	@DisplayName("계약 예시(3자리)가 아니라 실제 자릿수(4자리)를 안내한다")
	void ssafyHintSaysFourDigits() {
		assertThat(ChallengeHint.of(ProviderCode.SSAFY_FINANCE, AUTH_TEXT)).contains("4자리");
	}

	@Test
	@DisplayName("표시명을 문구에 넣는다 — 없으면 어느 1원 입금인지 못 찾는다")
	void hintCarriesTheAuthText() {
		assertThat(ChallengeHint.of(ProviderCode.SSAFY_FINANCE, AUTH_TEXT)).contains("앞서가게");
	}

	@Test
	@DisplayName("MOCK 도 같은 자릿수로 안내한다 — 시연에서 문구가 달라지면 버그로 보인다")
	void mockMatchesRealDigits() {
		assertThat(ChallengeHint.codeDigits(ProviderCode.MOCK))
				.isEqualTo(ChallengeHint.codeDigits(ProviderCode.SSAFY_FINANCE));
	}

	@Test
	@DisplayName("1원 인증을 지원하지 않는 제공자는 문구를 지어내지 않고 터뜨린다")
	void unsupportedProviderThrows() {
		assertThatThrownBy(() -> ChallengeHint.of(ProviderCode.TOSS_PLACE, AUTH_TEXT))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("소유 확인");
	}

	@Test
	@DisplayName("인증값 자체는 문구에 없다 — 우리는 그 값을 알지도 못한다")
	void hintNeverCarriesTheCode() {
		String hint = ChallengeHint.of(ProviderCode.SSAFY_FINANCE, AUTH_TEXT);

		// MockFinancialAccountAdapter 의 고정 코드. 어떤 경로로도 문구에 섞이면 안 된다.
		assertThat(hint).doesNotContain("1234");
	}
}
