package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.VerificationStartView;
import java.time.OffsetDateTime;

/**
 * DS-07 응답.
 *
 * <p>{@code 201} 과 {@code 200}(복원)의 <b>본문이 같다.</b> 계약이 두 경우에 같은 구조를
 * 요구하므로 응답 타입을 나누지 않고 상태 코드만 컨트롤러가 고른다.
 *
 * <p>{@code challengeCode} 는 방금 보낸 1원의 적요에서 읽은 값이다 — SSAFY 명세가
 * "계좌거래내역조회에서 인증코드를 확인할 수 있습니다" 라고 가리키는 그 경로다.
 * 계좌 비밀번호도 API Key 도 Token 도 아니므로 NFR-008 의 대상이 아니지만,
 * <b>이 값을 우리가 채워 주면 그 입력은 소유를 증명하지 못한다</b> — S15P21A308-471.
 * 로그에 남기지 않는다.
 */
public record VerificationStartResponse(
		String verificationId,
		String status,
		String verificationMethod,
		String bankName,
		String accountNumberMasked,
		String challengeHint,
		String challengeCode,
		int attemptsRemaining,
		OffsetDateTime expiresAt,
		OffsetDateTime createdAt) {

	public static VerificationStartResponse of(VerificationStartView view) {
		return new VerificationStartResponse(
				view.verificationId(),
				view.status().name(),
				view.verificationMethod().name(),
				view.bankName(),
				view.accountNumberMasked(),
				view.challengeHint(),
				view.challengeCode(),
				view.attemptsRemaining(),
				DataSourceResponse.offset(view.expiresAt()),
				DataSourceResponse.offset(view.createdAt()));
	}
}
