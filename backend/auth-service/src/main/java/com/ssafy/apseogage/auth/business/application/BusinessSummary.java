package com.ssafy.apseogage.auth.business.application;

import com.ssafy.apseogage.auth.business.domain.MemberRole;

/**
 * BIZ-04 목록의 한 줄.
 *
 * @param primaryStoreId 대표 매장. 미등록이면 {@code null}
 */
public record BusinessSummary(
		String businessId,
		String name,
		MemberRole role,
		String primaryStoreId) {
}
