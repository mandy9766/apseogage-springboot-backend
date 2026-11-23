package com.ssafy.apseogage.financial.datasource.presentation;

import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import org.junit.jupiter.api.Test;

class ProviderIdentityContextTest {
    @Test void syntheticCallbacksNeverCreateAnExternalMembershipEvenWithPublicId() {
        var bindings = mock(ProviderBusinessBinding.class);
        var port = mock(FinancialAccountPort.class);
        when(port.provider()).thenReturn(ProviderCode.MOCK);
        var context = new ProviderIdentityContext(bindings, port);
        context.bind(new InternalContext(1, 2, 3L, "gateway-api"), "biz_test", false);
        verifyNoInteractions(bindings);
    }
    @Test void realModeKeepsBindingAndCallerValidation() {
        var bindings = mock(ProviderBusinessBinding.class);
        var port = mock(FinancialAccountPort.class);
        when(port.provider()).thenReturn(ProviderCode.SSAFY_FINANCE);
        var context = new ProviderIdentityContext(bindings, port);
        context.bind(new InternalContext(1, 2, 3L, "gateway-api"), "biz_test", false);
        verify(bindings).bind(2, "biz_test");
        assertThatThrownBy(() -> context.bind(new InternalContext(1, 2, 3L, "other"), "biz_test", true))
                .isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
    }
}
