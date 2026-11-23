package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.transaction.application.TransactionListService;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionListReader;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionListResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

class TransactionListResponseTest {
    @Test
    void preservesMerchantNamesAndNullableFallbackFields() {
        for (String merchant : new String[] {"합동식자재", "급여 거래처", null}) {
            var row = new TransactionListReader.Row("event_1", "BANK_TRANSACTION", "OUT", 12000,
                    "OBSERVED", null, null, "PAYROLL", merchant, null, "급여 지급", "BANK",
                    null, null, null, "USER", false, false, null, false);
            var response = TransactionListResponse.from(new TransactionListService.Result(
                    List.of(row), new TransactionListReader.Summary(0, 12000, 0, 1)), 0, 20);
            assertThat(response.content().getFirst().counterparty()).isEqualTo(merchant);
            assertThat(response.content().getFirst().description()).isEqualTo("급여 지급");
        }
    }
}
