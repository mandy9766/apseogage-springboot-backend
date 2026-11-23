package com.ssafy.apseogage.financial.twin.domain;

import static com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineProjection.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

/** Builds forecast inputs only. Simulation owns balances and risk results. */
public final class ApprovedBaselineProjector {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Set<String> OPERATING = Set.of("MATERIAL_COST", "RENT", "PAYROLL", "UTILITY", "SUBSCRIPTION", "COMMISSION", "MARKETING", "OPERATING_COST");
    private static final Set<String> EVIDENCE_BLOCKERS = Set.of("AMBIGUOUS_DUPLICATE_POS_DAY_CHANNEL", "UNSUPPORTED_RECURRING_COST",
            "NO_VERIFIED_CASH_ACCOUNT", "CONFLICTING_MATERIAL_COST_ASSUMPTIONS");
    private static final Set<String> COST_EVIDENCE_BLOCKERS = Set.of("UNSUPPORTED_RECURRING_COST", "CONFLICTING_MATERIAL_COST_ASSUMPTIONS");
    private final RevenueForecaster forecaster;

    public ApprovedBaselineProjector() { this(new RevenueForecaster()); }
    public ApprovedBaselineProjector(RevenueForecaster forecaster) { this.forecaster = Objects.requireNonNull(forecaster); }

