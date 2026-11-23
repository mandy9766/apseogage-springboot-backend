package com.ssafy.apseogage.financial.heldcard;

import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import com.ssafy.apseogage.financial.datasource.application.ProviderCredentialResolver;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SeedHeldCardQueryTest {
    @Test void persistedVersionSurvivesConfiguredVersionChangeButNeverModeOrHashMismatch() {
        var seed = SeedFixtureLoader.fromClasspath("2.0.0");
        var credentials = mock(ProviderCredentialResolver.class);
        var oldConfigured = new HeldCardQueryService(new MockHeldCardAdapter(new SeedDatasets(SeedFixtureLoader.fromClasspath("1.0.0"))), credentials);
        var identity = new com.ssafy.apseogage.financial.heldcard.domain.HeldCardSourceIdentity("MOCK", true, "2.0.0", seed.heldCards().manifestHash(), null, null);
        assertThat(oldConfigured.forSource(identity).list(7)).hasSize(2);
        var bad = new com.ssafy.apseogage.financial.heldcard.domain.HeldCardSourceIdentity("MOCK", true, "2.0.0", "0".repeat(64), null, null);
        assertThatThrownBy(() -> oldConfigured.forSource(bad)).isInstanceOf(IllegalStateException.class);
        var real = new HeldCardQueryService(mock(com.ssafy.apseogage.financial.integration.domain.HeldCardPort.class), credentials);
        assertThatThrownBy(() -> real.forSource(identity)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(credentials);
    }
    @Test void seedQueryNeverResolvesExternalCredentials() {
        var credentials = mock(ProviderCredentialResolver.class);
        when(credentials.resolve(anyLong(), any())).thenThrow(new AssertionError("Seed must not use credentials"));
        var query = new HeldCardQueryService(new MockHeldCardAdapter(
                new SeedDatasets(SeedFixtureLoader.fromClasspath("2.0.0"))), credentials);
        assertThat(query.list(7)).hasSize(2);
        verifyNoInteractions(credentials);
    }
}
