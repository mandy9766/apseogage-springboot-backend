package com.ssafy.apseogage.financial.datasource.domain;

import com.ssafy.apseogage.financial.integration.domain.AdapterMode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;

/**
 * {@code ds.md} 가 응답에 싣는 {@code adapterMode} — {@code REAL | MOCK | FILE}.
 *
 * <h2>왜 {@link AdapterMode} 를 그대로 쓰지 않는가</h2>
 * {@link AdapterMode} 는 {@code .env} 의 {@code ADAPTER_FINANCIAL} 스위치 값이라
 * {@code REAL}·{@code MOCK} <b>둘뿐</b>이다. 공개 계약에는 {@code FILE} 이 하나 더 있다.
 * 그렇다고 {@link AdapterMode} 에 {@code FILE} 을 더하면 존재하지 않는 스위치 값이
 * 생기고, {@link AdapterExposure} 없이 가면 응답에서 정산 파일 소스를 {@code REAL} 로
 * 표시하게 된다 — 사용자에게 "실시간 연동 중" 으로 보인다.
 *
 * <p>그래서 <b>응답 전용 타입</b>을 따로 둔다. 스위치 체계는 건드리지 않는다.
 *
 * <h2>DB 에 3값을 담을 컬럼이 없다</h2>
 * {@code data_source} 에는 {@code is_mock BOOLEAN} 하나뿐이라 세 값을 담지 못한다.
 * 마이그레이션을 만들지 않기로 했으므로({@code D-1}) {@code is_mock} 과
 * {@code provider} 에서 <b>유도</b>한다.
 */
public enum AdapterExposure {

	/** 외부 제공자를 실제로 호출한다. */
	REAL,

	/** 버전 고정 Seed 픽스처. 화면이 시연 데이터임을 표시해야 한다 (FR-DATA-021). */
	MOCK,

	/** 사용자가 올린 표준 파일에서 들어온다. 제공자 실시간 연동이 아니다. */
	FILE;

	/**
	 * {@code is_mock} 과 {@code provider} 에서 유도한다.
	 *
	 * <p><b>{@code is_mock} 을 먼저 본다.</b> Seed 로 만든 정산 소스라면 {@code FILE} 이
	 * 아니라 {@code MOCK} 이라고 답해야 한다 — 시연 데이터라는 사실이 "파일에서 왔다"
	 * 보다 우선한다. 시연 데이터를 실데이터로 오인하게 만드는 쪽이 더 큰 사고다.
	 *
	 * @param mock {@code data_source.is_mock}
	 * @param provider {@code data_source.provider}. 알 수 없으면 {@code null} 을 허용한다 —
	 *        DS-01 이 500 을 내지 않아야 하므로 여기서 던지지 않고 {@link #REAL} 로 둔다
	 */
	public static AdapterExposure of(boolean mock, ProviderCode provider) {
		if (mock) {
			return MOCK;
		}
		if (provider == ProviderCode.CARD_SETTLEMENT_FILE || provider == ProviderCode.DELIVERY_SETTLEMENT_FILE) {
			return FILE;
		}
		return REAL;
	}

	/**
	 * 요청으로 들어온 {@code adapterMode} 가 지금 소스와 같은가 (DS-04 9단계).
	 *
	 * <p>다르면 {@code 409 DATA_SOURCE_NOT_RECONNECTABLE} 이다. {@code ds.md} 는
	 * "다른 값으로 전환하려면 연결 해제 후 새 DataSource 를 만든다" 로 못박는다 —
	 * 전환을 허용하면 같은 소스 안에 시연 데이터와 실데이터가 섞인다.
	 *
	 * @param requested 요청이 보낸 값. {@code null} 이면 "생략" 이고 기존 값을 쓴다
	 */
	public boolean matchesRequested(AdapterExposure requested) {
		return requested == null || requested == this;
	}
}