    public ApprovedBaselineProjection project(BaselineInput input, ApprovedBaselineAssumptions assumptions) {
        return project(input,assumptions,false);
    }
    public ApprovedBaselineProjection project(BaselineInput input, ApprovedBaselineAssumptions assumptions,boolean newlyApproved) {
        Objects.requireNonNull(input); Objects.requireNonNull(assumptions);
        LocalDate today = input.asOf().atZone(SEOUL).toLocalDate();
        YearMonth base = YearMonth.from(today);
        LocalDate end = base.plusMonths(11).atEndOfMonth();
        require(!assumptions.effectiveFrom().isAfter(base.atDay(1)) && !assumptions.effectiveTo().isBefore(end), "Approval does not cover twelve months");
        checkClosures(input, assumptions);
        var forecast = currentDay(forecaster.forecastDaily(input.asOf(), input.salesDays(), assumptions.revenue().seasonality(),
                assumptions.revenue().monthlyGrowthRate(), assumptions.revenue().confirmedClosedDates()), assumptions.revenue().currentDay(), today);
        var warnings = new LinkedHashSet<>(input.limitations());
        warnings.addAll(forecast.forecast().limitations());
        var blockers = new LinkedHashSet<String>();
        boolean currentDayKnown = assumptions.revenue().currentDay() != null && assumptions.revenue().currentDay().date().equals(today);
        boolean currentDayComplete = input.salesDays().stream().anyMatch(d -> d.date().equals(today) && !d.knownAt().isAfter(input.asOf()) && d.complete());
        boolean currentDayClosed = assumptions.revenue().confirmedClosedDates().contains(today);
        if (!currentDayKnown && !currentDayComplete && !currentDayClosed) blockers.add("CURRENT_DAY_REMAINDER_UNCONFIRMED");
        for (String limitation : input.limitations()) if (EVIDENCE_BLOCKERS.contains(limitation)) blockers.add(limitation);
        if (forecast.forecast().months().isEmpty()) blockers.add("NO_TRAINING_BASIS");
        if (input.cashBalanceCoverage() != Coverage.AVAILABLE) blockers.add("NO_VERIFIED_CASH_ACCOUNT");
        if (input.revenueCoverage() != Coverage.AVAILABLE && !assumptions.revenue().acceptedPartialHistory()) blockers.add("PARTIAL_HISTORY_NOT_ACCEPTED");
        if (input.revenueCoverage() != Coverage.AVAILABLE && assumptions.revenue().acceptedPartialHistory()) warnings.add("USER_ACCEPTED_PARTIAL_POS_HISTORY");
        checkConfirmations(assumptions.confirmations(), blockers);
        var accrualBlockers = new LinkedHashSet<String>();
        for (String limitation : input.limitations()) if (COST_EVIDENCE_BLOCKERS.contains(limitation)) accrualBlockers.add(limitation);
        var costs = validateCosts(input, assumptions, base, end, accrualBlockers);
        blockers.addAll(accrualBlockers);
        var actual = uniqueActual(input.actualCash());
        var ledger = new LinkedHashMap<String, FutureCash>();
        var cardLinks=HeldCardPaymentLinks.resolve(input,assumptions,forecast.forecast(),newlyApproved,blockers);
        schedules(input, assumptions, actual, today, ledger, blockers,cardLinks);
        receipts(forecast, assumptions, ledger, blockers);
        var monthlyCosts = new LinkedHashMap<YearMonth, CostMonth>();
        for (var month : forecast.forecast().months()) {
            money(month.revenue()); money(month.remainingRevenue());
            monthlyCosts.put(month.month(), costs(month.month(), month.revenue(), costs, assumptions, today, ledger, blockers,cardLinks));
        }
        boolean generatedCostPayment = costs.stream().anyMatch(c -> forecast.forecast().months().stream()
                .anyMatch(m -> ledger.containsKey("cost:" + c.id() + ":" + m.month())))
                || assumptions.otherPayments().stream().anyMatch(p -> p.replacesCostOccurrence()!=null
                    && cardLinks.acceptedPayments().contains(p.id()) && ledger.containsKey("payment:"+p.id()));
        boolean unexplainedOutflow = input.scheduledCash().stream().anyMatch(s -> "OUT".equals(s.direction())
                && s.reconciliation() == Reconciliation.UNMATCHED && ledger.containsKey(s.sourceKey())
                && assumptions.otherPayments().stream().noneMatch(p -> s.sourceKey().equals(p.replacesSourceKey())));
        if (generatedCostPayment && unexplainedOutflow) blockers.add("CASH_OUTFLOW_RELATION_UNCONFIRMED");
        var rows = ledger.values().stream().sorted(Comparator.comparing(FutureCash::dueDate).thenComparing(FutureCash::sourceKey)).toList();
        if (rows.stream().anyMatch(r -> r.dueDate().isAfter(end))) warnings.add("PAYMENTS_OUTSIDE_HORIZON");
        boolean ready = blockers.isEmpty();
        warnings.addAll(blockers);

        // Reuse frozen observation diagnostics; never ask the legacy assembler to compute a cash balance.
        var diagnosticInput = new BaselineInput(input.asOf(), input.businessId(), input.storeId(), input.currentCashBalance(), input.cashBalanceCoverage(),
                input.posObservations(), input.salesDays(), List.of(), input.assumptions(), input.settlementTerms(), List.copyOf(actual.values()), List.of(),
                input.revenueCoverage(), input.costCoverage(), Coverage.INCOMPLETE, input.completeCashMonths(), input.recurringPatternCount(), input.limitations());
        var observed = new BaselineAssembler().assemble(diagnosticInput, forecast.forecast());
        var oldBasis = observed.forecastBasis();
        var basis = new ForecastBasis(oldBasis.asOf(), oldBasis.baseMonth(), oldBasis.modelVersion(), "approved-schema-1",
                oldBasis.trainingPeriod(), oldBasis.model(), oldBasis.validation(), oldBasis.selectionReason(), "POS_ONLY",
                new DataQuality(input.revenueCoverage(), forecast.forecast().currentMonthComplete(), input.costCoverage(), input.cashCoverage()), List.copyOf(warnings),input.dataProvenance(),input.heldCardEvidence());
        var monthly = new ArrayList<MonthlyBaseline>();
        var expenses = new ArrayList<OperatingExpense>();
        var profits = new ArrayList<Profitability>();
        boolean costsReady = assumptions.confirmations().operatingCosts() != Confirmation.UNKNOWN
                && accrualBlockers.isEmpty();
        for (var sale : forecast.forecast().months()) {
            YearMonth month = sale.month();
            CostMonth amounts = monthlyCosts.get(month);
            Long cost = costsReady && amounts.complete() ? add(amounts.fixed(), amounts.variable()) : null;
            long remainingIn = 0, remainingOut = 0;
            for (var row : rows) if (YearMonth.from(row.dueDate()).equals(month)) {
                if ("IN".equals(row.direction())) remainingIn = add(remainingIn, row.amount());
                else remainingOut = add(remainingOut, row.amount());
            }
            long actualIn = month.equals(base) ? observed.diagnostic().actualCashIn() : 0;
            long actualOut = month.equals(base) ? observed.diagnostic().actualCashOut() : 0;
            // 이 경로는 무엇이 준비됐는지 이미 안다 — cost 는 costsReady && amounts.complete() 일 때만,
            // 현금은 blocker 가 없을 때만 계산된다. 상태를 입력의 값으로 적으면 금액은 있는데
            // INCOMPLETE 인 조합이 생겨 소비자가 계산된 금액을 버린다. 금액과 상태를 같은 근거로 적는다.
            Coverage costStatus = cost == null ? Coverage.INCOMPLETE : Coverage.AVAILABLE;
            Coverage cashStatus = ready ? Coverage.AVAILABLE : Coverage.INCOMPLETE;
            var status = new DataStatus(input.revenueCoverage(), costStatus, cashStatus);
            // 승인 경로도 같은 정의를 쓴다 — 예상 매출 − 예상 비용. 비용을 모르면 null 이다.
            // 순현금흐름은 음수일 수 있다 — 적자 달이 이 서비스의 정상 입력이다. sub() 는 money()
            // 를 타서 0 이상만 허용하므로, 비용이 매출보다 큰 달마다 Twin 생성 자체가 터졌다.
            // 바로 아래 operatingResult·contributionMargin 이 쓰는 signed() 와 같은 기준으로 맞춘다.
            Long netCashFlow = cost == null ? null : signed(Math.subtractExact(sale.revenue(), cost));
            monthly.add(new MonthlyBaseline(month.toString(), sale.revenue(), cost, netCashFlow, ready ? add(actualIn, remainingIn) : null,
                    ready ? add(actualOut, remainingOut) : null, ready ? remainingIn : null, ready ? remainingOut : null,
                    status, input.revenueCoverage() == Coverage.INCOMPLETE ? "LOW" : forecast.forecast().confidence(), amounts.included()));
            expenses.add(new OperatingExpense(month.toString(), cost, costStatus, amounts.included(), amounts.excluded()));
            profits.add(new Profitability(month.toString(), cost == null ? null : amounts.variable(),
                    cost == null ? null : signed(sale.revenue() - amounts.variable()), cost == null ? null : amounts.fixed(),
                    cost == null ? null : signed(sale.revenue() - cost), null));
        }
        var components = costs.stream().map(c -> new CostComponent(c.id(), c.driver(), c.category(), c.amount(), c.rate(),
                c.effectiveFrom(), c.effectiveTo(), "USER_APPROVED")).toList();
        return new ApprovedBaselineProjection(new BaselineProjection(basis, monthly.isEmpty() ? null : monthly, components, expenses, profits,
                observed.diagnostic()), rows, new Readiness(ready, ready, List.copyOf(warnings)));
    }

