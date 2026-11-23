package com.ssafy.apseogage.financial.integration.infrastructure.config;

import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.CardTokens;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeldCardAdapter;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

/** Held-card reads exist only for the real financial provider mode. */
@Configuration
@ConditionalOnProperty(name = "apseogage.integration.financial.adapter", havingValue = "real")
public class HeldCardAdapterConfig {

    @Bean
    HeldCardPort heldCardPort(IntegrationProperties properties, ObjectMapper mapper, Clock clock) {
        IntegrationProperties.Ssafy ssafy = properties.financial().ssafy();
        requireFilled("SSAFY_FINANCE_API_KEY", ssafy.apiKey());
        requireFilled("SSAFY_FINANCE_BASE_URL", ssafy.baseUrl());
        requireFilled("ACCOUNT_TOKEN_SECRET", properties.accountTokenSecret());

        SsafyHeaderFactory headers = new SsafyHeaderFactory(ssafy,
                new InstitutionTransactionUniqueNoGenerator(clock), clock,
                () -> { throw new IntegrationException(IntegrationErrorType.CREDENTIAL_INVALID,
                        ProviderCode.SSAFY_FINANCE, null, "Business finance credential is required"); });
        return new SsafyHeldCardAdapter(new SsafyFinanceClient(ssafy, headers, mapper),
                new CardTokens(properties.accountTokenSecret()),
                new AccountTokens(properties.accountTokenSecret()));
    }

    private static void requireFilled(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for real held-card reads");
        }
    }
}
