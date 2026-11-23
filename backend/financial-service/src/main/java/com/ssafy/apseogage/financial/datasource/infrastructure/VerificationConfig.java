package com.ssafy.apseogage.financial.datasource.infrastructure;

import com.ssafy.apseogage.financial.datasource.application.VerificationQuotaReader;
import com.ssafy.apseogage.financial.datasource.application.VerificationStartLock;
import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 계좌 소유 확인 정책 배선 (OI-017).
 *
 * <p>{@link VerificationProperties} 를 도메인 값으로 바꿔 빈으로 올린다. 설정값이 유효하지
 * 않으면 {@link VerificationPolicy} 생성자가 <b>기동을 멈춘다</b> — 잘못된 상한으로 떠서
 * 조용히 제한이 풀리는 것보다 뜨지 않는 편이 낫다.
 */
@Configuration
@EnableConfigurationProperties(VerificationProperties.class)
public class VerificationConfig {

	private static final Logger log = LoggerFactory.getLogger(VerificationConfig.class);

	@Bean
	VerificationPolicy verificationPolicy(VerificationProperties properties) {
		VerificationPolicy policy = properties.toPolicy();
		// 어떤 상한으로 떠 있는지 남긴다. 리뷰에서 값이 바뀔 수 있으므로 운영에서
		// "지금 도는 값" 을 코드가 아니라 로그로 확인할 수 있어야 한다.
		log.info("계좌 소유 확인 정책 — 코드입력 {} · 연결 {} · 계좌당 {}회 · 사업장 실패 {}회/시작 {}회 (창 {})",
				policy.codeEntryWindow(), policy.connectionWindow(),
				policy.maxAttemptsPerVerification(), policy.maxFailedAttemptsPerBusiness(),
				policy.maxStartsPerBusiness(), policy.businessWindow());
		return policy;
	}

	/**
	 * {@code @Component} 로 두지 않는 이유는 TTL 이 설정값이라서다 —
	 * {@code Duration} 은 타입만으로 주입할 수 없다.
	 */
	@Bean
	VerificationStartLock verificationStartLock(StringRedisTemplate redis, VerificationProperties properties) {
		return new VerificationStartLock(redis, properties.startLockTtl());
	}

	/**
	 * 사업장 카운터 읽기. TTL 이 설정값이라 여기서 만든다.
	 *
	 * <p>{@code VerificationStartLock} 과 같은 Redis 를 쓰지만 <b>장애 정책이 반대다</b> —
	 * 락은 없으면 요청을 거부하고, 카운터는 DB 로 폴백한다. 근거는 각 클래스 주석에 있다.
	 */
	@Bean
	VerificationQuotaReader verificationQuotaReader(AccountVerificationRepository verifications,
			StringRedisTemplate redis, VerificationPolicy policy, VerificationProperties properties) {

		return new VerificationQuotaReader(verifications, redis, policy, properties.quotaCacheTtl());
	}
}
