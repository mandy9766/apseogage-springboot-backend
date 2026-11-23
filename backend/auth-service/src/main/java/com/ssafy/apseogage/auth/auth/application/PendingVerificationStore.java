package com.ssafy.apseogage.auth.auth.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.Optional;

/**
 * 진행 중인 본인인증 기록 (AUTH-08 → AUTH-09 → AUTH-10 사이).
 *
 * <p><b>DB 가 아닌 이유</b>는 {@code core.user_identity.identity_hash} 가
 * {@code NOT NULL} 인데 발급 단계에는 CI 가 없기 때문이다. 빈 값으로 채우면 CI 로 계정을
 * 찾는 질의가 "CI 없는 행들"을 같은 사람으로 묶는다 — 이 기능이 막아야 할 사고다.
 * 수명도 10분이라 TTL 이 맞는 자리다
 * (Spec 2026-09-11-portone-identity-verification §핵심 설계).
 *
 * <p><b>검증 결과도 여기 남는다.</b> {@code VERIFIED} 로 바뀐 기록이 AUTH-10 의 근거다 —
 * 그것이 없으면 계정 연결은 PortOne 을 다시 묻거나 클라이언트를 믿어야 하고, 후자는
 * FR-AUTH-007 이 금지한다.
 *
 * <p><b>발급·조회는 fail-closed 다.</b> 권한 캐시와 달리 여기는 캐시가 아니라 <b>유일한
 * 기록</b>이라 DB 에 정답이 없다. 예외는 {@link #rememberIdempotencyKey} 하나 — 자원은
 * 이미 만들어졌고, 이 포인터를 잃으면 재요청이 자원을 하나 더 만들 뿐이라 요청을 깨지 않는다.
 */
public interface PendingVerificationStore {

	/**
	 * 기록을 남기거나 덮어쓴다. TTL 은 {@code expiresAt} 까지다.
	 *
	 * @throws com.ssafy.apseogage.auth.common.error.BusinessException
	 *     저장하지 못하면 {@code SERVICE_UNAVAILABLE}
	 */
	void save(Pending pending);

	Optional<Pending> find(String identityVerificationId);

	/**
	 * 같은 사용자의 같은 {@code Idempotency-Key} 가 이미 발급한 식별자를 찾는다.
	 *
	 * <p>키를 사용자별로 나눈다. 전역으로 두면 남이 고른 UUID 와 겹쳤을 때 그 사람의
	 * 인증 식별자를 돌려받는다.
	 */
	Optional<String> findByIdempotencyKey(long userId, String idempotencyKey);

	/**
	 * 사용한 기록을 지운다 (AUTH-10 연결 · AUTH-12 재인증). 한 번의 본인인증은 한 번만 쓴다.
	 *
	 * <p>실패해도 던지지 않는다. 연결은 이미 끝났고, 남은 기록으로 다시 연결하려 해도
	 * 호출자에게 옮길 수단이 없어 실패한다.
	 */
	void delete(String identityVerificationId);

	/** 실패해도 던지지 않는다 — 클래스 주석 참조. TTL 은 가리키는 기록과 같다. */
	void rememberIdempotencyKey(
			long userId, String idempotencyKey, String identityVerificationId, Instant expiresAt);

	/**
	 * @param userId 발급을 요청한 내부 사용자 ID. 검증 때 호출자와 같은지 확인한다.
	 *     {@code SIGNUP} 은 아직 사용자가 없으므로 {@link #NO_USER} 다
	 * @param purpose {@code ACCOUNT_LINK} · {@code IDENTITY_CONFIRM} · {@code SIGNUP}
	 * @param status {@code READY} → 검증 성공 시 {@code VERIFIED}
	 * @param expiresAt 이 기록의 만료. 발급 후 10분, 검증 성공 시 검증 후 10분으로 갱신
	 * @param verifiedAt 인증 완료 시각. {@code READY} 면 {@code null}
	 * @param candidateUserId CI 가 같은 다른 계정의 {@code usr_} 공개 ID. 없으면 {@code null}
	 * @param ownCiConfirmed 검증된 CI 가 <b>검증 전부터</b> 이 사용자의 CI 행이었는가.
	 *     AUTH-12 재인증은 이것이 {@code true} 일 때만 인정한다 — 처음 인증하거나 다른 CI 로
	 *     인증한 경우는 "본인 확인"이 아니라 "CI 등록"이다
	 * @param ciHash {@code SIGNUP} 검증이 확인한 CI 의 <b>보호값</b>(HMAC). 다른 purpose 는
	 *     {@code null} 이다 — 그쪽은 검증 시점에 사용자가 있어 CI 행을 바로 만든다.
	 *     가입은 계정이 생기는 순간에야 행을 만들 수 있어 그때까지 여기 들고 있는다.
	 *     원문 CI 가 아니라 DB {@code identity_hash} 와 같은 값이고 수명은 10분이다.
	 *     가입 트랜잭션 안에서 PortOne 을 다시 부르지 않기 위한 선택이다 — 외부 호출을
	 *     트랜잭션에 넣으면 네트워크가 멈추는 동안 행 잠금을 쥐고 있게 된다
	 */
	record Pending(
			String identityVerificationId,
			long userId,
			String purpose,
			String status,
			Instant expiresAt,
			Instant verifiedAt,
			String candidateUserId,
			boolean ownCiConfirmed,
			String ciHash) {

		public static final String READY = "READY";
		public static final String VERIFIED = "VERIFIED";

		/** 가입 전 본인인증에는 사용자가 없다. */
		public static final long NO_USER = 0L;

		public static Pending ready(
				String identityVerificationId, long userId, String purpose, Instant expiresAt) {
			return new Pending(
					identityVerificationId, userId, purpose, READY, expiresAt,
					null, null, false, null);
		}

		/** 검증에 성공했다. 연결 절차의 유효 시간이 새로 시작된다. */
		public Pending verified(
				Instant verifiedAt, String candidateUserId, Instant linkExpiresAt,
				boolean ownCiConfirmed) {
			return new Pending(
					identityVerificationId, userId, purpose, VERIFIED,
					linkExpiresAt, verifiedAt, candidateUserId, ownCiConfirmed, ciHash);
		}

		/**
		 * 가입 전 검증에 성공했다. CI 행은 아직 만들지 않고 보호값만 들고 있는다
		 * ({@code ciHash} 참조).
		 */
		public Pending verifiedForSignup(
				Instant verifiedAt, String candidateUserId, Instant linkExpiresAt, String ciHash) {
			return new Pending(
					identityVerificationId, userId, purpose, VERIFIED,
					linkExpiresAt, verifiedAt, candidateUserId, false, ciHash);
		}

		/** 파생값이다. Redis JSON 에 {@code "verified":true} 로 함께 나가지 않게 막는다. */
		@JsonIgnore
		public boolean isVerified() {
			return VERIFIED.equals(status);
		}
	}
}
