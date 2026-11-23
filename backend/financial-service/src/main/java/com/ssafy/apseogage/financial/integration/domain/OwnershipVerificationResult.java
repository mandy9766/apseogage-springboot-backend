package com.ssafy.apseogage.financial.integration.domain;

/**
 * 1원 인증 검증 결과 (FR-DATA-024).
 *
 * <p>{@code verified == false} 는 "인증값 불일치" 이고, 만료·시도초과는
 * {@link IntegrationException} 으로 구분해 던진다. 실패 사유를 boolean 하나로 뭉개면
 * 화면이 안내 문구를 고를 수 없다 (ds.md DS-08 의 410/422/429 구분).
 */
public record OwnershipVerificationResult(boolean verified, String externalTransactionId, String accountNumberMasked) {
}