    private static RevenueForecaster.DailyForecast currentDay(RevenueForecaster.DailyForecast forecast, CurrentDay approved, LocalDate today) {
        if (approved == null || !approved.date().equals(today) || forecast.forecast().months().isEmpty()) return forecast;
        var days = forecast.days().stream().map(d -> d.date().equals(today)
                ? new RevenueForecaster.RevenueDay(d.date(), d.actualRevenue(), approved.remainingRevenue()) : d).toList();
        var months = new ArrayList<>(forecast.forecast().months());
        var month = months.getFirst();
        long remaining = 0;
        for (var day : days) if (YearMonth.from(day.date()).equals(month.month())) remaining = add(remaining, day.remainingRevenue());
        months.set(0, new RevenueForecaster.RevenueMonth(month.month(), Math.addExact(month.actualRevenue(), remaining), month.actualRevenue(), remaining));
        var f = forecast.forecast();
        var limitations = new LinkedHashSet<>(f.limitations());
        limitations.remove("CURRENT_DAY_FULL_DAY_APPROXIMATION");
        limitations.add("USER_APPROVED_CURRENT_DAY_REMAINDER");
        return new RevenueForecaster.DailyForecast(new RevenueForecaster.Forecast(months, f.modelVersion(), f.model(), "LOW", List.copyOf(limitations),
                f.currentMonthComplete(), f.trainingFrom(), f.trainingThrough(), f.validation(), f.selectionReason()), days);
    }

