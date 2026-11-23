package com.ssafy.apseogage.financial.transaction.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.transaction.infrastructure.GeneralClassificationReader;
import com.ssafy.apseogage.financial.transaction.infrastructure.GeneralClassificationReader.Evidence;

class GeneralClassificationServiceTest {
    final GeneralClassificationReader reader = mock(GeneralClassificationReader.class);
    final GeneralClassificationGateway ai = mock(GeneralClassificationGateway.class);
    @SuppressWarnings("unchecked") final ObjectProvider<GeneralClassificationGateway> provider = mock(ObjectProvider.class);
    final GeneralClassificationService service = new GeneralClassificationService(reader, provider);
    Evidence evidence(String description, boolean confirmed, long version) {
        return new Evidence("cfe_1", "BANK_TRANSACTION", "BANK", "OUT", confirmed ? "PAYROLL" : "UNKNOWN",
            confirmed ? "USER_INPUT" : "UNCLASSIFIED", confirmed, description, null, version, "2026-09-21");
    }
    void row(Evidence e) { when(reader.find(1, 2, "cfe_1")).thenReturn(Optional.of(e)); when(provider.getIfAvailable()).thenReturn(ai); }
    @Test void unknownHasNoInventedCategoryAndNoLlmCall() {
        row(evidence(null, false, 1));
        assertThat(service.suggest(1, 2, "cfe_1").category()).isEqualTo("UNKNOWN");
        verifyNoInteractions(ai);
    }
    @Test void userDecisionAlwaysWins() {
        row(evidence("월세", true, 1));
        assertThat(service.suggest(1, 2, "cfe_1").category()).isEqualTo("PAYROLL"); verifyNoInteractions(ai);
    }
    @Test void preservedRuleDoesNotClaimUserConfirmation() {
        row(new Evidence("cfe_1", "BANK_TRANSACTION", "BANK", "OUT", "PAYROLL", "MERCHANT_RULE", false, "월세", null, 1, "2026-09-21"));
        assertThat(service.suggest(1, 2, "cfe_1").source()).isEqualTo("MERCHANT_RULE");
        verifyNoInteractions(ai);
    }
    @Test void clearRuleDoesNotNeedAi() {
        row(evidence("9월 월세", false, 1));
        assertThat(service.suggest(1, 2, "cfe_1").category()).isEqualTo("FIXED_OPEX"); verifyNoInteractions(ai);
    }
    @Test void ambiguousFeaturesUseAiButNeverConfirm() {
        row(evidence("월세 식자재", false, 1));
        when(ai.suggest(eq("OUT"), anyList())).thenReturn(new GeneralClassificationGateway.Suggestion("MATERIAL_COST", new BigDecimal("0.75"), "식자재 용어"));
        var result = service.suggest(1, 2, "cfe_1");
        assertThat(result.category()).isEqualTo("MATERIAL_COST"); assertThat(result.needsConfirmation()).isTrue();
        verify(ai).suggest("OUT", java.util.List.of("월세 식자재"));
    }
    @Test void lowConfidenceStaysUnknown() {
        row(evidence("월세 식자재", false, 1));
        when(ai.suggest(anyString(), anyList())).thenReturn(new GeneralClassificationGateway.Suggestion("MATERIAL_COST", new BigDecimal("0.5999999"), "근거 부족"));
        assertThat(service.suggest(1, 2, "cfe_1").category()).isEqualTo("UNKNOWN");
    }
    @Test void changedEvidenceRejectsDelayedAiResult() {
        row(evidence("월세 식자재", false, 1));
        when(reader.find(1, 2, "cfe_1")).thenReturn(Optional.of(evidence("월세 식자재", false, 1)), Optional.of(evidence("월세 식자재", true, 2)));
        when(ai.suggest(anyString(), anyList())).thenReturn(new GeneralClassificationGateway.Suggestion("MATERIAL_COST", new BigDecimal("0.9"), "식자재"));
        assertThatThrownBy(() -> service.suggest(1, 2, "cfe_1")).isInstanceOf(BusinessException.class);
    }
    @Test void merchantOutsideVocabularyReachesAiUnmasked() {
        row(new Evidence("cfe_1", "BANK_TRANSACTION", "BANK", "OUT", "UNKNOWN", "UNCLASSIFIED",
            false, "9월 구매", "생두 납품", 1, "2026-09-21", "합동커피상사"));
        when(ai.suggest(anyString(), anyList())).thenReturn(new GeneralClassificationGateway.Suggestion("MATERIAL_COST", new BigDecimal("0.9"), "생두 납품"));
        assertThat(service.suggest(1, 2, "cfe_1").category()).isEqualTo("MATERIAL_COST");
        verify(ai).suggest("OUT", java.util.List.of("합동커피상사", "9월 구매", "생두 납품"));
    }
    @Test void foreignScopeNeverCallsAi() {
        when(reader.find(9, 2, "cfe_1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.suggest(9, 2, "cfe_1")).isInstanceOf(BusinessException.class); verifyNoInteractions(ai);
    }
}
