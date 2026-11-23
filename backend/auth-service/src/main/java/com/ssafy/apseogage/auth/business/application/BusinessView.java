package com.ssafy.apseogage.auth.business.application;

import com.ssafy.apseogage.auth.business.domain.Industry;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 사업장 한 건 (BIZ-01·02·03 응답).
 *
 * <p>{@code twinVersion} 은 Financial Service 의 Twin 상태를 봐야 하므로 Auth 가 채우지
 * 못한다. 계약이 {@code null}(미생성)을 허용하므로 그 연동이 들어올 때까지 비워 둔다 —
 * {@code onboardingStep}(AUTH-03)과 같은 처리다.
 *
 * <p>{@code version} 은 응답 본문이 아니라 {@code ETag} 헤더로 나간다 (BIZ-02·03).
 *
 * <p>금액은 원 단위 정수다 (FR-NORM-003).
 */
public record BusinessView(
		String businessId,
		String name,
		Industry industry,
		long minimumReserveAmount,
		LocalDate openedOn,
		Integer twinVersion,
		Instant createdAt,
		Instant updatedAt,
		long version) {
}
