package com.ssafy.apseogage.financial.datasource.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * 소유 확인의 만료·시도 제한 정책 (OI-017).
 *
 * <h2>제공자가 막아 주지 않는다</h2>
 * 2026-09-09 실호출에서 <b>틀린 인증코드를 6회 연속 보냈는데 6회 모두 통과했고 계좌가
 * 잠기지 않았다</b> ({@code samples/ssafy-poc-findings.md} §4). 인증코드는 4자리 숫자 =
 * 경우의 수 10,000개다. 우리가 막지 않으면 남의 계좌를 연결하는 데 필요한 것은 반복
 * 호출뿐이고, 시도마다 피해자 거래내역에 1원 입금이 쌓인다.
 *
 * <h2>{@code expires_at} 은 두 번 쓰인다 — 한 칸이 두 시한을 겸한다</h2>
 * DDL 의 {@code account_verification_consumption_ck} 가 {@code used_at < expires_at} 을
 * 요구하므로 {@code expires_at} 은 "코드 입력 시한" 이 아니라 <b>"연결 완료까지의 시한"</b>
 * 이다. 그런데 {@code ds.md} 는 두 값을 서로 다르게 쓴다 —
 * DS-07 {@code expiresAt}=16:20(요청 16:10+10분), DS-08 {@code usableUntil}=16:23(검증
 * 16:13+10분).
 *
 * <p>그래서 <b>같은 컬럼을 두 국면에서 다시 쓴다.</b> 마이그레이션 없이 계약의 두 값을
 * 모두 만족시킨다.
 * <pre>
 *   DS-07 (PENDING)   expires_at = requested_at + codeEntryWindow   → expiresAt
 *   DS-08 (VERIFIED)  expires_at = verified_at  + connectionWindow  → usableUntil
 * </pre>
 * 총 노출 시간은 두 창의 합이지만 <b>탐색 가능한 창은 앞의 것뿐</b>이다. 뒤 창에서는
 * 인증이 이미 끝나 있어 시도할 대상이 없다.
 *
 * <h2>값은 설정으로 뺀다</h2>
 * 아래 {@link #defaults()} 는 2026-09-11 승인값이며 <b>보안 관점 최종 확인은 MR 리뷰에서
 * 받는다.</b> 리뷰에서 바뀔 수 있으므로 호출부에 상수를 박지 않는다.
 *
 * @param codeEntryWindow 코드 입력 시한. 사용자가 은행 앱에서 거래내역을 확인하는 시간
 * @param connectionWindow 검증 성공 후 DS-02 연결까지의 시한
 * @param maxAttemptsPerVerification 검증행 하나당 시도 상한. {@code max_attempts} 로 저장한다
 * @param maxFailedAttemptsPerBusiness 사업장 단위 실패 시도 상한. <b>계좌를 바꿔가며
 *        시도하는 경로를 막는 유일한 장치다</b> — {@code attempt_count} 는 행 단위라 못 센다
 * @param maxStartsPerBusiness 사업장 단위 DS-07 시작 상한. 시작 자체가 1원 입금을 만든다
 * @param businessWindow 위 두 사업장 상한을 세는 창
 */
public record VerificationPolicy(
		Duration codeEntryWindow,
		Duration connectionWindow,
		int maxAttemptsPerVerification,
		int maxFailedAttemptsPerBusiness,
		int maxStartsPerBusiness,
		Duration businessWindow) {

	public VerificationPolicy {
		requirePositive(codeEntryWindow, "codeEntryWindow");
		requirePositive(connectionWindow, "connectionWindow");
		requirePositive(businessWindow, "businessWindow");
		// max_attempts > 0 은 DDL 제약이기도 하다 (account_verification_attempts_ck).
		requirePositive(maxAttemptsPerVerification, "maxAttemptsPerVerification");
		requirePositive(maxFailedAttemptsPerBusiness, "maxFailedAttemptsPerBusiness");
		requirePositive(maxStartsPerBusiness, "maxStartsPerBusiness");

		if (maxFailedAttemptsPerBusiness < maxAttemptsPerVerification) {
			// 사업장 상한이 계좌 상한보다 낮으면 계좌 하나의 정상 오타 재시도가
			// 사업장 전체를 잠근다. 설정 실수를 값으로 만드는 시점에 잡는다.
			throw new IllegalArgumentException(
					"사업장 상한(%d)이 계좌당 상한(%d)보다 낮다 — 계좌 하나를 다 쓰기도 전에 사업장이 잠긴다"
							.formatted(maxFailedAttemptsPerBusiness, maxAttemptsPerVerification));
		}
	}

	/**
	 * 2026-09-11 승인값 (OI-017).
	 *
	 * <ul>
	 *   <li><b>10분 / 10분</b> — 은행 앱 로그인·거래내역 확인에 필요한 시간. 연결 완료까지
	 *       한 창에 몰면 빠듯해서 둘로 나눴다</li>
	 *   <li><b>계좌당 5회</b> — 10,000분의 5. 오타 여유는 주되 탐색은 막는다</li>
	 *   <li><b>사업장당 실패 20회 / 1시간</b> — 계좌 4개를 각각 5회까지. 정상 사용자가 넘길
	 *       수 없고, 계좌를 바꿔가며 시도하는 경로는 막힌다</li>
	 *   <li><b>사업장당 시작 10회 / 1시간</b> — 시작은 실제 1원 입금을 만든다</li>
	 *   <li><b>잠금 해제는 창 경과</b> — "재발급으로만" 은 사업장 단위에서 성립하지 않는다.
	 *       재발급도 같은 사업장 카운터를 쓰기 때문이다. 대신 창을 1시간으로 길게 잡아
	 *       느린 탐색의 이득을 없앤다</li>
	 * </ul>
	 */
	public static VerificationPolicy defaults() {
		return new VerificationPolicy(
				Duration.ofMinutes(10),
				Duration.ofMinutes(10),
				5,
				20,
				10,
				Duration.ofHours(1));
	}

	/**
	 * DS-07 이 저장할 {@code expires_at}.
	 *
	 * <p>{@code account_verification_expiry_ck (expires_at > requested_at)} 를 만족한다 —
	 * 창이 양수임을 생성자가 보장한다.
	 */
	public Instant codeEntryDeadline(Instant requestedAt) {
		return Objects.requireNonNull(requestedAt, "requestedAt").plus(codeEntryWindow);
	}

	/**
	 * DS-08 성공이 다시 쓰는 {@code expires_at}. 응답에는 {@code usableUntil} 로 나간다.
	 *
	 * <p>{@code verifiedAt > requestedAt} 이므로 여기서도 {@code expiry_ck} 가 유지된다.
	 */
	public Instant connectionDeadline(Instant verifiedAt) {
		return Objects.requireNonNull(verifiedAt, "verifiedAt").plus(connectionWindow);
	}

	/** 사업장 상한을 셀 구간의 시작. 이 시각보다 <b>뒤</b> 의 기록만 센다. */
	public Instant businessWindowStart(Instant now) {
		return Objects.requireNonNull(now, "now").minus(businessWindow);
	}

	private static void requirePositive(Duration value, String name) {
		Objects.requireNonNull(value, name);
		if (value.isZero() || value.isNegative()) {
			throw new IllegalArgumentException(name + " 은 양수여야 한다: " + value);
		}
	}

	private static void requirePositive(int value, String name) {
		if (value <= 0) {
			throw new IllegalArgumentException(name + " 은 양수여야 한다: " + value);
		}
	}
}
