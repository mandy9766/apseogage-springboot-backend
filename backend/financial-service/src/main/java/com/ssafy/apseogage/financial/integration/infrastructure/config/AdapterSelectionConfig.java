package com.ssafy.apseogage.financial.integration.infrastructure.config;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import com.ssafy.apseogage.financial.integration.domain.PosPort;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportPort;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockPosAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockSettlementImportAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader;
import com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.SettlementFileAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyMemberClient;

import com.ssafy.apseogage.financial.integration.infrastructure.tossplace.TossPlacePosAdapter;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * {@code ADAPTER_FINANCIAL} / {@code ADAPTER_POS} / {@code ADAPTER_SETTLEMENT} 배선.
 *
 * <p>흐름은 {@code .env} → compose {@code environment} →
 * {@code apseogage.integration.{financial,pos,settlement}.adapter} →
 * {@link ConditionalOnProperty} 로 real/mock 빈 선택이다. 새 전환 체계를 만들지 않는다.
 *
 * <p>기본값은 {@code mock} 이다({@code matchIfMissing = true} 를 mock 쪽에 둔다) —
 * 설정을 빠뜨렸을 때 외부를 실제로 호출하는 쪽으로 떨어지면 안 된다.
 *
 * <p>반대로 {@code real} 인데 Credential 이 비어 있으면 <b>기동에 실패한다.</b>
 * 런타임에 조용히 mock 으로 대체하지 않는다 — 그러면 시연 데이터가 실데이터로 보인다.
 */
@Configuration
public class AdapterSelectionConfig {

	private static final Logger LOG = LoggerFactory.getLogger(AdapterSelectionConfig.class);

	// ────────────────────────────────────────────────────────────
	// 공통

	/**
	 * 버전 고정 Seed 픽스처를 기동 시 한 번 읽고 해시를 검증한다 (FR-DATA-022).
	 *
	 * <p>기본은 빌드가 {@code infra/seed/} 를 복사해 둔 classpath 다.
	 * {@code SEED_VERSION}으로 기대 버전을 지정한다(기본 1.0.0).
	 * {@code SEED_DIRECTORY}로 디렉터리를 지정해도 같은 버전·해시 검증을 적용한다.
	 */
	@Bean
	SeedDatasets seedDatasets(IntegrationProperties properties) {
		String directory = properties.seedDirectory();
		SeedDatasets datasets = directory.isBlank()
				? new SeedDatasets(SeedFixtureLoader.fromClasspath(properties.seedVersion()))
				: SeedDatasets.fromDirectory(Path.of(directory), properties.seedVersion());
		// 어떤 데이터로 떠 있는지 로그로 남긴다. 시연 데이터를 실데이터로 오인하는 것을 막는
		// 마지막 방어선이다 (FR-DATA-021).
		LOG.warn("시연용 Seed 픽스처를 적재했다 — seedVersion={}, source={}",
				datasets.seedVersion(), directory.isBlank() ? "classpath" : directory);
		return datasets;
	}

	// ────────────────────────────────────────────────────────────
	// ADAPTER_FINANCIAL
	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.financial.adapter", havingValue = "mock", matchIfMissing = true)
	com.ssafy.apseogage.financial.integration.domain.HeldCardPort mockHeldCardPort(SeedDatasets datasets) {
		return new com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter(datasets);
	}

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.financial.adapter", havingValue = "mock",
			matchIfMissing = true)
	FinancialAccountPort mockFinancialAccountPort(SeedDatasets datasets) {
		return new MockFinancialAccountAdapter(datasets);
	}

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.financial.adapter", havingValue = "real")
	FinancialAccountPort ssafyFinancialAccountPort(IntegrationProperties properties, ObjectMapper objectMapper,
			Clock clock) {
		IntegrationProperties.Ssafy ssafy = properties.financial().ssafy();
		requireFilled("SSAFY_FINANCE_API_KEY", ssafy.apiKey());
		requireFilled("SSAFY_FINANCE_BASE_URL", ssafy.baseUrl());
		// 계좌 토큰 키는 real 경로에서만 필요하다. 없으면 계좌번호를 저장할 방법이 없으므로
		// 기동을 멈춘다 — 평문 저장으로 떨어지지 않는다 (NFR-006).
		requireFilled("ACCOUNT_TOKEN_SECRET", properties.accountTokenSecret());

		// Runtime calls must carry the business-scoped key. PoC defaults are not runtime identity.
		SsafyHeaderFactory headerFactory = new SsafyHeaderFactory(ssafy,
				new InstitutionTransactionUniqueNoGenerator(clock), clock, () -> {
					throw new com.ssafy.apseogage.financial.integration.domain.IntegrationException(
						com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType.CREDENTIAL_INVALID,
						com.ssafy.apseogage.financial.integration.domain.ProviderCode.SSAFY_FINANCE, null,
						"사업장 금융 자격증명이 필요합니다.");
				});
		return new SsafyFinancialAccountAdapter(new SsafyFinanceClient(ssafy, headerFactory, objectMapper),
				new AccountTokens(properties.accountTokenSecret()));
	}

	// ────────────────────────────────────────────────────────────
	// ADAPTER_POS

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.financial.adapter", havingValue = "real")
	SsafyMemberClient ssafyMemberClient(IntegrationProperties properties, ObjectMapper mapper) {
		return new SsafyMemberClient(properties.financial().ssafy(), mapper);
	}

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.pos.adapter", havingValue = "mock", matchIfMissing = true)
	PosPort mockPosPort(SeedDatasets datasets) {
		return new MockPosAdapter(datasets);
	}

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.pos.adapter", havingValue = "real")
	PosPort tossPlacePosPort(IntegrationProperties properties) {
		// 생성자가 Credential 을 검증한다. 비어 있으면 여기서 기동이 멈춘다 (OI-001).
		return new TossPlacePosAdapter(properties.pos().tossPlace());
	}

	// ────────────────────────────────────────────────────────────
	// ADAPTER_SETTLEMENT
	//
	// 카드와 배달은 파일 형태가 달라 구현이 둘이다. 채널별로 빈을 나누고
	// 호출자는 SettlementImportPort#channel() 로 고른다.

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.settlement.adapter", havingValue = "mock",
			matchIfMissing = true)
	SettlementImportPort mockCardSettlementPort(SeedDatasets datasets) {
		return new MockSettlementImportAdapter(datasets, PaymentChannel.CARD);
	}

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.settlement.adapter", havingValue = "mock",
			matchIfMissing = true)
	SettlementImportPort mockDeliverySettlementPort(SeedDatasets datasets) {
		return new MockSettlementImportAdapter(datasets, PaymentChannel.DELIVERY);
	}

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.settlement.adapter", havingValue = "real")
	SettlementImportPort cardSettlementFilePort(IntegrationProperties properties) {
		return new SettlementFileAdapter(PaymentChannel.CARD, properties.settlement().profiles());
	}

	@Bean
	@ConditionalOnProperty(name = "apseogage.integration.settlement.adapter", havingValue = "real")
	SettlementImportPort deliverySettlementFilePort(IntegrationProperties properties) {
		return new SettlementFileAdapter(PaymentChannel.DELIVERY, properties.settlement().profiles());
	}

	private static void requireFilled(String envName, String value) {
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(envName + " 이 비어 있다. real Adapter 를 쓰려면 값을 채운다 "
					+ "— 조용히 mock 으로 떨어지지 않는다");
		}
	}
}
