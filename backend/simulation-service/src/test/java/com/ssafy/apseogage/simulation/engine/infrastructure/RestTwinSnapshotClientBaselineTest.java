package com.ssafy.apseogage.simulation.engine.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.ProjectionInputs;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.ObjectMapper;

class RestTwinSnapshotClientBaselineTest {
    @SuppressWarnings("unchecked")
    private static Map<String, Object> row(Map<String, Object> body, String field, int index) {
        return ((List<Map<String, Object>>) body.get(field)).get(index);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Map<String, Object> body, String field) {
        return (Map<String, Object>) body.get(field);
    }

    private static ProjectionInputs fetch(Map<String, Object> body) throws Exception {
        return fetch(body, false);
    }

    private static ProjectionInputs fetch(Map<String, Object> body, boolean system) throws Exception {
        var requests = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(system ? "/internal/system/twins/77/stores/42/versions/18" : "/internal/twins/77/versions/18", exchange -> {
            requests.incrementAndGet();
            assertThat(exchange.getRequestHeaders().getFirst("X-User-Id")).isEqualTo(system ? null : "7");
            byte[] json = new ObjectMapper().writeValueAsBytes(body);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            exchange.getResponseBody().write(json);
            exchange.close();
        });
        server.start();
        try {
            var client = new RestTwinSnapshotClient("http://127.0.0.1:" + server.getAddress().getPort(),
                    "synthetic-system-token-0123456789-ab");
            return system ? client.fetchSystemProjectionInputs(77,42,18,Money.of(5),"frozen-baseline")
                    : client.fetchProjectionInputs(77,42,18,Money.of(5),"frozen-baseline",7L);
        } finally {
            server.stop(0);
            assertThat(requests).hasValue(1);
        }
    }

