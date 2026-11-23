package com.ssafy.apseogage.financial.twin.domain;

import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

/** Pure won arithmetic over explicit evidence. No implicit payment terms or coverage. */
public final class BaselineAssembler {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Set<String> OPERATING = Set.of("MATERIAL_COST", "RENT", "PAYROLL", "UTILITY", "SUBSCRIPTION", "COMMISSION", "MARKETING", "OPERATING_COST");
    private static final Set<String> NON_OPERATING = Set.of("LOAN", "LOAN_PRINCIPAL", "TAX", "INTERNAL_TRANSFER", "EQUIPMENT", "FACILITY_EQUIPMENT");

    public BaselineProjection assemble(BaselineInput input, RevenueForecaster.Forecast revenue) {
        YearMonth base = YearMonth.from(input.asOf().atZone(SEOUL));
        var limitations = new LinkedHashSet<>(input.limitations());
        limitations.addAll(revenue.limitations());
        var basis = new ForecastBasis(input.asOf(), base.toString(), revenue.modelVersion(),
                assumptionVersion(input),
                new TrainingPeriod(revenue.trainingFrom(), revenue.trainingThrough()), revenue.model(), revenue.validation(),
                revenue.selectionReason(), input.storeId() == null ? "BUSINESS_ALL_OBSERVED_POS" : "STORE_AND_SHARED_OBSERVED_POS",
                new DataQuality(input.revenueCoverage(), revenue.currentMonthComplete(), input.costCoverage(), input.cashCoverage()), List.copyOf(limitations),input.dataProvenance(),input.heldCardEvidence());
        var diagnostic = diagnostic(input, base);
        var months = new ArrayList<MonthlyBaseline>();
        var denominator = new ArrayList<OperatingExpense>();
        var profitability = new ArrayList<Profitability>();
        var cash = new LinkedHashMap<String, ScheduledCash>();
        for (var row : input.scheduledCash()) {
            var previous = cash.putIfAbsent(row.sourceKey(), row);
            if (previous != null && !previous.equals(row)) throw new IllegalArgumentException("Conflicting cash source");
        }
        boolean cashComplete = input.cashCoverage() == Coverage.AVAILABLE && input.cashBalanceCoverage() == Coverage.AVAILABLE
                && cash.values().stream().noneMatch(c -> c.reconciliation() == Reconciliation.UNKNOWN
                        || c.reconciliation() == Reconciliation.UNMATCHED && c.amount() > 0 && !c.pendingAt(input.asOf()));
        Long balance = cashComplete ? input.currentCashBalance() : null;
        for (var sale : revenue.months()) {
            YearMonth month = sale.month();
            var included = new ArrayList<String>();
            var excluded = new ArrayList<String>();
            long variable = 0, fixed = 0;
            // "계산할 수 있는가" 와 "전부 아는가" 를 나눠 둔다.
            // 합칠 항목이 하나라도 있으면 금액은 보여주되, 출처가 완전성을 진술하지 않았거나
            // 버려진 항목이 있으면 dataStatus 를 INCOMPLETE 로 남겨 화면이 경고할 수 있게 한다.
            // 비용이 적게 잡힐수록 순현금흐름이 좋게 나온다 — 위험을 감추는 방향이라
            // 숫자와 불완전 표시를 반드시 함께 내보낸다 (FR-TWIN-008).
            boolean costsComplete = input.costCoverage() == Coverage.AVAILABLE && input.revenueCoverage() == Coverage.AVAILABLE;
            boolean anyUsableCost = false;
            for (var component : input.costComponents()) {
                if (component.effectiveFrom().isAfter(month.atEndOfMonth())
                        || component.effectiveTo() != null && component.effectiveTo().isBefore(month.atDay(1))) continue;
                if (component.category() == null || !OPERATING.contains(component.category())) {
                    excluded.add(component.componentId());
                    if (component.category() == null || !NON_OPERATING.contains(component.category())) costsComplete=false;
                    continue;
                }
                included.add(component.componentId());
                if (component.effectiveFrom().isAfter(month.atDay(1))
                        || component.effectiveTo() != null && component.effectiveTo().isBefore(month.atEndOfMonth())) {
                    costsComplete = false; continue; // Accrual proration is not an approved policy.
                }
                if (!("USER_APPROVED".equals(component.source()) || "CONFIRMED_RECURRING".equals(component.source()))) {
                    costsComplete = false; continue;
                }
                anyUsableCost = true;
                if (component.driver() == Driver.REVENUE) variable = Math.addExact(variable, won(BigDecimal.valueOf(sale.revenue()).multiply(component.rate())));
                else fixed = Math.addExact(fixed, component.amount());
            }
            // 쓸 수 있는 비용 항목이 하나도 없으면 "완전히 확인했다" 고 말할 수 없다.
            // costsComplete 는 coverage 만 보고 정해지는데 cost 는 항목 유무로 정해져서 둘이 어긋났다.
            // 그대로 두면 dataStatus 는 AVAILABLE 인데 금액은 null 인 모순이 나가고,
            // 아래 운영손익이 그 null 을 long 으로 언박싱하며 NPE 로 터진다.
            if (!anyUsableCost) costsComplete = false;
            // 항목이 0건이면 null 이다. 0원 을 쓰면 "비용이 없다" 는 거짓이 된다.
            Long cost = anyUsableCost ? Math.addExact(variable, fixed) : null;
            Long netCashFlow = cost == null || sale.revenue() == 0L && cost == 0L ? null : Math.subtractExact(sale.revenue(), cost);
            long remainingIn = 0, remainingOut = 0;
            for (var flow : cash.values()) {
                if (flow.reconciliation() != Reconciliation.UNMATCHED || !flow.pendingAt(input.asOf())
                        || !YearMonth.from(flow.dueAt().atZone(SEOUL)).equals(month)) continue;
                if ("IN".equals(flow.direction())) remainingIn = Math.addExact(remainingIn, flow.amount());
                else remainingOut = Math.addExact(remainingOut, flow.amount());
            }
            Long cashIn = null, cashOut = null;
            if (cashComplete) {
                cashIn = Math.addExact(remainingIn, month.equals(base) ? diagnostic.actualCashIn() : 0);
                cashOut = Math.addExact(remainingOut, month.equals(base) ? diagnostic.actualCashOut() : 0);
                balance = Math.subtractExact(Math.addExact(balance, remainingIn), remainingOut);
            }
            var status = new DataStatus(input.revenueCoverage(), costsComplete ? Coverage.AVAILABLE : Coverage.INCOMPLETE,
                    cashComplete ? Coverage.AVAILABLE : Coverage.INCOMPLETE);
            months.add(new MonthlyBaseline(month.toString(), sale.revenue(), cost, netCashFlow, cashIn, cashOut,
                    cashComplete ? remainingIn : null, cashComplete ? remainingOut : null, status, revenue.confidence(), included));
            denominator.add(new OperatingExpense(month.toString(), cost, status.cost(), included, excluded));
            profitability.add(new Profitability(month.toString(), costsComplete ? variable : null,
                    costsComplete ? Math.subtractExact(sale.revenue(), variable) : null, costsComplete ? fixed : null,
                    costsComplete ? Math.subtractExact(sale.revenue(), cost) : null, balance));
        }
        return new BaselineProjection(basis, months.isEmpty() ? null : months, input.costComponents(), denominator, profitability, diagnostic);
    }

