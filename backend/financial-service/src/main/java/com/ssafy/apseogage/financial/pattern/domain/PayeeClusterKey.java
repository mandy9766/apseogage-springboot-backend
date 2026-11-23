package com.ssafy.apseogage.financial.pattern.domain;

import java.util.Comparator;
import java.util.Objects;

/**
 * 여러 수취인에게 같은 날 나가는 묶음의 키 (FR-NORM-007).
 *
 * <p>{@link CandidateKey} 와 다르다. 저쪽은 <b>상대방 하나</b>를 가리키고, 이쪽은
 * <b>같은 날짜 구조를 공유하는 여러 상대방</b>을 가리킨다. 급여는 사람마다 계좌가
 * 다르므로 상대방으로 묶으면 6 명이 6 개의 후보가 된다.
 *
 * <p>{@code merchantNameNormalized} 가 키에 없는 것이 요점이다.
 *
 * @param businessId         사업자
 * @param storeId            매장. 사업자 공용이면 {@code null}
 * @param frequency          주기. 현재는 {@link Frequency#MONTHLY} 만 묶는다
 * @param expectedDayOfMonth 월 중 일자. <b>정확히 같은 날만</b> 묶는다
 */
public record PayeeClusterKey(
		long businessId,
		Long storeId,
		Frequency frequency,
		int expectedDayOfMonth) implements Comparable<PayeeClusterKey> {

	private static final Comparator<PayeeClusterKey> ORDER = Comparator
			.comparingLong(PayeeClusterKey::businessId)
			.thenComparing(PayeeClusterKey::storeId, Comparator.nullsFirst(Comparator.naturalOrder()))
			.thenComparing(PayeeClusterKey::frequency)
			.thenComparingInt(PayeeClusterKey::expectedDayOfMonth);

	public PayeeClusterKey {
		Objects.requireNonNull(frequency, "frequency");
	}

	@Override
	public int compareTo(PayeeClusterKey other) {
		return ORDER.compare(this, other);
	}
}