    @Test
    void systemProjectionRetainsFrozenInputsAndRejectsIncompleteCash() throws Exception {
        var result = fetch(body(), true);
        assertThat(result.baselineRevenue()).hasSize(12).containsOnly(Money.of(1000));
        assertThat(result.baselineOperatingExpense()).hasSize(12).containsValue(Money.of(200));
        assertThat(result.twinVersionId()).isEqualTo(4417);
        var incomplete = body();
        object(row(incomplete, "monthlyBaseline", 4), "dataStatus").put("cash", "INCOMPLETE");
        assertThatThrownBy(() -> fetch(incomplete, true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void actualHttpResponseCarriesFullRevenueAndExpenseDenominatorsAndFrozenProvenance() throws Exception {
        var result = fetch(body());
        assertThat(result.baselineRevenue()).hasSize(12).containsOnly(Money.of(1000));
        assertThat(result.baselineOperatingExpense()).hasSize(12).containsValue(Money.of(200));
        assertThat(result.baselineOperatingExpense()).doesNotContainValue(Money.of(300)).doesNotContainValue(Money.ZERO);
        assertThat(result.baselineProvenance().asOf()).isEqualTo(java.time.Instant.parse("2026-09-01T00:00:00Z"));
        assertThat(result.baselineProvenance().modelVersion()).isEqualTo("revenue-v1-56d-8w-phi0.8");
        assertThatThrownBy(() -> result.baselineRevenue().add(Money.ZERO)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.baselineOperatingExpense().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"revenue", "cost", "expense", "missingExpense"})
    void missingDenominatorDoesNotInvalidateCompleteCash(String field) throws Exception {
        var body = body();
        if ("missingExpense".equals(field)) body.remove("baselineOperatingExpenseMonthly");
        else if ("expense".equals(field)) {
            row(body, "baselineOperatingExpenseMonthly", 4).put("dataStatus", "INCOMPLETE");
            row(body, "baselineOperatingExpenseMonthly", 4).remove("amount");
        } else {
            object(row(body, "monthlyBaseline", 4), "dataStatus").put(field, "INCOMPLETE");
            row(body, "monthlyBaseline", 4).remove(field);
        }
        var result = fetch(body);
        assertThat(new SimulationEngine().runMonthly(result.monthly()).months().getFirst().endingBalance()).isEqualTo(Money.of(150));
        if ("revenue".equals(field)) assertThat(result.baselineRevenue()).isNull();
        else assertThat(result.baselineRevenue()).hasSize(12);
        if (field.endsWith("Expense") || "expense".equals(field)) assertThat(result.baselineOperatingExpense()).isNull();
        else assertThat(result.baselineOperatingExpense()).hasSize(12);
    }

    @Test
    void actualRefundAndFutureModelVersionArePreserved() throws Exception {
        var body = body();
        row(body, "monthlyBaseline", 0).put("revenue", -10L);
        object(body, "forecastBasis").put("modelVersion", "future-approved-model");
        assertThat(fetch(body).baselineRevenue().getFirst()).isEqualTo(Money.of(-10));
    }

    @ParameterizedTest
    @ValueSource(strings = {"count", "order", "duplicate", "cashIncomplete", "cashMissing", "cashNegative",
            "cashFraction", "cashDecimal", "cashString", "cashBoolean", "cashOverflow", "sumOverflow",
            "firstTotal", "laterTotal", "actualMissing", "actualNegative", "openingMismatch", "statusMissing",
            "statusUnknown", "availableRevenueNull", "revenueFraction", "availableCostNull", "expenseCount",
            "expenseOrder", "expenseNull", "expenseState", "expenseIds", "duplicateComponent", "blankModel",
            "basisAsOf", "basisMonth", "missingBasis", "version", "versionId", "store", "confidence", "nullAssumptions"})
    void rejectsMalformedFrozenMonthlyContractWithoutPayloadInError(String mutation) {
        var body = body();
        var first = row(body, "monthlyBaseline", 0);
        switch (mutation) {
            case "count" -> ((List<?>) body.get("monthlyBaseline")).removeLast();
            case "order" -> first.put("month", "2026-10");
            case "duplicate" -> row(body, "monthlyBaseline", 1).put("month", "2026-09");
            case "cashIncomplete" -> object(first, "dataStatus").put("cash", "INCOMPLETE");
            case "cashMissing" -> first.remove("remainingCashIn");
            case "cashNegative" -> first.put("cashOut", -1L);
            case "cashFraction" -> first.put("remainingCashIn", 0.5d);
            case "cashDecimal" -> first.put("cashIn", new BigDecimal("50.0"));
            case "cashString" -> first.put("cashIn", "private-merchant-value");
            case "cashBoolean" -> first.put("cashIn", true);
            case "cashOverflow" -> first.put("cashIn", new BigInteger("9223372036854775808"));
            case "sumOverflow" -> first.put("remainingCashIn", Long.MAX_VALUE);
            case "firstTotal" -> first.put("cashIn", 70L);
            case "laterTotal" -> row(body, "monthlyBaseline", 1).put("cashOut", 1L);
            case "actualMissing" -> body.put("monthToDate", Map.of("monthStartBalance", 100L, "actualCashOut", 0L));
            case "actualNegative" -> body.put("monthToDate", Map.of("monthStartBalance", 100L, "actualCashIn", -20L, "actualCashOut", 0L));
            case "openingMismatch" -> body.put("currentCashBalance", 999L);
            case "statusMissing" -> first.remove("dataStatus");
            case "statusUnknown" -> object(first, "dataStatus").put("revenue", "UNKNOWN");
            case "availableRevenueNull" -> first.put("revenue", null);
            case "revenueFraction" -> first.put("revenue", 1.2d);
            case "availableCostNull" -> first.remove("cost");
            case "expenseCount" -> ((List<?>) body.get("baselineOperatingExpenseMonthly")).removeLast();
            case "expenseOrder" -> row(body, "baselineOperatingExpenseMonthly", 0).put("month", "2026-10");
            case "expenseNull" -> row(body, "baselineOperatingExpenseMonthly", 0).remove("amount");
            case "expenseState" -> row(body, "baselineOperatingExpenseMonthly", 0).put("dataStatus", "UNKNOWN");
            case "expenseIds" -> row(body, "baselineOperatingExpenseMonthly", 0).put("componentIds", List.of("missing"));
            case "duplicateComponent" -> body.put("costComponents", List.of(Map.of("componentId", "rent"), Map.of("componentId", "rent")));
            case "blankModel" -> object(body, "forecastBasis").put("modelVersion", " ");
            case "basisAsOf" -> object(body, "forecastBasis").put("asOf", "2026-09-01T00:00:01Z");
            case "basisMonth" -> object(body, "forecastBasis").put("baseMonth", "2026-08");
            case "missingBasis" -> body.remove("forecastBasis");
            case "version" -> body.put("versionNo", 19L);
            case "versionId" -> body.put("twinVersionId", 0L);
            case "store" -> body.put("storeId", 43L);
            case "confidence" -> first.put("confidence", "unknown");
            case "nullAssumptions" -> first.remove("assumptions");
            default -> throw new AssertionError(mutation);
        }
        assertThatThrownBy(() -> RestTwinSnapshotClient.toMonthlyProjectionInput(body, 42, 18, Money.of(5), LocalDate.of(2026, 9, 1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("FIN-I01 frozen monthly baseline is incomplete or invalid").hasNoCause();
    }

    @ParameterizedTest
    @ValueSource(strings = {"businessId", "storeId", "versionNo"})
    void httpRejectsWrongFrozenScope(String field) {
        var body = body();
        body.put(field, 999L);
        assertThatThrownBy(() -> fetch(body)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void seoulFirstDayAndLeapMonthControlTheFrozenTwelveMonthAxis() {
        var body = body();
        body.put("asOf", "2024-01-31T15:00:00Z");
        object(body, "forecastBasis").put("asOf", "2024-02-01T00:00:00+09:00");
        object(body, "forecastBasis").put("baseMonth", "2024-02");
        for (int i = 0; i < 12; i++) {
            String month = YearMonth.of(2024, 2).plusMonths(i).toString();
            row(body, "monthlyBaseline", i).put("month", month);
            row(body, "baselineOperatingExpenseMonthly", i).put("month", month);
        }
        var input = RestTwinSnapshotClient.toMonthlyProjectionInput(body, 42, 18, Money.of(5), LocalDate.of(2024, 2, 1));
        assertThat(input.entries().getFirst().date()).isEqualTo(LocalDate.of(2024, 2, 29));
        assertThat(input.coverageThrough()).isEqualTo(LocalDate.of(2025, 1, 31));
    }

    static Map<String, Object> body() {
        var body = new LinkedHashMap<String, Object>();
        body.put("businessId", 77L);
        body.put("storeId", 42L);
        body.put("versionNo", 18L);
        body.put("twinVersionId", 4417L);
        body.put("asOf", "2026-09-01T00:00:00Z");
        body.put("currentCashBalance", 120L);
        body.put("confidenceLevel", "HIGH");
        body.put("limitations", List.of());
        body.put("monthToDate", Map.of("monthStartBalance", 100L, "actualCashIn", 20L, "actualCashOut", 0L));
        body.put("forecastBasis", new LinkedHashMap<>(Map.of(
                "asOf", "2026-09-01T00:00:00Z", "baseMonth", "2026-09",
                "modelVersion", "revenue-v1-56d-8w-phi0.8", "assumptionVersion", "none",
                "sourceScope", "STORE_AND_SHARED_OBSERVED_POS",
                "dataQuality", Map.of("revenueCoverage", "AVAILABLE", "costCoverage", "AVAILABLE",
                        "cashCoverage", "AVAILABLE", "currentMonthComplete", true))));
        var months = new ArrayList<Map<String, Object>>();
        var expenses = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 12; i++) {
            String month = YearMonth.of(2026, 9).plusMonths(i).toString();
            months.add(new LinkedHashMap<>(Map.of("month", month, "revenue", 1000L,
                    "cost", 300L, "cashIn", i == 0 ? 50L : 30L, "cashOut", 0L,
                    "remainingCashIn", 30L, "remainingCashOut", 0L,
                    "dataStatus", new LinkedHashMap<>(Map.of("revenue", "AVAILABLE", "cost", "AVAILABLE", "cash", "AVAILABLE")),
                    "confidence", "HIGH", "assumptions", List.of())));
            expenses.add(new LinkedHashMap<>(Map.of("month", month, "amount", 200L,
                    "dataStatus", "AVAILABLE", "componentIds", List.of("rent"), "excludedComponentIds", List.of())));
        }
        body.put("monthlyBaseline", months);
        body.put("baselineOperatingExpenseMonthly", expenses);
        body.put("costComponents", List.of(Map.of("componentId", "rent", "driver", "FIXED", "category", "RENT", "amount", 200L, "source", "CONFIRMED")));
        body.put("recurringFlows", List.of(Map.of("flowId", "rent", "direction", "OUT", "category", "RENT",
                "amount", 3L, "dayOfMonth", 15, "effectiveFrom", "2026-01-01", "invalidDayPolicy", "LAST_CALENDAR_DAY")));
        body.put("expectedFlows", List.of(Map.of("flowId", "settlement", "direction", "IN", "category", "SALES",
                "amount", 7L, "expectedAt", "2026-09-10T00:00:00Z", "sourceType", "CARD_SETTLEMENT", "reconciliationStatus", "UNMATCHED")));
        return body;
    }

    @Test
    void frozenRemainingCashIsConsumedOnceAndLegacyFlowsAreNotAddedAgain() {
        var input = RestTwinSnapshotClient.toMonthlyProjectionInput(body(), 42, 18, Money.of(5), LocalDate.of(2026, 9, 1));
        var result = new SimulationEngine().runMonthly(input);
        assertThat(result.months().getFirst().endingBalance()).isEqualTo(Money.of(150));
        assertThat(result.months().getFirst().cashIn()).isEqualTo(Money.of(50));
        assertThat(result.months().getLast().endingBalance()).isEqualTo(Money.of(480));
        assertThat(input.coverageThrough()).isEqualTo(LocalDate.of(2027, 8, 31));
        assertThat(input.entries()).hasSize(24);
        assertThat(input.entries()).extracting(e -> e.eventId()).doesNotHaveDuplicates();
        var daily = RestTwinSnapshotClient.toDailyLedgerInput(body(), 42, 18, Money.of(5), LocalDate.of(2026, 9, 1));
        assertThat(daily.entries()).hasSize(2);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"UNKNOWN", "PENDING", "unmatched", "unsupported"})
    void dailyRejectsUnknownReconciliationBeforeUsingAnExpectedFlow(String state) {
        var body = body();
        var flow = new LinkedHashMap<String, Object>(Map.of("flowId", "settlement", "direction", "IN", "amount", 7L,
                "expectedAt", "2026-09-10T00:00:00Z", "sourceType", "CARD_SETTLEMENT"));
        if (state != null) flow.put("reconciliationStatus", state);
        body.put("expectedFlows", List.of(flow));
        assertThatThrownBy(() -> RestTwinSnapshotClient.toDailyLedgerInput(body, 42, 18, Money.of(5), LocalDate.of(2026, 9, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
