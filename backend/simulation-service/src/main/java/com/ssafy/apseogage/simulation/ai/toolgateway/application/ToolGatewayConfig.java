package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Tool Gateway 배선.
 *
 * <p>{@link ToolExecutionPolicy} 는 record 라 컴포넌트 스캔으로 만들 수 없다.
 * 값 객체를 빈으로 올리는 유일한 이유는 <b>테스트에서 갈아끼우기 위해서</b>다 —
 * Timeout 5초를 그대로 두면 Timeout 테스트가 5초씩 걸린다.
 */
@Configuration
public class ToolGatewayConfig {

	@Bean
	public ToolExecutionPolicy toolExecutionPolicy() {
		return ToolExecutionPolicy.defaults();
	}
}
