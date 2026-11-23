package com.ssafy.apseogage.financial.pattern.domain;

/**
 * 반복 주기 (FR-NORM-004, FR-NORM-005).
 *
 * <p>{@code recurring_pattern.frequency} 의 값이다.
 *
 * <p><b>{@code DAILY} 를 두지 않는다.</b> 컬럼 주석은 {@code DAILY} 를 허용하지만 탐지는
 * 만들지 않는다 (Spec 구현 범위 1 — 주기는 세 가지다). 매일 나가는 유출은 영업일 기준과
 * 구분되지 않고, 구분하려면 휴업일 정보가 필요한데 그것은 이 작업 범위가 아니다.
 * 나중에 필요해지면 값을 추가한다.
 */
public enum Frequency {

	/** 월 1회. 발생일이 월 중 특정 일자에 몰린다. */
	MONTHLY,

	/** 주 1회. */
	WEEKLY,

	/** 영업일마다. 주말·공휴일을 건너뛰므로 간격이 1~3일로 흔들린다. */
	BUSINESS_DAY
}
