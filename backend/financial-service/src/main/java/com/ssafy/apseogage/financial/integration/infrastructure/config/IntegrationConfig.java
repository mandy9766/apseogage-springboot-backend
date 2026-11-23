package com.ssafy.apseogage.financial.integration.infrastructure.config;

import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 외부 연동 설정 바인딩.
 *
 * <p>Adapter 선택은 {@link AdapterSelectionConfig} 가 한다.
 *
 * <p>{@code AccountTokens} 를 여기서 빈으로 만들지 않는다 — 계좌 토큰은 real 금융 Adapter
 * 에서만 필요한데, 항상 만들면 {@code ACCOUNT_TOKEN_SECRET} 이 없는 mock 환경과
 * 테스트가 기동에 실패한다. real 분기에서 검증과 함께 만든다.
 */
@Configuration
@EnableConfigurationProperties(IntegrationProperties.class)
public class IntegrationConfig {

	/**
	 * 1원 입금 표시명 (DS-07).
	 *
	 * <p>{@code AccountTokens} 와 달리 <b>real·mock 양쪽에서 만든다.</b> 시연 경로도 같은
	 * 문구로 안내해야 화면이 갈리지 않고, 이 값은 비밀이 아니라 기본값이 있어서
	 * mock 환경의 기동을 막지 않는다.
	 *
	 * <p>길이 검증은 {@link OwnershipAuthText} 가 한다 — 20자를 넘기면 제공자가 거절하는데,
	 * 그 시점에는 이미 요청이 나간 뒤라 원인을 따라가기 번거롭다. 기동 때 막는다.
	 *
	 * <p>이 빈을 {@code datasource} 계층이 주입받는다. {@code IntegrationProperties} 를
	 * 직접 읽게 하지 않는 이유는 {@code ArchitectureRulesTest} 가 막는 결합과 같은
	 * 방향이다 — 설정 구조가 바뀌어도 호출부가 흔들리지 않아야 한다.
	 */
	@Bean
	OwnershipAuthText ownershipAuthText(IntegrationProperties properties) {
		return OwnershipAuthText.of(properties.financial().ssafy().authText());
	}
}
