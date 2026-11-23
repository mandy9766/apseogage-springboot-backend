package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.CardTokens;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import org.junit.jupiter.api.Test;

class CardTokensTest {

    private final CardTokens tokens = new CardTokens("unit-test-only-token-secret");

    @Test
    void cardTokenIsBusinessScopedAndUrlSafe() {
        SecretText number = SecretText.of("test-card-identifier");
        String first = tokens.tokenOf(ProviderCode.SSAFY_FINANCE, 1L, number);
        assertThat(first).matches("[A-Za-z0-9_-]{43}");
        assertThat(first).isEqualTo("OTbgO0iRUdwQcer1heItX14Cq1WOZ6nUPIZhAg8lxF8");
        assertThat(first).isEqualTo(tokens.tokenOf(ProviderCode.SSAFY_FINANCE, 1L, number));
        assertThat(first).isNotEqualTo(tokens.tokenOf(ProviderCode.SSAFY_FINANCE, 2L, number));
    }

    @Test
    void rejectsNonPositiveBusinessIdAndBlankNumber() {
        assertThatThrownBy(() -> tokens.tokenOf(ProviderCode.SSAFY_FINANCE, 0L, SecretText.of("123")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.tokenOf(ProviderCode.SSAFY_FINANCE, 1L, SecretText.of(" ")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