    private static void checkClosures(BaselineInput input, ApprovedBaselineAssumptions assumptions) {
        var currentDay = assumptions.revenue().currentDay();
        require(currentDay == null || currentDay.remainingRevenue() == 0
                || !assumptions.revenue().confirmedClosedDates().contains(currentDay.date()), "Closed day cannot have positive remaining revenue");
        for (LocalDate date : assumptions.revenue().confirmedClosedDates()) {
            boolean observed = input.posObservations().stream().anyMatch(p -> p.date().equals(date) && !p.knownAt().isAfter(input.asOf()));
            // 파일 기간에서 채운 0원 휴무(open=false)는 확인된 휴무와 같은 말이다 — 충돌이 아니다.
            boolean sales = input.salesDays().stream().anyMatch(p -> p.date().equals(date) && !p.knownAt().isAfter(input.asOf())
                    && (p.open() || p.revenue() != 0));
            require(!observed && !sales, "Approved closure conflicts with known POS observation");
        }
    }

    private static void checkConfirmations(Confirmations c, Set<String> blockers) {
        if (c.operatingCosts() == Confirmation.UNKNOWN) blockers.add("OPERATING_COSTS_UNKNOWN");
        if (c.receipts() == Confirmation.UNKNOWN) blockers.add("RECEIPTS_UNKNOWN");
        if (c.debtPayments() == Confirmation.UNKNOWN) blockers.add("DEBT_PAYMENTS_UNKNOWN");
        if (c.taxPayments() == Confirmation.UNKNOWN) blockers.add("TAX_PAYMENTS_UNKNOWN");
        if (c.otherPayments() == Confirmation.UNKNOWN) blockers.add("OTHER_PAYMENTS_UNKNOWN");
        if (c.cashScope() == Confirmation.UNKNOWN) blockers.add("CASH_SCOPE_UNKNOWN");
        if (c.reconciliation() == Confirmation.UNKNOWN) blockers.add("RECONCILIATION_UNKNOWN");
    }

    private static List<Cost> validateCosts(BaselineInput input, ApprovedBaselineAssumptions a, YearMonth base, LocalDate end, Set<String> blockers) {
        var recurring = new HashMap<String, CostComponent>();
        for (var c : input.costComponents()) if ("CONFIRMED_RECURRING".equals(c.source())) {
            require(recurring.putIfAbsent(c.componentId(), c) == null, "Duplicate recurring component");
        }
        var replaced = new HashSet<String>();
        for (var c : a.costs()) {
            if (!wholeMonths(c.effectiveFrom(), c.effectiveTo())) blockers.add("UNSUPPORTED_PARTIAL_COST_PERIOD:" + c.id());
            if (!OPERATING.contains(c.category())) blockers.add("UNSUPPORTED_COST_CATEGORY:" + c.id());
            if (c.effectiveFrom().isBefore(a.effectiveFrom()) || c.effectiveTo().isAfter(a.effectiveTo())) blockers.add("COST_OUTSIDE_APPROVAL_PERIOD:" + c.id());
            if (c.replacesRecurringPatternId() != null) {
                require(replaced.add(c.replacesRecurringPatternId()), "Recurring pattern replaced more than once");
                var original = recurring.get(c.replacesRecurringPatternId());
                if (original == null) blockers.add("MISSING_RECURRING_COST_LINK:" + c.id());
                else {
                    LocalDate first = original.effectiveFrom().isBefore(base.atDay(1)) ? base.atDay(1) : original.effectiveFrom();
                    LocalDate last = original.effectiveTo() == null || original.effectiveTo().isAfter(end) ? end : original.effectiveTo();
                    if (!last.isBefore(first) && (c.effectiveFrom().isAfter(first) || c.effectiveTo().isBefore(last)))
                        blockers.add("RECURRING_COST_REPLACEMENT_PERIOD_GAP:" + c.id());
                }
            }
        }
        for (var c : recurring.values()) if (!c.effectiveFrom().isAfter(end)
                && (c.effectiveTo() == null || !c.effectiveTo().isBefore(base.atDay(1))) && !replaced.contains(c.componentId()))
            blockers.add("UNLINKED_RECURRING_COST:" + c.componentId());
        if (input.recurringPatternCount() > recurring.size()) blockers.add("UNSUPPORTED_RECURRING_COST");
        return a.costs();
    }

