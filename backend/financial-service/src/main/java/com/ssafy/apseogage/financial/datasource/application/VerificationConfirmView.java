package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.domain.VerificationState;
import java.time.Instant;

/**
 * DS-08 응답.
 *
 * @param usableUntil DS-02 신규 연결 또는 DS-04 재연결에 쓸 수 있는 기한.
 *        <b>{@code expires_at} 을 다시 쓴 값</b>이지 별도 컬럼이 아니다 —
 *        검증 성공 시점에 {@code verified_at + connectionWindow} 로 갱신된다.
 *        DS-07 의 {@code expiresAt}(코드 입력 시한)과 다른 값인 것이 정상이며
 *        {@code ds.md} 의 예시(16:20 vs 16:23)도 그렇게 적혀 있다
 */
public record VerificationConfirmView(
		String verificationId,
		VerificationState status,
		String bankName,
		String accountNumberMasked,
		Instant verifiedAt,
		Instant usableUntil) {
}
