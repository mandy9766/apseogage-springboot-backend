package com.ssafy.apseogage.auth.business.presentation;

import com.ssafy.apseogage.auth.business.application.BusinessView;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 사업장 한 건 응답 (BIZ-01·02·03).
 *
 * <p>{@code version} 이 본문에 없다. 낙관적 락 값은 {@code ETag} 헤더로 나간다 —
 * 클라이언트는 그것을 그대로 {@code If-Match} 에 넣는다 (공통규약 §8.2).
 */
public record BusinessResponse(
		String businessId,
		String name,
		String industry,
		long minimumReserveAmount,
		LocalDate openedOn,
		Integer twinVersion,
		Instant createdAt) {

	public static BusinessResponse of(BusinessView view) {
		return new BusinessResponse(
				view.businessId(),
				view.name(),
				view.industry().name(),
				view.minimumReserveAmount(),
				view.openedOn(),
				view.twinVersion(),
				view.createdAt());
	}
}
