package com.ssafy.apseogage.financial.integration.domain;

/**
 * 1원 인증 시작 결과 (FR-DATA-024).
 *
 * <p>인증코드 자체는 여기 없다. 코드는 사용자가 자기 거래내역에서 읽어 입력하는 값이고,
 * 우리 서버가 알면 소유 확인의 의미가 사라진다.
 *
 * @param authText 거래내역에 찍히는 기업명. 사용자에게 "이 이름으로 1원이 갑니다" 라고 안내한다
 */
public record OwnershipVerification(String externalTransactionId, String accountNumberMasked, String authText) {
}