    private static Map<String, ActualCash> uniqueActual(List<ActualCash> actual) {
        var result = new LinkedHashMap<String, ActualCash>();
        for (var row : actual) {
            money(row.amount());
            require("IN".equals(row.direction()) || "OUT".equals(row.direction()), "Invalid actual direction");
            var old = result.putIfAbsent(row.sourceKey(), row);
            require(old == null || old.equals(row), "Conflicting actual cash source");
        }
        return result;
    }

    private static void schedules(BaselineInput input, ApprovedBaselineAssumptions assumptions, Map<String, ActualCash> actual,
            LocalDate today, Map<String, FutureCash> ledger, Set<String> blockers,HeldCardPaymentLinks.Links cardLinks) {
        var schedules = new LinkedHashMap<String, ScheduledCash>();
        for (var row : input.scheduledCash()) {
            money(row.amount());
            var old = schedules.putIfAbsent(row.sourceKey(), row);
            require(old == null || old.equals(row), "Conflicting scheduled cash source");
        }
        var replacements = new HashMap<String, Payment>();
        for (var payment : assumptions.otherPayments()) if (payment.replacesSourceKey() != null) {
            require(replacements.putIfAbsent(payment.replacesSourceKey(), payment) == null, "Cash source replaced more than once");
            var source = schedules.get(payment.replacesSourceKey());
            require(source != null, "Missing replacement cash source");
            require("OUT".equals(source.direction()) && source.reconciliation() != Reconciliation.MATCHED
                    && !actual.containsKey(source.sourceKey()), "Replacement conflicts with existing paid cash");
        }
        for (var row : schedules.values()) {
            if (replacements.containsKey(row.sourceKey()) || row.reconciliation() == Reconciliation.MATCHED) continue;
            if (actual.containsKey(row.sourceKey())) { blockers.add("ACTUAL_SCHEDULE_RECONCILIATION_CONFLICT"); continue; }
            if (row.reconciliation() == Reconciliation.UNKNOWN || !row.pendingAt(input.asOf())) {
                blockers.add("UNRESOLVED_SCHEDULE:" + row.sourceKey()); continue;
            }
            put(ledger, new FutureCash(row.sourceKey(), row.dueAt().atZone(SEOUL).toLocalDate(), row.direction(), row.amount(), "SCHEDULED"));
        }
        for (var payment : assumptions.otherPayments()) {
            if(payment.heldCardEvidenceKey()!=null && !cardLinks.acceptedPayments().contains(payment.id())) continue;
            if (payment.state() == PaymentState.PAID) continue;
            if (payment.state() == PaymentState.UNKNOWN || payment.dueDate().isBefore(today)) {
                blockers.add("UNRESOLVED_PAYMENT:" + payment.id()); continue;
            }
            put(ledger, new FutureCash(payment.replacesSourceKey() == null ? "payment:" + payment.id() : payment.replacesSourceKey(),
                    payment.dueDate(), "OUT", payment.amount(), payment.category().name()));
        }
    }

