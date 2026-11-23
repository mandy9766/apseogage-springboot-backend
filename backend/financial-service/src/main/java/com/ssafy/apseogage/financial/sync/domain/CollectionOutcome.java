package com.ssafy.apseogage.financial.sync.domain;

/**
 * 한 소스의 수집이 어떻게 끝났는가 — {@code data_source} 반영 경로를 고르는 값.
 *
 * <p>이 판정을 워커 안에 {@code if} 로 두지 않고 도메인으로 뺀 이유는 <b>DB 없이 검증하기
 * 위해서</b>다. "계좌 둘 중 하나만 실패하면 어떻게 되는가" 같은 질문은 조합이 많은데,
 * 그걸 확인하려고 매번 제공자와 DB 를 띄울 수는 없다.
 */
public enum CollectionOutcome {

	/**
	 * 전 슬라이스가 성공했고 전부 완전하다.
	 *
	 * <p>{@code recordCompleteCollection} — 수집 지점을 전진시킨다.
	 */
	COMPLETE,

	/**
	 * 일부만 확보했다. 슬라이스가 잘렸거나({@code TransactionSlice.partial}),
	 * 계좌 일부가 실패했거나, 둘 다다.
	 *
	 * <p>{@code recordPartialCollection} — <b>수집 지점을 전진시키지 않는다</b> (OI-024).
	 * Job 자체는 {@link SyncJobStatus#SUCCEEDED} 다 — 할 수 있는 일은 끝냈다.
	 *
	 * <p>일부 실패를 {@link #FAILED} 로 올리지 않는 이유는 DS-01 의
	 * {@code collectionGaps[CONNECTION_FAILED]} 가 실패 Job 의 구간 <b>전체</b>에서
	 * 유도되기 때문이다 — 성공한 계좌가 덮은 구간까지 "실패 구간" 으로 칠해진다.
	 */
	PARTIAL,

	/**
	 * 아무것도 확보하지 못했다. 전 슬라이스가 실패했다.
	 *
	 * <p>{@code recordFailedCollection} + Job {@link SyncJobStatus#FAILED}.
	 * 이때는 구간 전체가 gap 이 되는 것이 사실과 맞다.
	 */
	FAILED,

	/**
	 * 수집할 계좌가 없었다. <b>물어본 구간이 하나도 없다.</b>
	 *
	 * <p>{@code recordEmptyCollection} — 연결 상태와 마지막 성공 시각만 남기고
	 * <b>수집 지점을 전진시키지 않는다.</b> Job 자체는 {@link SyncJobStatus#SUCCEEDED} 다 —
	 * 제공자에게 물었고 정상적으로 "없다" 는 답을 받았다.
	 *
	 * <h2>{@link #COMPLETE} 로 두면 안 되는 이유</h2>
	 * 처음에는 "슬라이스가 없으면 완전" 으로 뒀는데, 그러면 {@code recordCompleteCollection}
	 * 이 돌아 <b>36개월 구간이 통째로 전진한다.</b> 한 번도 물어본 적 없는 기간을 확보했다고
	 * 기록하는 것이고, DS-01 이 "36개월 전부 확보, 거래 0건, 부족 기간 없음" 으로 읽는다.
	 * 없는 것을 확보로 바꾸지 않는다 (BR-045).
	 *
	 * <h2>"못 받았다" 와 구분된다</h2>
	 * 계좌 목록 조회가 실패하면 {@code IntegrationException} 이 나고 그건 {@link #FAILED} 다.
	 * 이 값은 <b>목록을 정상으로 받았는데 비어 있던</b> 경우다.
	 */
	NOTHING_COLLECTED
}
