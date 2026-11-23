package com.ssafy.apseogage.auth.business.domain;

/**
 * 업종 (FR-AUTH-004 · BIZ-01 계약의 {@code industry}).
 *
 * <p>DB 컬럼 이름은 {@code business_type} 이다. 계약이 쓰는 이름과 달라 여기서 맞춘다.
 *
 * <p>V1 마이그레이션의 컬럼 주석은 {@code CAFE / RESTAURANT / ETC} 로 적혀 있으나
 * 공개 계약(BIZ-01·02·03)이 다섯 값을 정하고 있어 계약을 따른다. 주석은 값의 정본이 아니다.
 */
public enum Industry {
	CAFE,
	RESTAURANT,
	BAKERY,
	BAR,
	OTHER
}
