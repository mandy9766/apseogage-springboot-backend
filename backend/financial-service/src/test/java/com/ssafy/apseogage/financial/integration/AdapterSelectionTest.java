package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.common.config.ClockConfig;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import com.ssafy.apseogage.financial.integration.domain.PosPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportPort;
import com.ssafy.apseogage.financial.integration.infrastructure.config.AdapterSelectionConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockPosAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockSettlementImportAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.SettlementFileAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.tossplace.TossPlacePosAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code ADAPTER_FINANCIAL} / {@code ADAPTER_POS} / {@code ADAPTER_SETTLEMENT} 전환이
 * 실제로 동작하는지 확인한다.
 *
 * <p>DB·Kafka 를 띄우지 않는다 — 확인하려는 것이 빈 선택뿐이라
 * {@code @SpringBootTest} 를 쓸 이유가 없다.
 *
 * <p>핵심 두 가지
 * <ul>
 *   <li>설정을 빠뜨렸을 때 <b>mock</b> 으로 간다 (외부를 실제로 호출하지 않는다)</li>
 *   <li>{@code real} 인데 Credential 이 비어 있으면 <b>기동에 실패한다</b>
 *       (조용히 mock 으로 떨어지지 않는다)</li>
 * </ul>
 */
class AdapterSelectionTest {

