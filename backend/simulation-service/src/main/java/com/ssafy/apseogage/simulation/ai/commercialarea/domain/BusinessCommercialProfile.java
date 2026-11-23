package com.ssafy.apseogage.simulation.ai.commercialarea.domain;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 사업장의 상권 비교 기준 ({@code simulation.business_commercial_profile}).
 *
 * <p><b>사용자가 확인한 값만 들어간다</b> ({@code OQ-054} (1)안). 추정하지 않는 이유는
 * {@code core.business.business_type} 이 {@code CAFE}/{@code RESTAURANT}/{@code ETC}
 * 3종뿐이고 서울시 생활밀접업종은 100개라, 어느 서비스에서 값을 가져와도 자동 매핑이
 * 원리적으로 성립하지 않기 때문이다.
 *
 * <p><b>AI 는 이 값을 바꿀 수 없다.</b> 설정 경로는 Internal REST 하나이고
 * {@code ToolCode} 에 쓰기 Tool 을 등록하지 않았다. AI 가 프로필을 바꿀 수 있으면
 * 자기가 비교 대상을 고르게 된다 ({@code FR-AI-020}).
 *
 * @param businessId          권한 경계. 조회·설정 모두 이 값으로만 한다 ({@code NFR-007})
 * @param adminDongCode       기준 행정동코드
 * @param serviceIndustryCode 서울시 서비스업종코드
 * @param confirmedByUserId   이 값을 확인한 사용자
 * @param confirmedAt         확인 시각
 */
public record BusinessCommercialProfile(
		long businessId,
		String adminDongCode,
		String serviceIndustryCode,
		long confirmedByUserId,
		OffsetDateTime confirmedAt) {

	public BusinessCommercialProfile {
		if (businessId <= 0) {
			throw new IllegalArgumentException("businessId 는 양수다");
		}
		Objects.requireNonNull(adminDongCode, "adminDongCode");
		Objects.requireNonNull(serviceIndustryCode, "serviceIndustryCode");
	}
}