    /** Observed diagnostics only; does not recalculate forecasts or approved assumptions. */
    public Diagnostic diagnostic(BaselineInput input) {
        return diagnostic(input, YearMonth.from(input.asOf().atZone(SEOUL)));
    }

    private Diagnostic diagnostic(BaselineInput input, YearMonth base) {
        var analyzed = new ArrayList<ActualMonth>();
        var completed = new ArrayList<ActualMonth>();
        for (int i = 11; i >= 0; i--) analyzed.add(actualMonth(input, base.minusMonths(i)));
        for (int i = 12; i >= 1; i--) completed.add(actualMonth(input, base.minusMonths(i)));
        long sumIn = 0, sumOut = 0; int count = 0, transactions = 0, unclassified = 0;
        // 평균은 completed(= base-12 .. base-1) 로 낸다. analyzed 는 끝이 이번 달이라
        // 거기서 이번 달을 빼면 11개월만 남는다. 12개월 평균이 필요하므로 완결된 12칸을 쓴다.
        // analyzed 는 화면의 "분석 기간" 표시용으로 그대로 둔다 (계약이 둘을 구분한다).
        var eligible = new HashSet<YearMonth>();
        for (var month : completed) {
            if (month.dataStatus() == Coverage.AVAILABLE) {
                sumIn = Math.addExact(sumIn, month.cashIn()); sumOut = Math.addExact(sumOut, month.cashOut()); count++;
                eligible.add(YearMonth.parse(month.month()));
            }
        }
        Instant start = base.minusMonths(11).atDay(1).atStartOfDay(SEOUL).toInstant();
        // 분류별 집계는 월평균 유출과 **같은 완결 월 창**을 쓴다. 그래서 각 분류의 월평균을 더하면
        // monthlyAverageCashOut 이 된다 (원 단위 반올림 오차 제외). 창이 다르면 화면이 "나가는 돈을
        // 카테고리로 나눈 것" 이라고 말할 수 없다. transactionCount 의 분석 기간 창과 구분한다.
        var outByCategory = new LinkedHashMap<String, long[]>();
        for (var row : input.actualCash()) {
            boolean inAnalysis = !row.occurredAt().isBefore(start) && !row.occurredAt().isAfter(input.asOf());
            // 저장되는 미분류 값은 'UNKNOWN' 이다. 'UNCLASSIFIED' 만 보면 한 건도 세지 않아
            // 미분류가 225건인데 화면이 "확인할 거래 0건" 을 띄운다 (2026-09-21 운영 실측).
            // TransactionListReader · AnomalyEvidenceReader 와 같은 기준을 쓴다.
            boolean unknown = row.category() == null || "UNKNOWN".equals(row.category())
                    || "UNCLASSIFIED".equals(row.category());
            if (inAnalysis) {
                transactions = Math.incrementExact(transactions);
                if (unknown) unclassified = Math.incrementExact(unclassified);
            }
            if ("IN".equals(row.direction()) || row.occurredAt().isAfter(input.asOf())
                    || !eligible.contains(YearMonth.from(row.occurredAt().atZone(SEOUL)))) continue;
            // 미분류를 다른 분류에 섞지 않는다. 한 칸으로 모아 그대로 낸다 — 빼면 분모가 조용히 줄어
            // 남은 분류의 비중이 부풀려진다.
            var slot = outByCategory.computeIfAbsent(unknown ? "UNKNOWN" : row.category(), key -> new long[2]);
            slot[0] = Math.addExact(slot[0], row.amount()); slot[1] = Math.incrementExact(slot[1]);
        }
        // 금액 내림차순, 같으면 이름 순. FE 가 정렬하지 않으며 같은 Twin 버전에서 순서가 흔들리지 않는다.
        final int months = count;
        var byCategory = months == 0 ? null : outByCategory.entrySet().stream()
                .map(e -> new CategoryAmount(e.getKey(),
                        won(BigDecimal.valueOf(e.getValue()[0]).divide(BigDecimal.valueOf(months), 24, RoundingMode.HALF_UP)),
                        (int) e.getValue()[1]))
                .sorted(Comparator.comparingLong(CategoryAmount::monthlyAverage).reversed()
                        .thenComparing(CategoryAmount::category))
                .toList();
        var current = analyzed.getLast();
        return new Diagnostic(start, input.asOf(), transactions, input.recurringPatternCount(), unclassified,
                current.cashIn(), current.cashOut(), current.netCashFlow(), count == 0 ? null : won(BigDecimal.valueOf(sumIn).divide(BigDecimal.valueOf(count), 24, RoundingMode.HALF_UP)),
                count == 0 ? null : won(BigDecimal.valueOf(sumOut).divide(BigDecimal.valueOf(count), 24, RoundingMode.HALF_UP)),
                // 두 평균을 각각 반올림한 뒤 빼면 참값과 1원 어긋난다. 합계 차이를 한 번만 반올림한다.
                count == 0 ? null : won(BigDecimal.valueOf(Math.subtractExact(sumIn, sumOut)).divide(BigDecimal.valueOf(count), 24, RoundingMode.HALF_UP)),
                count, byCategory,
                input.currentCashBalance(), input.cashBalanceCoverage(), null, null, null, analyzed, completed);
    }

    private ActualMonth actualMonth(BaselineInput input, YearMonth month) {
        long in = 0, out = 0;
        for (var cash : input.actualCash()) {
            if (cash.occurredAt().isAfter(input.asOf()) || !YearMonth.from(cash.occurredAt().atZone(SEOUL)).equals(month)) continue;
            if ("IN".equals(cash.direction())) in = Math.addExact(in, cash.amount());
            else out = Math.addExact(out, cash.amount());
        }
        return new ActualMonth(month.toString(), in, out, Math.subtractExact(in, out),
                input.completeCashMonths().contains(month) ? Coverage.AVAILABLE : Coverage.INCOMPLETE);
    }
    private static long won(BigDecimal amount) { return amount.setScale(0, RoundingMode.HALF_UP).longValueExact(); }
    private static String assumptionVersion(BaselineInput input) {
        if (input.assumptions().isEmpty() && input.settlementTerms().isEmpty()) return "none";
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            return "sha256:"+HexFormat.of().formatHex(digest.digest((input.assumptions()+"/"+input.settlementTerms())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) { throw new IllegalStateException("SHA-256 required",unavailable); }
    }
}
