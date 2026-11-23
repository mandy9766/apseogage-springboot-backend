package com.ssafy.apseogage.financial.twin.domain;

/**
 * Twin 하나가 덮는 범위 (BE-018 · OI-040).
 *
 * <p>매장이 있으면 매장당 하나이고, 없으면 사업장당 하나다. V12 의 부분 유니크 둘이
 * 그것을 지킨다 — {@code store_id IS NOT NULL} 이면 {@code (store_id)},
 * {@code store_id IS NULL} 이면 {@code (business_id)}.
 *
 * <p>{@code storeId} 가 {@code null} 인 것은 "아직 모른다" 가 아니라 <b>사업자 공용</b>
 * 이라는 뜻이다. {@code financial_account}·{@code data_source}·{@code cash_flow_event} 가
 * 같은 규칙으로 {@code store_id} 를 비운다.
 *
 * @param businessId 격리 기준. 모든 조회·적재의 WHERE 에 들어간다 (NFR-007)
 * @param storeId    매장 귀속이면 그 매장, 사업자 공용이면 {@code null}
 */
public record TwinScope(long businessId, Long storeId) {

	public TwinScope {
		if (businessId <= 0L) {
			throw new IllegalArgumentException("businessId 가 없다: " + businessId);
		}
		if (storeId != null && storeId <= 0L) {
			// null 은 공용이라는 뜻이지만 0 이나 음수는 잘못 넘어온 값이다. 둘을 구분한다.
			throw new IllegalArgumentException("storeId 가 잘못됐다: " + storeId);
		}
	}

	/** 사업자 공용 Twin. 매장을 만들지 않고 계좌만 연결한 사업장이 여기 온다. */
	public static TwinScope shared(long businessId) {
		return new TwinScope(businessId, null);
	}

	public boolean isShared() {
		return storeId == null;
	}
}
