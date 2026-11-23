package com.ssafy.apseogage.financial.pattern.domain;

import java.util.Comparator;
import java.util.Objects;

/**
 * 반복성을 함께 판단할 거래 묶음 (FR-NORM-004).
 *
 * <p>같은 사업장·매장에서 같은 방향으로 같은 상대방에게 나간 거래는 하나의 반복으로 볼
 * 후보다. 주기는 이 묶음 안에서 <b>계산해서</b> 나오므로 묶는 단계에는 들어가지 않는다.
 * 주기까지 포함한 것이 {@link CandidateKey} 다.
 *
 * <p>{@code storeId} 는 {@code null} 일 수 있다 — 사업자 공용 고정비는 매장에 매이지
 * 않는다({@code recurring_pattern.store_id} 주석). {@code null} 과 특정 매장은 서로
 * 다른 묶음이다. 공용 임대료와 매장 임대료를 합치면 평균이 뜻을 잃는다.
 *
 * @param businessId              사업자. 권한 경계다
 * @param storeId                 매장. 사업자 공용이면 {@code null}
 * @param direction               현금 이동 방향
 * @param merchantNameNormalized  정규화된 상대방명. {@code null} 이면 묶지 않는다 —
 *                                상대방을 모르는 거래끼리 묶으면 아무 관계 없는 지출이
 *                                하나의 반복으로 보인다
 */
public record MerchantGroup(
		long businessId,
		Long storeId,
		Direction direction,
		String merchantNameNormalized) implements Comparable<MerchantGroup> {

	/**
	 * 출력 순서를 고정하는 비교자 (FR-NORM-004 — 같은 입력이면 같은 순서).
	 *
	 * <p>{@code storeId} 가 {@code null} 인 쪽을 먼저 둔다. 사업자 공용 고정비가 매장별
	 * 항목보다 위에 오는 편이 화면에서도 읽기 쉽다.
	 */
	private static final Comparator<MerchantGroup> ORDER = Comparator
			.comparingLong(MerchantGroup::businessId)
			.thenComparing(MerchantGroup::storeId, Comparator.nullsFirst(Comparator.naturalOrder()))
			.thenComparing(MerchantGroup::merchantNameNormalized)
			.thenComparing(MerchantGroup::direction);

	public MerchantGroup {
		Objects.requireNonNull(direction, "direction");
		Objects.requireNonNull(merchantNameNormalized, "merchantNameNormalized");
	}

	@Override
	public int compareTo(MerchantGroup other) {
		return ORDER.compare(this, other);
	}
}
