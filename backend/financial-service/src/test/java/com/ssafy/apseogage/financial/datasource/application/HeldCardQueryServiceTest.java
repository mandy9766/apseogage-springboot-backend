package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class HeldCardQueryServiceTest {

    private final HeldCardPort port = mock(HeldCardPort.class);
    private final ProviderCredentialResolver resolver = mock(ProviderCredentialResolver.class);
    private final HeldCardQueryService service = new HeldCardQueryService(port, resolver);
    private final ProviderCredential credential = new ProviderCredential(SecretText.of("business-key"));
    private static final String CARD_ID = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

    @Test
    void resolvesBusinessCredentialOnEachOperation() {
        when(resolver.resolve(7L, ProviderCode.SSAFY_FINANCE)).thenReturn(credential);
        when(port.list(7L, credential)).thenReturn(List.of());
        when(port.transactions(7L, credential, CARD_ID, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18)))
                .thenReturn(new HeldCardPort.TransactionPage(CARD_ID, 0, List.of()));
        when(port.bills(7L, credential, CARD_ID, YearMonth.of(2026, 9), YearMonth.of(2026, 9)))
                .thenReturn(List.of());

        assertThat(service.list(7L)).isEmpty();
        assertThat(service.transactions(7L, CARD_ID, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18))
                .transactions()).isEmpty();
        assertThat(service.bills(7L, CARD_ID, YearMonth.of(2026, 9), YearMonth.of(2026, 9))).isEmpty();
        verify(resolver, org.mockito.Mockito.times(3)).resolve(7L, ProviderCode.SSAFY_FINANCE);
    }

    @Test
    void rejectsInvalidBusinessBeforeCredentialLookup() {
        assertThatThrownBy(() -> service.list(0L)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(resolver, port);
    }

    @Test
    void rejectsInvalidDetailInputsBeforeCredentialLookup() {
        assertThatThrownBy(() -> service.transactions(7L, "bad",
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.transactions(7L, CARD_ID,
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 10, 2)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.bills(7L, CARD_ID,
                YearMonth.of(2025, 1), YearMonth.of(2026, 1)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(resolver, port);
    }
}
