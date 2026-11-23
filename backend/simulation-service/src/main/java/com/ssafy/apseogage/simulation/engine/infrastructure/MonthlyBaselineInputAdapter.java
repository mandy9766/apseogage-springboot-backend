package com.ssafy.apseogage.simulation.engine.infrastructure;

import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.BaselineProvenance;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validates frozen FIN-I01 aggregates without importing Financial domain or reforecasting. */
final class MonthlyBaselineInputAdapter {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    record Adapted(MonthlyProjectionInput monthly, List<Money> revenue,
            Map<YearMonth, Money> operatingExpense, BaselineProvenance provenance) {}

    static Adapted adapt(Map<String, Object> body, long storeId, long version, Money reserve, LocalDate baseDate) {
        try {
            return validate(body, storeId, version, reserve, baseDate);
        } catch (RuntimeException malformed) {
            // Neither nested causes nor parsed values may expose the response payload.
            throw new IllegalArgumentException("FIN-I01 frozen monthly baseline is incomplete or invalid");
        }
    }

    private static Adapted validate(Map<String, Object> body, long storeId, long version, Money reserve, LocalDate baseDate) {
        long versionId = integer(body.get("twinVersionId"));
        require(versionId > 0 && integer(body.get("businessId")) > 0);
        require(integer(body.get("storeId")) == storeId && integer(body.get("versionNo")) == version);
        Instant asOf = Instant.parse(string(body.get("asOf")));
        require(asOf.atZone(KST).toLocalDate().equals(baseDate));
        YearMonth baseMonth = YearMonth.from(baseDate);
        Map<?, ?> basis = object(body.get("forecastBasis"));
        require(Instant.parse(string(basis.get("asOf"))).equals(asOf));
        require(baseMonth.toString().equals(string(basis.get("baseMonth"))));
        var provenance = new BaselineProvenance(asOf, string(basis.get("modelVersion")),
                string(basis.get("assumptionVersion")), string(basis.get("sourceScope")));
        Map<?, ?> quality = object(basis.get("dataQuality"));
        boolean revenueReady = available(quality.get("revenueCoverage"));
        available(quality.get("costCoverage"));
        require(available(quality.get("cashCoverage")));
        require(quality.get("currentMonthComplete") instanceof Boolean);
        var mtd = object(body.get("monthToDate"));
        long start = integer(mtd.get("monthStartBalance"));
        long actualIn = nonnegative(mtd.get("actualCashIn"));
        long actualOut = nonnegative(mtd.get("actualCashOut"));
        long current = integer(body.get("currentCashBalance"));
        require(Math.subtractExact(Math.addExact(start, actualIn), actualOut) == current);

        List<?> rows = array(body.get("monthlyBaseline"));
        require(rows.size() == 12);
        List<Money> revenue = new ArrayList<>();
        List<CashflowEntry> entries = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            YearMonth month = baseMonth.plusMonths(i);
            Map<?, ?> row = object(rows.get(i));
            require(month.toString().equals(string(row.get("month"))));
            confidence(row.get("confidence"));
            strings(row.get("assumptions"));
            Map<?, ?> states = object(row.get("dataStatus"));
            boolean rowRevenueReady = available(states.get("revenue"));
            boolean costReady = available(states.get("cost"));
            require(available(states.get("cash")));
            Long revenueAmount = amount(row.get("revenue"), rowRevenueReady);
            amount(row.get("cost"), costReady);
            revenueReady &= rowRevenueReady;
            if (rowRevenueReady) revenue.add(Money.of(revenueAmount));
            long cashIn = nonnegative(row.get("cashIn"));
            long cashOut = nonnegative(row.get("cashOut"));
            long remainingIn = nonnegative(row.get("remainingCashIn"));
            long remainingOut = nonnegative(row.get("remainingCashOut"));
            require(Math.addExact(i == 0 ? actualIn : 0, remainingIn) == cashIn);
            require(Math.addExact(i == 0 ? actualOut : 0, remainingOut) == cashOut);
            String id = "baseline:" + versionId + ":" + month + ":";
            entries.add(new CashflowEntry(month.atEndOfMonth(), Money.of(remainingIn),
                    CashflowEntry.Origin.EXPECTED, id + "IN", "BASELINE_MONTHLY", null));
            entries.add(new CashflowEntry(month.atEndOfMonth(), Money.of(-remainingOut),
                    CashflowEntry.Origin.EXPECTED, id + "OUT", "BASELINE_MONTHLY", null));
        }
        Map<YearMonth, Money> expense = expenses(body, baseMonth);
        String confidence = confidence(body.get("confidenceLevel"));
        List<String> limitations = RestTwinSnapshotClient.withReserveAmbiguity(strings(body.get("limitations")), reserve);
        var monthly = new MonthlyProjectionInput(storeId, version, baseDate, baseDate, Money.of(current),
                Money.of(start), Money.of(actualIn), Money.of(actualOut), reserve, null,
                baseMonth.plusMonths(11).atEndOfMonth(), confidence, limitations, entries);
        return new Adapted(monthly, revenueReady ? List.copyOf(revenue) : null, expense, provenance);
    }

    private static Map<YearMonth, Money> expenses(Map<String, Object> body, YearMonth baseMonth) {
        return expenses(body, baseMonth, false);
    }

    static Map<YearMonth, Money> expenses(Map<String, Object> body, YearMonth baseMonth, boolean approved) {
        if (body.get("baselineOperatingExpenseMonthly") == null) return null;
        Set<String> componentIds = new HashSet<>();
        for (Object raw : array(body.get("costComponents"))) {
            Map<?, ?> component = object(raw);
            require(componentIds.add(string(component.get("componentId"))));
        }
        List<?> rows = array(body.get("baselineOperatingExpenseMonthly"));
        require(rows.size() == 12);
        boolean ready = true;
        Map<YearMonth, Money> result = new LinkedHashMap<>();
        for (int i = 0; i < 12; i++) {
            YearMonth month = baseMonth.plusMonths(i);
            Map<?, ?> row = object(rows.get(i));
            require(month.toString().equals(string(row.get("month"))));
            boolean rowReady = available(row.get("dataStatus"));
            if (approved && row.get("amount") != null) rowReady = true;
            Long amount = amount(row.get("amount"), rowReady);
            List<String> included = strings(row.get("componentIds"));
            List<String> excluded = strings(row.get("excludedComponentIds"));
            Set<String> ids = new HashSet<>();
            for (String id : included) require(ids.add(id) && componentIds.contains(id));
            for (String id : excluded) require(ids.add(id) && componentIds.contains(id));
            ready &= rowReady;
            if (rowReady) result.put(month, Money.of(amount));
        }
        return ready ? Map.copyOf(result) : null;
    }

    static long integer(Object value) {
        if (value instanceof Integer i) return i.longValue();
        if (value instanceof Long l) return l;
        if (value instanceof BigInteger i) return i.longValueExact();
        throw new IllegalArgumentException("FIN-I01 requires an exact long integer");
    }

    private static long nonnegative(Object value) {
        long amount = integer(value);
        require(amount >= 0);
        return amount;
    }

    private static Long amount(Object value, boolean required) {
        if (value == null) {
            require(!required);
            return null;
        }
        return integer(value);
    }

    private static boolean available(Object value) {
        require("AVAILABLE".equals(value) || "INCOMPLETE".equals(value));
        return "AVAILABLE".equals(value);
    }

    private static String confidence(Object value) {
        require("HIGH".equals(value) || "MEDIUM".equals(value) || "LOW".equals(value));
        return (String) value;
    }

    private static String string(Object value) {
        require(value instanceof String && !((String) value).isBlank());
        return (String) value;
    }

    private static List<String> strings(Object value) {
        return array(value).stream().map(MonthlyBaselineInputAdapter::string).toList();
    }

    private static Map<?, ?> object(Object value) {
        require(value instanceof Map);
        return (Map<?, ?>) value;
    }

    private static List<?> array(Object value) {
        require(value instanceof List);
        return (List<?>) value;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("FIN-I01 monthly contract violation");
    }
}
