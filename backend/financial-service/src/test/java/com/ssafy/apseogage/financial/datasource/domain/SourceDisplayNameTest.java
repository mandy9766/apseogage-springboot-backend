package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * {@link SourceDisplayName} 유도 고정 — 네 유형 각각 + fallback.
 *
 * <p>{@code displayName} 은 계약상 <b>필수(O)</b> 인데 저장할 컬럼이 없다. 유도가
 * 조용히 빈 문자열을 내면 화면에 이름 없는 줄이 생기므로, 모든 유형에서 fallback 이
 * 실제로 동작하는지 확인한다.
 */
class SourceDisplayNameTest {

	// ── BANK_ACCOUNT ────────────────────────────────────────────

	@Test
	@DisplayName("계좌 — 별칭이 있으면 별칭이 이긴다")
	void bankAccountPrefersAlias() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.BANK_ACCOUNT,
				SourceNaming.ofBankAccount("주거래 통장", "신한은행"));

		assertThat(name.value()).isEqualTo("주거래 통장");
	}

	@Test
	@DisplayName("계좌 — 별칭이 없으면 은행명 + 유형 라벨")
	void bankAccountFallsBackToBankName() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.BANK_ACCOUNT,
				SourceNaming.ofBankAccount(null, "신한은행"));

		assertThat(name.value()).isEqualTo("신한은행 사업용 계좌");
	}

	@Test
	@DisplayName("계좌 — 별칭이 공백뿐이면 없는 것으로 본다")
	void bankAccountTreatsBlankAliasAsAbsent() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.BANK_ACCOUNT,
				SourceNaming.ofBankAccount("   ", "신한은행"));

		assertThat(name.value()).isEqualTo("신한은행 사업용 계좌");
	}

	@Test
	@DisplayName("계좌 — 앞뒤 공백은 다듬는다")
	void bankAccountStripsWhitespace() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.BANK_ACCOUNT,
				SourceNaming.ofBankAccount("  주거래 통장  ", null));

		assertThat(name.value()).isEqualTo("주거래 통장");
	}

	// ── LOAN ────────────────────────────────────────────────────

	@Test
	@DisplayName("대출 — 상품명을 쓴다")
	void loanUsesProductName() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.LOAN, SourceNaming.ofLoan("소상공인 운전자금 대출"));

		assertThat(name.value()).isEqualTo("소상공인 운전자금 대출");
	}

	// ── POS ─────────────────────────────────────────────────────

	@Test
	@DisplayName("POS — 제공자가 알려준 가맹점명을 쓴다")
	void posUsesMerchantName() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.POS, SourceNaming.ofMerchant("Toss Place"));

		assertThat(name.value()).isEqualTo("Toss Place");
	}

	// ── 정산 ─────────────────────────────────────────────────────

	@Test
	@DisplayName("카드 정산 — 가맹점명이 있으면 쓴다")
	void cardSettlementUsesMerchantName() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.CARD_SETTLEMENT, SourceNaming.ofMerchant("앞서가게 1호점"));

		assertThat(name.value()).isEqualTo("앞서가게 1호점");
	}

	@Test
	@DisplayName("배달 정산 — 가맹점명이 없으면 유형 라벨")
	void deliverySettlementFallsBackToLabel() {
		SourceDisplayName name = SourceDisplayName.of(SourceKind.DELIVERY_SETTLEMENT, SourceNaming.empty());

		assertThat(name.value()).isEqualTo("배달 정산");
	}

	// ── fallback ────────────────────────────────────────────────

	@ParameterizedTest
	@EnumSource(SourceKind.class)
	@DisplayName("유도할 값이 하나도 없어도 모든 유형이 비지 않은 이름을 낸다")
	void fallbackNeverBlank(SourceKind kind) {
		SourceDisplayName name = SourceDisplayName.of(kind, SourceNaming.empty());

		assertThat(name.value()).isNotBlank().isEqualTo(kind.label());
	}

	@ParameterizedTest
	@EnumSource(SourceKind.class)
	@DisplayName("fallback 에 내부 용어를 쓰지 않는다 — provider 코드·source_type 원문 금지")
	void fallbackHasNoInternalTerms(SourceKind kind) {
		String value = SourceDisplayName.of(kind, SourceNaming.empty()).value();

		// enum 이름을 그대로 쓰지 않는지는 밑줄로 본다. BANK_ACCOUNT·CARD_SETTLEMENT 같은
		// 값이 새어 나가면 여기서 걸린다.
		//
		// "POS" 만 예외다 — enum 이름과 라벨이 같지만 그것은 이름이 새어 나간 것이 아니라
		// 사용자가 화면에서 실제로 쓰는 낱말이다. 억지로 다른 말로 바꾸면 오히려 낯설어진다.
		assertThat(value)
				.doesNotContain("_")
				.doesNotContain("SSAFY")
				.doesNotContain("MOCK");
	}

	@Test
	@DisplayName("빈 문자열로는 만들 수 없다 — fallback 이 동작하지 않았다는 뜻이다")
	void blankValueIsRejected() {
		assertThatThrownBy(() -> new SourceDisplayName("  "))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("fallback");
	}
}
