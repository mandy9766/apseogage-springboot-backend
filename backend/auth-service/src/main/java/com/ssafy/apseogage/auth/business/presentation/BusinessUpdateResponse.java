package com.ssafy.apseogage.auth.business.presentation;

import com.ssafy.apseogage.auth.business.application.BusinessView;
import java.time.Instant;

/**
 * BIZ-03 수정 응답.
 *
 * <p>{@link BusinessResponse} 를 재사용하지 않는다. 계약이 다른 필드를 요구한다 —
 * 이쪽은 {@code appliedFrom}·{@code updatedAt} 이 필수이고 {@code openedOn}·
 * {@code twinVersion}·{@code createdAt} 은 없다.
 *
 * <p>{@code appliedFrom} 이 이 응답의 핵심이다. 최소 유지 희망 잔액을 바꿔도
 * <b>진행 중인 계산에는 반영되지 않고 다음 Simulation 부터 적용된다</b> (FR-AUTH-006).
 * 이 값이 없으면 사용자가 방금 바꾼 금액이 지금 화면의 결과에도 반영됐다고 오해한다.
 */
public record BusinessUpdateResponse(
		String businessId,
		String name,
		String industry,
		long minimumReserveAmount,
		String appliedFrom,
		Instant updatedAt) {

	/**
	 * 계약이 정한 유일한 값이다 (BIZ-03 §2).
	 *
	 * <p>Enum 으로 두지 않는다 — 값이 하나뿐이고 분기가 없다. 값이 늘면 그때 만든다.
	 */
	private static final String NEXT_SIMULATION = "NEXT_SIMULATION";

	public static BusinessUpdateResponse of(BusinessView view) {
		return new BusinessUpdateResponse(
				view.businessId(),
				view.name(),
				view.industry().name(),
				view.minimumReserveAmount(),
				NEXT_SIMULATION,
				view.updatedAt());
	}
}
