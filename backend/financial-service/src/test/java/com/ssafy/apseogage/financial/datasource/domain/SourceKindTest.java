package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link SourceKind} 판정 고정.
 *
 * <p>POS·정산이 {@code false} 라는 것을 굳이 테스트하는 이유 — <b>지금은 그 경로로
 * 소스를 만들 수 없다.</b> BE-007·BE-008 이 붙어 행이 생겼을 때 이 판정이 살아 있어야
 * 하는데, 그때 이 코드를 읽는 사람은 "POS 소스가 없으니 이 분기는 죽은 코드" 로
 * 오해하기 쉽다. 테스트가 그것이 의도된 계약임을 남긴다.
 */
class SourceKindTest {

	@ParameterizedTest
	@EnumSource(value = SourceKind.class, names = {"BANK_ACCOUNT", "LOAN"})
	@DisplayName("계좌·대출만 DS-02 로 연결한다")
	void onlyAccountAndLoanConnectViaDs02(SourceKind kind) {
		assertThat(kind.connectableViaDs02()).isTrue();
	}

	@ParameterizedTest
	@EnumSource(value = SourceKind.class, names = {"POS", "CARD_SETTLEMENT", "DELIVERY_SETTLEMENT"})
	@DisplayName("POS·정산은 DS-02 로 연결하지 않는다 — 행이 생겨도 이 판정은 유지된다")
	void posAndSettlementRejectDs02(SourceKind kind) {
		assertThat(kind.connectableViaDs02()).isFalse();
	}

	@ParameterizedTest
	@EnumSource(value = SourceKind.class, names = {"BANK_ACCOUNT", "LOAN"})
	@DisplayName("계좌·대출만 DS-04 로 재연결한다")
	void onlyAccountAndLoanReconnectViaDs04(SourceKind kind) {
		assertThat(kind.reconnectableViaDs04()).isTrue();
	}

	@ParameterizedTest
	@EnumSource(value = SourceKind.class, names = {"POS", "CARD_SETTLEMENT", "DELIVERY_SETTLEMENT"})
	@DisplayName("POS·정산은 DS-04 로 재연결하지 않는다 — 행이 생겨도 이 판정은 유지된다")
	void posAndSettlementRejectDs04(SourceKind kind) {
		assertThat(kind.reconnectableViaDs04()).isFalse();
	}

	@Test
	@DisplayName("POS 만 별도 확인 흐름을 요구한다 — 정산과 거절 사유가 다르다")
	void onlyPosRequiresConfirmation() {
		assertThat(SourceKind.POS.requiresPosConfirmation()).isTrue();
		assertThat(SourceKind.CARD_SETTLEMENT.requiresPosConfirmation()).isFalse();
		assertThat(SourceKind.DELIVERY_SETTLEMENT.requiresPosConfirmation()).isFalse();
		assertThat(SourceKind.BANK_ACCOUNT.requiresPosConfirmation()).isFalse();
		assertThat(SourceKind.LOAN.requiresPosConfirmation()).isFalse();
	}

	@Test
	@DisplayName("계좌만 소유 확인을, 대출만 인가 코드를 요구한다")
	void credentialRequirementsDoNotOverlap() {
		assertThat(SourceKind.BANK_ACCOUNT.requiresOwnershipVerification()).isTrue();
		assertThat(SourceKind.BANK_ACCOUNT.requiresAuthorizationCode()).isFalse();

		assertThat(SourceKind.LOAN.requiresAuthorizationCode()).isTrue();
		assertThat(SourceKind.LOAN.requiresOwnershipVerification()).isFalse();
	}

	@ParameterizedTest
	@EnumSource(SourceKind.class)
	@DisplayName("모든 유형이 비지 않은 한국어 라벨을 갖는다 — displayName fallback 이 여기 의존한다")
	void everyKindHasLabel(SourceKind kind) {
		assertThat(kind.label()).isNotBlank();
	}

	@ParameterizedTest
	@EnumSource(SourceKind.class)
	@DisplayName("저장값 왕복")
	void roundTrip(SourceKind kind) {
		assertThat(SourceKind.fromStorage(kind.name())).contains(kind);
	}

	@ParameterizedTest
	@ValueSource(strings = {"MANUAL", "UNKNOWN_FUTURE_TYPE", "bank_account", " "})
	@DisplayName("계약 밖 값은 예외가 아니라 빈 Optional 이다 — DS-01 이 500 을 내면 안 된다")
	void unknownStorageValueIsEmpty(String stored) {
		assertThat(SourceKind.fromStorage(stored)).isEmpty();
	}

	@Test
	@DisplayName("null 저장값도 빈 Optional 이다")
	void nullStorageValueIsEmpty() {
		assertThat(SourceKind.fromStorage(null)).isEqualTo(Optional.empty());
	}
}
