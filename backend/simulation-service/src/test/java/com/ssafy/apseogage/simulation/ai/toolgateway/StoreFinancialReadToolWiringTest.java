package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.StoreFinancialReadTool;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;

/**
 * {@code STORE_FINANCIAL_READ} 의 배선 조건.
 *
 * <p><b>미연동과 연동을 구분하는 것이 이 테스트의 목적이다.</b> 주소가 없는데 빈이
 * 만들어지면 매 요청이 연결 실패에 타임아웃을 소모하고, 사용자에게는
 * {@code NO_DATA_AVAILABLE}("데이터가 없다")로 보인다 — 사실은
 * {@code CAPABILITY_NOT_INTEGRATED}("아직 연동되지 않았다")다. 사용자가 할 수 있는
 * 행동이 다르므로 섞이면 안 된다.
 *
 * <p><b>빈 문자열이 함정이다.</b> {@code application.yml} 이
 * {@code ${FINANCIAL_INTERNAL_BASE_URL:}} 로 기본값을 비워 두면 프로퍼티는
 * <b>존재하지만 값이 없다.</b> {@code @ConditionalOnProperty} 는 그것을 어떻게
 * 판정하는가 — 추측하지 않고 확인한다.
 */
class StoreFinancialReadToolWiringTest {

	// Tool 이 RestClient 를 직접 만들므로 자동설정이 필요하지 않다.
	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(ToolConfig.class);

	@org.springframework.context.annotation.Configuration
	@Import(StoreFinancialReadTool.class)
	static class ToolConfig {
	}

	@Test
	@DisplayName("주소가 없으면 빈이 없다 — 미연동으로 안내된다")
	void absentWhenUnset() {
		runner.run(context ->
				assertThat(context).doesNotHaveBean(StoreFinancialReadTool.class));
	}

	@Test
	@DisplayName("주소가 빈 문자열이어도 빈이 없다")
	void absentWhenBlank() {
		runner.withPropertyValues("apseogage.financial.base-url=")
				.run(context ->
						assertThat(context).doesNotHaveBean(StoreFinancialReadTool.class));
	}

	@Test
	@DisplayName("주소가 있으면 빈이 등록된다")
	void presentWhenConfigured() {
		runner.withPropertyValues("apseogage.financial.base-url=http://financial-service:8081")
				.run(context ->
						assertThat(context).hasSingleBean(StoreFinancialReadTool.class));
	}
}
