package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link ConnectionStatus} 와 {@link AdapterExposure} 유도 고정. */
class ConnectionStatusAndAdapterExposureTest {

	// ── ConnectionStatus ────────────────────────────────────────

	@ParameterizedTest
	@EnumSource(value = ConnectionStatus.class, names = {"FAILED", "DISCONNECTED"})
	@DisplayName("FAILED·DISCONNECTED 만 재연결한다")
	void reconnectableStates(ConnectionStatus status) {
		assertThat(status.reconnectable()).isTrue();
	}

	@ParameterizedTest
	@EnumSource(value = ConnectionStatus.class, names = {"CONNECTING", "CONNECTED", "PARTIAL"})
	@DisplayName("진행 중·정상·부분 상태는 재연결하지 않는다 — 동작 중인 수집을 덮어쓰지 않는다")
	void nonReconnectableStates(ConnectionStatus status) {
		assertThat(status.reconnectable()).isFalse();
	}

	@ParameterizedTest
	@EnumSource(ConnectionStatus.class)
	@DisplayName("저장값 왕복")
	void statusRoundTrip(ConnectionStatus status) {
		assertThat(ConnectionStatus.fromStorage(status.name())).contains(status);
	}

	@ParameterizedTest
	@ValueSource(strings = {"ACTIVE", "connected", ""})
	@DisplayName("모르는 상태 문자열은 예외가 아니라 빈 Optional 이다")
	void unknownStatusIsEmpty(String stored) {
		assertThat(ConnectionStatus.fromStorage(stored)).isEmpty();
	}

	// ── AdapterExposure ─────────────────────────────────────────

	@Test
	@DisplayName("is_mock 이면 MOCK — provider 와 무관하다")
	void mockWinsOverProvider() {
		assertThat(AdapterExposure.of(true, ProviderCode.SSAFY_FINANCE)).isEqualTo(AdapterExposure.MOCK);
		assertThat(AdapterExposure.of(true, ProviderCode.MOCK)).isEqualTo(AdapterExposure.MOCK);
		// Seed 로 만든 정산 소스. FILE 이 아니라 MOCK 이라고 답해야 한다 —
		// 시연 데이터라는 사실이 "파일에서 왔다" 보다 우선한다.
		assertThat(AdapterExposure.of(true, ProviderCode.CARD_SETTLEMENT_FILE))
				.isEqualTo(AdapterExposure.MOCK);
	}

	@ParameterizedTest
	@EnumSource(value = ProviderCode.class, names = {"CARD_SETTLEMENT_FILE", "DELIVERY_SETTLEMENT_FILE"})
	@DisplayName("정산 파일 provider 는 FILE 이다 — REAL 로 표시하면 실시간 연동으로 보인다")
	void settlementProvidersAreFile(ProviderCode provider) {
		assertThat(AdapterExposure.of(false, provider)).isEqualTo(AdapterExposure.FILE);
	}

	@ParameterizedTest
	@EnumSource(value = ProviderCode.class, names = {"SSAFY_FINANCE", "TOSS_PLACE"})
	@DisplayName("실연동 provider 는 REAL 이다")
	void realProviders(ProviderCode provider) {
		assertThat(AdapterExposure.of(false, provider)).isEqualTo(AdapterExposure.REAL);
	}

	@Test
	@DisplayName("provider 를 모르면 REAL 로 둔다 — DS-01 이 여기서 500 을 내지 않는다")
	void unknownProviderDoesNotThrow() {
		assertThat(AdapterExposure.of(false, null)).isEqualTo(AdapterExposure.REAL);
	}

	@Test
	@DisplayName("adapterMode 생략은 기존 값과 일치로 본다")
	void omittedRequestedAdapterMatches() {
		assertThat(AdapterExposure.REAL.matchesRequested(null)).isTrue();
		assertThat(AdapterExposure.MOCK.matchesRequested(null)).isTrue();
	}

	@Test
	@DisplayName("adapterMode 전환 시도는 불일치다")
	void switchingAdapterDoesNotMatch() {
		assertThat(AdapterExposure.REAL.matchesRequested(AdapterExposure.MOCK)).isFalse();
		assertThat(AdapterExposure.MOCK.matchesRequested(AdapterExposure.REAL)).isFalse();
		assertThat(AdapterExposure.REAL.matchesRequested(AdapterExposure.REAL)).isTrue();
	}
}
