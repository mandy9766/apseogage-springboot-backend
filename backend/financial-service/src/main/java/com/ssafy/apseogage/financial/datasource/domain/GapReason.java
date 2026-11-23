package com.ssafy.apseogage.financial.datasource.domain;

/**
 * {@code ds.md} {@code collectionGaps[].reason}.
 *
 * <p>계약이 정의한 세 사유를 전부 낸다. BE-003 시점에는 {@link #NO_SOURCE_DATA} 를 판정할
 * 근거가 DB 에 없어 둘만 냈고, BE-005 가 {@code financial_account.opened_at} 을 저장하면서
 * (V20) 그 사유가 열렸다 (open-issues OI-029 종결).
 *
 * <h2>{@code NO_SOURCE_DATA} 는 소스마다 늦게 나타난다</h2>
 * V20 이전에 만들어진 계좌 행은 {@code opened_at} 이 {@code NULL} 이고 backfill 하지 않는다.
 * 그 소스를 한 번 더 수집해야 값이 채워지고({@code recordOpenedAt}), 그 전까지는 BE-003
 * 시절과 같은 gap 이 나온다. <b>개설일을 모르는 동안 {@link #PROVIDER_LIMIT} 로 두는 것은
 * 틀린 값이 아니라 덜 정확한 값이다</b> — 확보하지 못한 구간이라는 사실은 참이고, 이유를
 * 아직 특정하지 못한 것이다.
 */
public enum GapReason {

	/**
	 * 제공자가 그 기간을 주지 않는다.
	 *
	 * <p>유도: {@code [하한, collection_start_at)} — 여기서 하한은 요청 하한(36개월 전)이거나,
	 * 개설일을 아는 계좌면 개설일이다. 계좌가 있던 기간인데 자료가 오지 않은 구간만 이 사유다.
	 */
	PROVIDER_LIMIT,

	/**
	 * 조회가 실패해 비었다.
	 *
	 * <p>유도: 실패한 {@code sync_job} 의 {@code range_start_at ~ range_end_at}.
	 *
	 * <p><b>거래가 없는 날과 구분한다</b> (연결 기준 §1). 정상 무거래를 실패로 보고하면
	 * 사용자가 있지도 않은 문제를 고치려 든다.
	 */
	CONNECTION_FAILED,

	/**
	 * 계좌가 아직 없던 기간이다 (BE-005 · V20).
	 *
	 * <p>유도: {@code [요청 하한, financial_account.opened_at)}.
	 *
	 * <p><b>{@link #PROVIDER_LIMIT} 와 나누는 이유는 사용자가 할 일이 다르기 때문이다.</b>
	 * 제공자 미제공은 다른 경로를 찾거나 파일로 보완할 여지가 있고, 계좌 개설 전 구간은
	 * 아무도 할 수 있는 것이 없다. 둘을 한 사유로 묶으면 화면이 고칠 것 없는 기간을 두고
	 * 연결을 의심하게 만든다.
	 *
	 * <p>개설일을 모르면 이 사유를 내지 않는다. 없는 근거로 사유를 붙이지 않는다.
	 */
	NO_SOURCE_DATA
}
