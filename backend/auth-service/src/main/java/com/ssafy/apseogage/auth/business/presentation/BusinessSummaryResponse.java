package com.ssafy.apseogage.auth.business.presentation;

import com.ssafy.apseogage.auth.business.application.BusinessSummary;

/** BIZ-04 목록의 한 줄. */
public record BusinessSummaryResponse(
		String businessId,
		String name,
		String role,
		String primaryStoreId) {

	public static BusinessSummaryResponse of(BusinessSummary summary) {
		return new BusinessSummaryResponse(
				summary.businessId(),
				summary.name(),
				summary.role().name(),
				summary.primaryStoreId());
	}
}
