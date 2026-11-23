package com.ssafy.apseogage.financial.datasource.infrastructure;

import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 계좌 소유 확인 정책 설정 (OI-017).
 *
 * <h2>왜 상수가 아니라 설정인가</h2>
 * 승인된 값이지만 <b>보안 관점 최종 확인은 MR 리뷰에서 받는다.</b> 리뷰에서 숫자가 바뀔 수
 * 있는데 코드에 박혀 있으면 재배포가 필요하고, 그 사이 운영은 바꾸지 못한다.
 *
 * <p><b>비어 있으면 승인값으로 채운다</b> — 설정을 빠뜨렸을 때 제한이 <b>풀리는</b> 쪽으로
 * 떨어지면 안 된다. {@code IntegrationProperties} 가 기본값을 mock 으로 두는 것과 같은
 * 방향이다: 빠뜨린 설정이 더 안전한 쪽으로 가야 한다.
 *
 * @param startLockTtl DS-07 계좌 단위 동시 시작 락의 TTL. 정책이 아니라 사고 정리 장치라
 *        {@link VerificationPolicy} 가 아니라 여기 남는다 — 근거는 {@code VerificationStartLock}
 * @param quotaCacheTtl 사업장 카운터 Redis 캐시의 수명. <b>판정 근거가 아니라 빠른 거절용</b>
 *        이라 짧게 둔다 — 창이 밀리면서 캐시가 실제보다 느슨해지는 구간을 줄인다.
 *        쓰기가 있을 때마다 무효화하므로 이 값은 동시 요청 버스트만 흡수한다
 */
@ConfigurationProperties(prefix = "apseogage.verification")
public record VerificationProperties(
		Duration codeEntryWindow,
		Duration connectionWindow,
		Integer maxAttemptsPerVerification,
		Integer maxFailedAttemptsPerBusiness,
		Integer maxStartsPerBusiness,
		Duration businessWindow,
		Duration startLockTtl,
		Duration quotaCacheTtl) {

	/**
	 * 락 TTL 기본값.
	 *
	 * <p>{@code openAccountAuth} 호출이 겹치는 틈만 덮으면 된다. 길게 잡으면 제공자
	 * 오류로 실패한 사용자가 그동안 재시도하지 못한다.
	 */
	private static final Duration DEFAULT_START_LOCK_TTL = Duration.ofSeconds(30);

	/** 캐시가 판정을 대신하지 않게 짧게 잡는다. 창(1시간)에 비하면 사실상 순간이다. */
	private static final Duration DEFAULT_QUOTA_CACHE_TTL = Duration.ofSeconds(10);

	public VerificationProperties {
		VerificationPolicy approved = VerificationPolicy.defaults();
		codeEntryWindow = codeEntryWindow == null ? approved.codeEntryWindow() : codeEntryWindow;
		connectionWindow = connectionWindow == null ? approved.connectionWindow() : connectionWindow;
		maxAttemptsPerVerification = maxAttemptsPerVerification == null
				? approved.maxAttemptsPerVerification() : maxAttemptsPerVerification;
		maxFailedAttemptsPerBusiness = maxFailedAttemptsPerBusiness == null
				? approved.maxFailedAttemptsPerBusiness() : maxFailedAttemptsPerBusiness;
		maxStartsPerBusiness = maxStartsPerBusiness == null
				? approved.maxStartsPerBusiness() : maxStartsPerBusiness;
		businessWindow = businessWindow == null ? approved.businessWindow() : businessWindow;
		startLockTtl = startLockTtl == null ? DEFAULT_START_LOCK_TTL : startLockTtl;
		quotaCacheTtl = quotaCacheTtl == null ? DEFAULT_QUOTA_CACHE_TTL : quotaCacheTtl;

		if (startLockTtl.isZero() || startLockTtl.isNegative()) {
			// 0 이면 SET NX 가 즉시 만료돼 락이 아무것도 막지 못한다. 조용히 통과시키지 않는다.
			throw new IllegalArgumentException("startLockTtl 은 양수여야 한다: " + startLockTtl);
		}
		if (quotaCacheTtl.isNegative()) {
			throw new IllegalArgumentException("quotaCacheTtl 은 음수일 수 없다: " + quotaCacheTtl);
		}
	}

	/**
	 * 도메인 정책으로 바꾼다. 값 검증은 {@link VerificationPolicy} 생성자가 한다 —
	 * 설정 오류를 <b>기동 시점</b>에 드러낸다.
	 */
	public VerificationPolicy toPolicy() {
		return new VerificationPolicy(
				codeEntryWindow,
				connectionWindow,
				maxAttemptsPerVerification,
				maxFailedAttemptsPerBusiness,
				maxStartsPerBusiness,
				businessWindow);
	}
}
