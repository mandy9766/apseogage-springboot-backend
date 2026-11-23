package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.AccountIdentity;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code account_identity_hash} 생성 규칙 (BE-004) 과 소유 확인 표시명.
 *
 * <p>이 해시는 {@code DataSourceCreator.rejectDuplicateAccount} 가 "이미 연결된 계좌인가"
 * 를 판정하는 근거이고 DS-06 의 {@code connected}·DS-07 의 복원도 같은 값을 쓴다.
 * 규칙이 흔들리면 <b>정상 연결이 409 로 막히거나 중복 연결이 통과한다</b> — 둘 다 조용히
 * 일어난다.
 */
class AccountIdentityHashTest {

	private static final String BANK = "088";
	private static final String OTHER_BANK = "004";
	private static final String EXTERNAL_ID = "qA7vK2mN8pL4xR1sT6uY0wZ3bC5dE9fG";

	// ── 키 없이 만들어진다 (Q12-B) ──────────────────────────────

	@Test
	@DisplayName("ACCOUNT_TOKEN_SECRET 없이 만들어진다 — mock 환경에서도 DS-07 이 돈다")
	void needsNoSecret() {
		// AccountTokens 를 만들지 않는다. 이 메서드가 static 인 것이 곧 그 사실이다.
		assertThat(AccountIdentity.of(ProviderCode.MOCK, BANK, EXTERNAL_ID)).isNotBlank();
	}

	@Test
	@DisplayName("real 경로에서는 입력 자체가 HMAC 이라 키가 여전히 보호한다")
	void realPathStaysKeyed() {
		AccountTokens tokens = new AccountTokens("test-secret-for-account-identity");
		AccountTokens otherKey = new AccountTokens("a-different-secret");
		SecretText account = SecretText.of("0016174648358792");

		// 같은 계좌라도 키가 다르면 externalAccountId 가 다르고, 따라서 fingerprint 도 다르다.
		// 즉 fingerprint 에서 계좌번호를 되찾으려면 키가 필요하다.
		String withKey = AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK,
				tokens.tokenOf(ProviderCode.SSAFY_FINANCE, account));
		String withOtherKey = AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK,
				otherKey.tokenOf(ProviderCode.SSAFY_FINANCE, account));

		assertThat(withKey).isNotEqualTo(withOtherKey);
	}

	// ── 은행 코드를 넣는 이유 ───────────────────────────────────

	@Test
	@DisplayName("같은 계좌 토큰이라도 은행이 다르면 다른 해시다 — 남의 계좌를 중복으로 판정하지 않는다")
	void differentBankCodeYieldsDifferentHash() {
		assertThat(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK, EXTERNAL_ID))
				.isNotEqualTo(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, OTHER_BANK, EXTERNAL_ID));
	}

	@Test
	@DisplayName("같은 제공자·은행·계좌면 같은 해시다 — 재연결이 같은 계좌임을 알아본다")
	void sameInputYieldsSameHash() {
		assertThat(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK, EXTERNAL_ID))
				.isEqualTo(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK, EXTERNAL_ID));
	}

	@Test
	@DisplayName("제공자가 다르면 다른 해시다 — 시연 데이터와 실데이터가 섞이지 않는다")
	void differentProviderYieldsDifferentHash() {
		assertThat(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK, EXTERNAL_ID))
				.isNotEqualTo(AccountIdentity.of(ProviderCode.MOCK, BANK, EXTERNAL_ID));
	}

	@Test
	@DisplayName("은행 코드가 없으면 빈 값으로 정규화한다 — 없는 값을 지어내지 않는다")
	void missingBankCodeNormalizesToEmpty() {
		assertThat(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, null, EXTERNAL_ID))
				.isEqualTo(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, "  ", EXTERNAL_ID));
	}

	@Test
	@DisplayName("계좌 식별자가 비면 터진다 — 빈 값끼리 같은 해시가 되면 중복 판정이 무작위로 걸린다")
	void blankExternalAccountIdIsRejected() {
		assertThatThrownBy(() -> AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK, "  "))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("externalAccountId");
	}

	// ── 원문이 새지 않는다 ──────────────────────────────────────

	@Test
	@DisplayName("해시가 입력 토큰을 그대로 담지 않고 컬럼 길이 안에 들어간다")
	void hashIsOpaqueAndFits() {
		String hash = AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK, EXTERNAL_ID);

		assertThat(hash).doesNotContain(EXTERNAL_ID);
		// account_identity_hash VARCHAR(255)
		assertThat(hash.length()).isLessThanOrEqualTo(255);
	}

	@Test
	@DisplayName("external_account_id 와 값이 다르다 — 두 컬럼이 같은 값이면 하나가 의미를 잃는다")
	void identityHashDiffersFromAccountToken() {
		assertThat(AccountIdentity.of(ProviderCode.SSAFY_FINANCE, BANK, EXTERNAL_ID))
				.isNotEqualTo(EXTERNAL_ID);
	}

	// ── 표시명 ──────────────────────────────────────────────────

	@Test
	@DisplayName("표시명이 비어 있으면 첫 사용 시점에 터진다")
	void blankAuthTextIsRejected() {
		assertThatThrownBy(() -> OwnershipAuthText.of("  "))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("auth-text");
	}

	@Test
	@DisplayName("표시명이 20자를 넘으면 제공자가 거절하기 전에 우리가 막는다")
	void tooLongAuthTextIsRejected() {
		assertThatThrownBy(() -> OwnershipAuthText.of("가".repeat(OwnershipAuthText.MAX_LENGTH + 1)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("20자");
	}

	@Test
	@DisplayName("앞뒤 공백은 다듬는다 — .env 에서 흔히 딸려 온다")
	void authTextIsTrimmed() {
		assertThat(OwnershipAuthText.of("  앞서가게  ").value()).isEqualTo("앞서가게");
	}
}