	/**
	 * <b>테스트가 {@code ObjectMapper} 를 직접 만들어 주지 않는다.</b>
	 *
	 * <p>예전에는 {@code TestSupport} 가 Jackson 2 {@code ObjectMapper} 빈을 올렸고, 그것이
	 * "real 모드가 Boot 기본 설정에서는 아예 기동되지 않는다" 는 사실을 가리고 있었다.
	 * Boot 4 의 기본 JSON 자동 설정은 Jackson 3({@code tools.jackson}) 빈만 만든다.
	 *
	 * <p>그래서 여기서는 {@link JacksonAutoConfiguration} 을 <b>Boot 가 실제로 쓰는 그대로</b>
	 * 얹는다. 우리 Adapter 가 요구하는 타입이 Boot 가 주는 타입과 어긋나면 이 러너가 깨진다.
	 */
	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(
					PropertyPlaceholderAutoConfiguration.class, JacksonAutoConfiguration.class))
			.withUserConfiguration(ClockConfig.class, IntegrationConfig.class, AdapterSelectionConfig.class);

	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("설정이 없으면 3종 모두 mock 이다 — 기본값이 외부 호출이면 안 된다")
	void defaultsToMock() {
		runner.run(context -> {
			assertThat(context).hasSingleBean(FinancialAccountPort.class);
			assertThat(context.getBean(FinancialAccountPort.class))
					.isInstanceOf(MockFinancialAccountAdapter.class);
			assertThat(context.getBean(PosPort.class)).isInstanceOf(MockPosAdapter.class);
			assertThat(context.getBeansOfType(SettlementImportPort.class).values())
					.allMatch(port -> port instanceof MockSettlementImportAdapter);
		});
	}

	@Test
	@DisplayName("ADAPTER_FINANCIAL=real 이면 SSAFY Adapter 가 선택된다")
	void realFinancialSelectsSsafy() {
		realProperties()
				.run(context -> {
					assertThat(context).hasNotFailed();
					FinancialAccountPort port = context.getBean(FinancialAccountPort.class);
					assertThat(port).isInstanceOf(SsafyFinancialAccountAdapter.class);
					assertThat(port.provider()).isEqualTo(ProviderCode.SSAFY_FINANCE);
					assertThat(port.real()).isTrue();
				});
	}

	@Test
	@DisplayName("real 모드가 Boot 기본 자동 설정만으로 기동된다 — 테스트가 빈을 만들어 주지 않는다")
	void realModeStartsOnBootDefaults() {
		realProperties().run(context -> {
			// 이 단정이 회귀 방지선이다. Adapter 가 요구하는 JSON 매퍼 타입이 Boot 가 만드는
			// 타입과 어긋나면 여기서 UnsatisfiedDependencyException 으로 잡힌다.
			assertThat(context).hasNotFailed();

			// Boot 가 만든 매퍼가 하나 있고, 그것이 Jackson 3 이다.
			assertThat(context).hasSingleBean(ObjectMapper.class);
			assertThat(context.getBean(ObjectMapper.class).getClass().getName())
					.startsWith("tools.jackson.");

			// Jackson 2 매퍼 빈은 없어야 한다 — 있으면 예전처럼 문제를 가린다.
			assertThat(context.getBeanNamesForType(com.fasterxml.jackson.databind.ObjectMapper.class))
					.as("Jackson 2 ObjectMapper 빈이 있으면 real 모드 배선 문제가 다시 가려진다")
					.isEmpty();
		});
	}

	@Test
	@DisplayName("real 인데 apiKey 가 비면 기동에 실패한다 — mock 으로 떨어지지 않는다")
	void realFinancialFailsWithoutApiKey() {
		runner.withPropertyValues(
				"apseogage.integration.financial.adapter=real",
				"apseogage.integration.financial.ssafy.base-url=https://finopenapi.ssafy.io/ssafy/api/v1",
				"apseogage.integration.financial.ssafy.user-key=dummy-user-key",
				"apseogage.integration.account-token-secret=dummy-token-secret")
				.run(context -> assertThat(context)
						.hasFailed()
						.getFailure()
						.rootCause()
						.hasMessageContaining("SSAFY_FINANCE_API_KEY"));
	}

	@Test
	@DisplayName("real 인데 ACCOUNT_TOKEN_SECRET 이 비면 기동에 실패한다 — 계좌번호 평문 저장으로 가지 않는다")
	void realFinancialFailsWithoutAccountTokenSecret() {
		runner.withPropertyValues(
				"apseogage.integration.financial.adapter=real",
				"apseogage.integration.financial.ssafy.base-url=https://finopenapi.ssafy.io/ssafy/api/v1",
				"apseogage.integration.financial.ssafy.api-key=dummy-api-key",
				"apseogage.integration.financial.ssafy.user-key=dummy-user-key")
				.run(context -> assertThat(context)
						.hasFailed()
						.getFailure()
						.rootCause()
						.hasMessageContaining("ACCOUNT_TOKEN_SECRET"));
	}

	@Test
	@DisplayName("mock 이면 ACCOUNT_TOKEN_SECRET 이 없어도 뜬다 — 시연 환경에 키를 요구하지 않는다")
	void mockNeedsNoSecret() {
		runner.run(context -> assertThat(context).hasNotFailed());
	}

	@Test
	@DisplayName("ADAPTER_POS=real 이면 Toss Place Adapter 가 선택되지만 Credential 이 없어 기동에 실패한다 (OI-001)")
	void realPosFailsUntilAccessIsObtained() {
		runner.withPropertyValues("apseogage.integration.pos.adapter=real")
				.run(context -> assertThat(context)
						.hasFailed()
						.getFailure()
						.rootCause()
						.hasMessageContaining("TOSS_PLACE_BASE_URL"));
	}

	@Test
	@DisplayName("Credential 을 채우면 Toss Place Adapter 가 선택된다 — 스위치 자체는 동작한다")
	void realPosSelectsTossPlaceWhenConfigured() {
		runner.withPropertyValues(
				"apseogage.integration.pos.adapter=real",
				"apseogage.integration.pos.toss-place.base-url=https://open-api.tossplace.com",
				"apseogage.integration.pos.toss-place.client-id=dummy",
				"apseogage.integration.pos.toss-place.client-secret=dummy")
				.run(context -> {
					assertThat(context).hasNotFailed();
					assertThat(context.getBean(PosPort.class)).isInstanceOf(TossPlacePosAdapter.class);
					assertThat(context.getBean(PosPort.class).provider()).isEqualTo(ProviderCode.TOSS_PLACE);
				});
	}

	@Test
	@DisplayName("ADAPTER_SETTLEMENT=real 이면 채널별 파일 Adapter 2개가 뜬다")
	void realSettlementSelectsFileAdapters() {
		runner.withPropertyValues("apseogage.integration.settlement.adapter=real")
				.run(context -> {
					assertThat(context).hasNotFailed();
					assertThat(context.getBeansOfType(SettlementImportPort.class).values())
							.hasSize(2)
							.allMatch(port -> port instanceof SettlementFileAdapter)
							.extracting(SettlementImportPort::channel)
							.containsExactlyInAnyOrder(PaymentChannel.CARD, PaymentChannel.DELIVERY);
				});
	}

	@Test
	@DisplayName("정산 Mapping Profile 기본값은 비어 있다 — 열 이름을 추측해 넣어 두지 않는다")
	void settlementProfilesDefaultEmpty() {
		runner.withPropertyValues("apseogage.integration.settlement.adapter=real")
				.run(context -> assertThat(context.getBeansOfType(SettlementImportPort.class).values())
						.allMatch(port -> port.requiredColumns().isEmpty()));
	}

	/** real 금융 Adapter 를 조립하는 데 필요한 최소 설정. 자격증명은 형식만 채운 더미다. */
	private ApplicationContextRunner realProperties() {
		return runner.withPropertyValues(
				"apseogage.integration.financial.adapter=real",
				"apseogage.integration.financial.ssafy.base-url=https://finopenapi.ssafy.io/ssafy/api/v1",
				"apseogage.integration.financial.ssafy.api-key=dummy-api-key",
				"apseogage.integration.financial.ssafy.user-key=dummy-user-key",
				"apseogage.integration.financial.ssafy.institution-code=00100",
				"apseogage.integration.financial.ssafy.fintech-app-no=001",
				"apseogage.integration.financial.ssafy.connect-timeout=5s",
				"apseogage.integration.financial.ssafy.read-timeout=60s",
				"apseogage.integration.account-token-secret=dummy-token-secret");
	}
}