    private static void receipts(RevenueForecaster.DailyForecast forecast, ApprovedBaselineAssumptions a,
            Map<String, FutureCash> ledger, Set<String> blockers) {
        if (a.confirmations().receipts() == Confirmation.NONE && forecast.days().stream().anyMatch(d -> d.remainingRevenue() > 0))
            blockers.add("NO_RECEIPT_TERMS_FOR_FORECAST_REVENUE");
        if (a.confirmations().receipts() != Confirmation.CONFIRMED) return;
        var terms = a.receipts().stream().sorted(Comparator.comparing(ReceiptTerm::id)).toList();
        for (var day : forecast.days()) {
            if (day.remainingRevenue() == 0) continue;
            long gross = money(day.remainingRevenue());
            var parts = new ArrayList<Allocation>();
            long floorSum = 0;
            for (var term : terms) {
                BigDecimal exact = BigDecimal.valueOf(gross).multiply(term.share());
                long floor = exact.setScale(0, RoundingMode.DOWN).longValueExact();
                parts.add(new Allocation(term, floor, exact.subtract(BigDecimal.valueOf(floor))));
                floorSum = add(floorSum, floor);
            }
            parts.sort(Comparator.comparing(Allocation::remainder).reversed().thenComparing(p -> p.term().id()));
            long extra = gross - floorSum;
            for (int i = 0; i < parts.size(); i++) {
                var part = parts.get(i);
                long allocated = part.floor() + (i < extra ? 1 : 0);
                long net = allocated - won(BigDecimal.valueOf(allocated).multiply(part.term().feeRate()));
                put(ledger, new FutureCash("revenue:" + day.date() + ":" + part.term().id(), day.date().plusDays(part.term().delayDays()), "IN", net, "SALES"));
            }
        }
    }

    private static CostMonth costs(YearMonth month, long revenue, List<Cost> costs, ApprovedBaselineAssumptions a,
            LocalDate today, Map<String, FutureCash> ledger, Set<String> blockers,HeldCardPaymentLinks.Links cardLinks) {
        long fixed = 0, variable = 0;
        var included = new ArrayList<String>(); var excluded = new ArrayList<String>();
        boolean complete = true;
        BigDecimal withheld = BigDecimal.ZERO;
        for (var c : costs) {
            if (c.effectiveFrom().isAfter(month.atEndOfMonth()) || c.effectiveTo().isBefore(month.atDay(1))) continue;
            if (!wholeMonths(c.effectiveFrom(), c.effectiveTo()) || !OPERATING.contains(c.category())) {
                complete = false; excluded.add(c.id()); continue;
            }
            included.add(c.id());
            long amount = c.driver() == Driver.FIXED ? c.amount() : won(BigDecimal.valueOf(revenue).multiply(c.rate()));
            if (c.driver() == Driver.FIXED) fixed = add(fixed, amount); else variable = add(variable, amount);
            if (c.cashTreatment() == CashTreatment.WITHHELD_FROM_REVENUE) { withheld = withheld.add(c.rate()); continue; }
            if(cardLinks.replacedOccurrences().contains("cost:"+c.id()+":"+month)) continue;
            YearMonth dueMonth = month.plusMonths(c.paymentMonthOffset());
            LocalDate due = dueMonth.atDay(Math.min(c.paymentDay(), dueMonth.lengthOfMonth()));
            if (month.equals(YearMonth.from(today))) {
                if (c.currentMonthPayment() == PaymentState.PAID) continue;
                if (c.currentMonthPayment() == PaymentState.UNKNOWN || due.isBefore(today)) {
                    blockers.add("UNRESOLVED_CURRENT_COST_PAYMENT:" + c.id()); continue;
                }
            }
            put(ledger, new FutureCash("cost:" + c.id() + ":" + month, due, "OUT", amount, c.category()));
        }
        BigDecimal fees = a.receipts().stream().map(t -> t.share().multiply(t.feeRate())).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (withheld.compareTo(fees) != 0) { complete = false; blockers.add("COMMISSION_PERIOD_COVERAGE_MISSING:" + month); }
        return new CostMonth(variable, fixed, complete, included, excluded);
    }

    private static void put(Map<String, FutureCash> rows, FutureCash row) { require(rows.putIfAbsent(row.sourceKey(), row) == null, "Duplicate forecast cash source"); }
    private static long won(BigDecimal value) { return money(value.setScale(0, RoundingMode.HALF_UP).longValueExact()); }
    private static long add(long first, long second) { return money(Math.addExact(first, second)); }
    private static long sub(long first, long second) { return money(Math.subtractExact(first, second)); }
    private static long signed(long value) { require(value >= -MAX_SAFE_AMOUNT && value <= MAX_SAFE_AMOUNT, "Signed result exceeds safe integer range"); return value; }
    private record Allocation(ReceiptTerm term, long floor, BigDecimal remainder) { }
    private record CostMonth(long variable, long fixed, boolean complete, List<String> included, List<String> excluded) { }
}
