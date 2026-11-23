package com.ssafy.apseogage.financial.pattern.domain;

import java.util.Comparator;
import java.util.Objects;

/**
 * 반복 후보의 동일성 키 (Spec 핵심 설계 5).
 *
 * <p>{@code (businessId, storeId, direction, merchantNameNormalized, frequency)} 다.
 *
 * <h2>왜 키가 필요한가</h2>
 * 재동기화할 때마다 같은 패턴이 새 후보로 다시 뜨면 사용자가 같은 확인을 반복한다.
 * 같은 키의 후보가 이미 있으면 <b>새로 만들지 않고 갱신</b>한다.
 *
 * <p>주기가 키에 들어가는 이유는, 같은 상대방에게 월세와 주간 발주대금이 동시에 나갈 수
 * 있기 때문이다. 둘은 서로 다른 반복이다.
 *
 * <p>금액은 키가 아니다. 금액이 바뀌어도 같은 반복이다 — 임대료가 인상되면 갱신할
 * 대상이고 새 후보가 아니다.
 *
 * @param group     묶음. 주기를 제외한 나머지 네 요소
 * @param frequency 계산된 주기
 */
public record CandidateKey(MerchantGroup group, Frequency frequency) implements Comparable<CandidateKey> {

	private static final Comparator<CandidateKey> ORDER = Comparator
			.comparing(CandidateKey::group)
			.thenComparing(CandidateKey::frequency);

	public CandidateKey {
		Objects.requireNonNull(group, "group");
		Objects.requireNonNull(frequency, "frequency");
	}

	@Override
	public int compareTo(CandidateKey other) {
		return ORDER.compare(this, other);
	}
}
