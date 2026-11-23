package com.ssafy.apseogage.financial.datasource.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * {@link VerificationDecision} 의 입력 — DS-08 판정에 필요한 것 전부.
 *
 * <p>엔티티를 그대로 넘기지 않는다. 판정에 쓰는 값이 무엇인지가 타입에 드러나야
 * "이 조건을 빠뜨렸다" 를 리뷰에서 볼 수 있고, 도메인 테스트가 DB 없이 돈다.
 * {@code ReconnectContext} 와 같은 이유·같은 형태다.
 *
 * <p><b>{@code now} 를 인자로 받는다.</b> 도메인이 시계를 읽으면 어제 통과한 테스트가
 * 오늘 깨지고, 만료 경계(정확히 {@code expiresAt} 인 순간)를 테스트할 수 없다.
 *
 * @param verificationVisible {@code (businessId, userId, publicId)} 로 찾은 행이 있는가.
 *        없으면 <b>타 사업장·타 사용자 것일 때도 같은 답</b>이다 (규약 §2)
 * @param state 현재 상태
 * @param expiresAt 국면에 따라 "코드 입력 시한"(PENDING) 또는 "연결 완료 시한"(VERIFIED).
 *        두 뜻을 한 컬럼이 겸하는 이유는 {@link VerificationPolicy} 참조
 * @param attemptCount 이 검증행에서 지금까지 실패한 시도 수
 * @param maxAttempts 이 검증행의 상한. 행마다 저장한다 — 정책이 바뀌어도 진행 중이던
 *        검증의 약속(응답에 이미 내보낸 {@code attemptsRemaining})이 바뀌지 않는다
 * @param quota 사업장 단위 카운터 스냅샷
 * @param policy 만료·상한 정책
 * @param now 판정 기준 시각
 */
public record VerificationContext(
		boolean verificationVisible,
		VerificationState state,
		Instant expiresAt,
		int attemptCount,
		int maxAttempts,
		AttemptQuota quota,
		VerificationPolicy policy,
		Instant now) {

	public VerificationContext {
		Objects.requireNonNull(quota, "quota");
		Objects.requireNonNull(policy, "policy");
		Objects.requireNonNull(now, "now");
		if (verificationVisible) {
			// 행이 있다고 했으면 상태·만료는 반드시 있다. null 이면 매핑이 빠진 것이고,
			// 그대로 두면 판정이 NullPointerException 으로 500 이 된다.
			Objects.requireNonNull(state, "state");
			Objects.requireNonNull(expiresAt, "expiresAt");
		}
	}

	/** 만료 경계는 <b>포함하지 않는다</b> — {@code now == expiresAt} 이면 이미 만료다. */
	boolean expired() {
		return !now.isBefore(expiresAt);
	}

	boolean attemptsExhausted() {
		return attemptCount >= maxAttempts;
	}
}
