package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 분류 변경의 적용 범위 ({@code TX-02} · {@code TX-05}).
 *
 * <p><b>대상은 서버가 정한다.</b> 요청은 기준 거래 하나와 이 값뿐이고, 클라이언트가 거래
 * 목록을 보내지 않는다. 목록을 받으면 남의 매장 거래를 섞을 수 있고, 건당 소유권을
 * 확인하더라도 요청이 커질수록 누락 가능성이 커지는 구조다 (Spec §핵심 설계 1).
 */
public enum ApplyScope {

	/** 기준 거래 한 건만. */
	THIS_ONLY,

	/**
	 * 같은 매장·같은 거래처·같은 방향의 거래 전부.
	 *
	 * <p>이 범위는 {@code TX-05} 로 <b>사전 확인</b>을 거쳐야 한다. {@code FR-NORM-010} 이
	 * <i>"적용 범위를 확인하고 이후 되돌릴 수 있다"</i> 고 요구하며, 앞 문장이 사전 확인이다.
	 */
	SAME_MERCHANT;

	public boolean isBulk() {
		return this == SAME_MERCHANT;
	}
}
