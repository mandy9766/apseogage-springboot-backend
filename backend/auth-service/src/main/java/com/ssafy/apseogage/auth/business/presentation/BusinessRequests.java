package com.ssafy.apseogage.auth.business.presentation;

import java.time.LocalDate;

/**
 * 사업장 API 의 요청 본문 (BIZ-01·03).
 *
 * <p>{@code AuthRequests} 와 같은 이유로 한 파일에 모은다. 검증은 Domain 과
 * {@code BusinessService} 가 한다 — Bean Validation 으로 막으면 오류 상세가 계약과
 * 달라지고 규칙이 두 곳에 생긴다.
 *
 * <p>금액을 {@code Long} 으로 받는다. {@code long} 이면 누락과 0원을 구분할 수 없고,
 * 계약은 누락을 {@code VALIDATION_ERROR} 로 0원을 정상으로 본다.
 */
public final class BusinessRequests {

	private BusinessRequests() {
	}

	/** BIZ-01 사업장 생성. */
	public record Create(
			String name,
			String industry,
			Long minimumReserveAmount,
			LocalDate openedOn) {
	}

	/** BIZ-03 사업장 정보 수정. 셋 중 최소 하나가 있어야 한다. */
	public record Update(
			String name,
			String industry,
			Long minimumReserveAmount) {
	}
}
