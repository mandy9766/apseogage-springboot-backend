package com.ssafy.apseogage.financial.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.settlement.infrastructure.*;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SettlementReviewQueryTest {
    @Test
    void candidateKeepsSourceTimeRatherThanMidnight() {
        var reader = mock(SettlementQueryReader.class);
        var deposits = mock(PendingSettlementMatchReader.class);
        var date = LocalDate.of(2026, 9, 1);
        var at = date.atTime(14, 2).atOffset(java.time.ZoneOffset.ofHours(9));
        var expectation = new com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation(
            1L, 1L, 2L, 3L, date, date, 100L, 100L);
        when(reader.findReconciliations(1L, 2L, null)).thenReturn(List.of(
            new SettlementQueryReader.ReconciliationRow(null, "PENDING", "EXPECTED", "cfe_1", "CARD", 100L, date)));
        when(reader.findExpectation(1L, 2L, "cfe_1")).thenReturn(java.util.Optional.of(expectation));
        when(deposits.findDeposits(eq(expectation), any(), any())).thenReturn(List.of(
            new com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Deposit(4L, "cfe_2", date, 100L, at)));
        var result = new SettlementQueryService(reader, deposits).reconciliations(1L, 2L, null);
        assertThat(result.getFirst().candidateMatches().getFirst().occurredAt()).isEqualTo(at);
    }

    @Test
    void aProvisionalLinkIsNotAConfirmedReconciliation() {
        var reader = mock(SettlementQueryReader.class);
        var deposits = mock(PendingSettlementMatchReader.class);
        when(reader.findReconciliations(1L, 2L, null)).thenReturn(List.of(
            new SettlementQueryReader.ReconciliationRow("rcn_pending", "AMOUNT_MISMATCH",
                "EXPECTED", "cfe_1", "CARD", 100L, LocalDate.of(2026, 9, 1))));
        var result = new SettlementQueryService(reader, deposits).reconciliations(1L, 2L, null);
        assertThat(result.getFirst().status()).isEqualTo("UNMATCHED");
    }
}
