package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.VerificationConfirmView;
import java.time.OffsetDateTime;

/**
 * DS-08 응답.
 *
 * <p>{@code usableUntil} 은 DS-07 의 {@code expiresAt} 과 <b>다른 값</b>이다.
 * 검증 성공 시점에 {@code verified_at + connectionWindow} 로 다시 계산된 것이며,
 * 계약 예시도 두 값을 다르게 적는다(16:20 vs 16:23). 같은 컬럼을 두 국면에서 쓴다.
 */
public record VerificationConfirmResponse(
		String verificationId,
		String status,
		String bankName,
		String accountNumberMasked,
		OffsetDateTime verifiedAt,
		OffsetDateTime usableUntil) {

	public static VerificationConfirmResponse of(VerificationConfirmView view) {
		return new VerificationConfirmResponse(
				view.verificationId(),
				view.status().name(),
				view.bankName(),
				view.accountNumberMasked(),
				DataSourceResponse.offset(view.verifiedAt()),
				DataSourceResponse.offset(view.usableUntil()));
	}
}
