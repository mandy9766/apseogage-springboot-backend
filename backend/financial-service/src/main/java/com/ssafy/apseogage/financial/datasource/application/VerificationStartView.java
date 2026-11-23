package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.domain.VerificationMethod;
import com.ssafy.apseogage.financial.datasource.domain.VerificationState;
import java.time.Instant;

/**
 * DS-07 응답.
 *
 * @param created {@code true} 면 {@code 201}, {@code false} 면 {@code 200} 이다.
 *        계약이 "동일 멱등 요청 또는 같은 범위의 유효한 {@code PENDING} 요청은 새 확인
 *        요청을 만들지 않고 기존 결과를 {@code 200} 으로 반환한다" 를 요구하는데,
 *        <b>두 경우의 본문이 같아서</b> 상태 코드만으로 갈린다. 그 갈림을 문자열이 아니라
 *        boolean 으로 들고 다녀야 컨트롤러가 판단을 다시 하지 않는다
 * @param challengeHint 사용자가 다음에 할 일만 말한다. 값 자체는 {@code challengeCode} 가 가진다
 * @param expiresAt <b>코드 입력 시한</b>이다. 검증에 성공하면 연결 완료 시한으로 다시 쓰이고
 *        DS-08 이 그것을 {@code usableUntil} 로 낸다
 * @param challengeCode 방금 보낸 1원의 적요에서 읽은 인증 코드. 새로 보낸 경우에만 채워지고,
 *        복원·멱등 재요청이거나 아직 거래내역에 뜨지 않았으면 {@code null} 이다.
 *        <b>이 값이 있으면 소유 확인은 형식이 된다</b> — S15P21A308-471
 */
public record VerificationStartView(
		String verificationId,
		VerificationState status,
		VerificationMethod verificationMethod,
		String bankName,
		String accountNumberMasked,
		String challengeHint,
		int attemptsRemaining,
		Instant expiresAt,
		Instant createdAt,
		boolean created,
		String challengeCode) {
}
