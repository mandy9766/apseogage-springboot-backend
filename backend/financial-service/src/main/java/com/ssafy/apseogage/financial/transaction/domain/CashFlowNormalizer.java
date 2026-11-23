package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 한 소스의 원본을 공통 {@code cash_flow_event} 로 바꾸는 규칙 (FR-NORM-001).
 *
 * <h2>비어 있는 소스를 채우는 방법</h2>
 * <ol>
 *   <li>이 인터페이스를 그 소스의 적재 값 타입으로 구현한다</li>
 *   <li>그 소스의 적재 경로에서 {@code CashFlowEventWriter} 에 넘긴다</li>
 * </ol>
 * 분기를 더할 곳도, 등록할 레지스트리도 없다. 어느 소스가 비어 있는지는
 * {@link SourceRecordType} 의 값 주석이 말한다.
 *
 * <p>구현은 상태를 갖지 않고 시계·난수·DB 를 읽지 않는다. 같은 입력이면 같은 출력이라
 * 픽스처로 매핑을 증명할 수 있다 (NFR-002).
 *
 * @param <P> 그 소스의 적재 값. 계좌는 {@code NormalizedTransaction} 이다
 */
public interface CashFlowNormalizer<P> {

	/** 이 변환기가 맡는 원본 종류. */
	SourceRecordType supports();

	/**
	 * 이 변환기가 따르는 매핑 규칙과 판 (BE-014).
	 *
	 * <p>{@code CashFlowEventWriter} 가 이 값을 {@code event_metadata} 에 찍는다. 변환기가
	 * 직접 넣지 않는 이유는 키 이름을 한 곳에서만 쓰기 위해서다 — JSONB 는 오타를 DB 가
	 * 막지 않는다.
	 *
	 * <p>기본 구현을 두지 않는다. 새 소스를 붙이는 사람이 자기 매핑의 판을 선언하지 않고
	 * 지나갈 수 있으면 그 이벤트만 판을 모르는 채로 쌓인다.
	 */
	NormalizationRule rule();

	/**
	 * 원본 1건을 이벤트 1건으로 바꾼다.
	 *
	 * <p>바꿀 수 없는 원본은 {@link IllegalArgumentException} 으로 거부한다. 부르는 쪽이
	 * 그 건만 실패로 세고 나머지를 이어간다 — 하나 때문에 배치가 죽지 않는다.
	 */
	NormalizedCashFlow normalize(SourceRecordRef ref, P payload);
}
