package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.transaction.domain.BankTransactionNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.PosSaleNormalizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 변환기 빈 등록.
 *
 * <p>{@code domain} 에 {@code @Component} 를 달지 않는다 — 변환 규칙이 Spring 을 모르면
 * 컨테이너 없이 픽스처로 매핑을 증명할 수 있다.
 *
 * <p>새 소스의 변환기를 여기 {@code @Bean} 으로 더하면 된다.
 */
@Configuration
public class TransactionConfig {

	@Bean
	public BankTransactionNormalizer bankTransactionNormalizer() {
		return new BankTransactionNormalizer();
	}

	@Bean
	public PosSaleNormalizer posSaleNormalizer() {
		return new PosSaleNormalizer();
	}
}
