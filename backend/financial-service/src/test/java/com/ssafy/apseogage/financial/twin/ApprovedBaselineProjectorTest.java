package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ApprovedBaselineProjectorTest {
    private final ApprovedBaselineProjector projector = new ApprovedBaselineProjector();
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    @Test void unknownConfirmationsNeverBecomeReady() {
        var f = new Fixture();
        f.confirmations = new Confirmations(Confirmation.UNKNOWN, Confirmation.UNKNOWN, Confirmation.UNKNOWN,
                Confirmation.UNKNOWN, Confirmation.UNKNOWN, Confirmation.UNKNOWN, Confirmation.UNKNOWN);
        var result = f.project();
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.readiness().daily()).isFalse();
        assertThat(result.projection().monthlyBaseline().getFirst().cost()).isNull();
    }

    /**
     * 금액과 상태가 어긋나지 않는다.
     *
     * <p>고치기 전에는 월별 상태를 {@code input.costCoverage()}·{@code input.cashCoverage()} 로 적었다.
     * 그 값은 운영 경로에서 항상 {@code INCOMPLETE} 라, <b>이 경로가 실제로 계산해 낸 금액이</b>
     * 화면에서 "미제공" 으로 버려졌다 — 소비자({@code rippleBasis.usableAmount})는 금액보다
     * 상태를 먼저 본다. 이 경로는 무엇이 준비됐는지 이미 알고 있으므로 그 값을 그대로 적는다.
     */
    @Test void monthlyStatusMatchesWhetherTheAmountWasComputed() {
        var result = new Fixture().project();
        var months = result.projection().monthlyBaseline();
        var expenses = result.projection().baselineOperatingExpenseMonthly();
        assertThat(months).isNotEmpty();
        for (int i = 0; i < months.size(); i++) {
            var month = months.get(i);
            assertThat(month.dataStatus().cost())
                    .isEqualTo(month.cost() == null ? Coverage.INCOMPLETE : Coverage.AVAILABLE);
            assertThat(month.dataStatus().cash())
                    .isEqualTo(month.cashIn() == null ? Coverage.INCOMPLETE : Coverage.AVAILABLE);
            assertThat(expenses.get(i).dataStatus()).isEqualTo(month.dataStatus().cost());
        }
        // 입력이 INCOMPLETE 여도 계산된 달은 AVAILABLE 이다 — 입력 값을 그대로 베끼지 않는다는 증거.
        assertThat(months.get(1).cost()).isNotNull();
        assertThat(months.get(1).dataStatus().cost()).isEqualTo(Coverage.AVAILABLE);
        assertThat(expenses.get(1).dataStatus()).isEqualTo(Coverage.AVAILABLE);
    }

    /** 막힌 승인은 금액을 만들지 않고, 상태도 그 사실을 그대로 말한다. */
    @Test void blockedApprovalReportsIncompleteInsteadOfAnAmount() {
        var f = new Fixture();
        f.confirmations = new Confirmations(Confirmation.UNKNOWN, Confirmation.UNKNOWN, Confirmation.UNKNOWN,
                Confirmation.UNKNOWN, Confirmation.UNKNOWN, Confirmation.UNKNOWN, Confirmation.UNKNOWN);
        var result = f.project();
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.projection().monthlyBaseline()).allSatisfy(month -> {
            assertThat(month.cost()).isNull();
            assertThat(month.dataStatus().cost()).isEqualTo(Coverage.INCOMPLETE);
            assertThat(month.cashIn()).isNull();
            assertThat(month.dataStatus().cash()).isEqualTo(Coverage.INCOMPLETE);
        });
        assertThat(result.projection().baselineOperatingExpenseMonthly())
                .allSatisfy(expense -> assertThat(expense.dataStatus()).isEqualTo(Coverage.INCOMPLETE));
    }

    @Test void literalGoldenForecastHasDistinctProfitAndRemainingCash() {
        var result = new Fixture().project();
        var november = result.projection().monthlyBaseline().get(1);
        assertThat(november.revenue()).isEqualTo(30_000L);
        assertThat(november.cost()).isEqualTo(11_000L);
        assertThat(result.projection().profitabilityMonthly().get(1).variableCost()).isEqualTo(9_000L);
        assertThat(result.projection().profitabilityMonthly().get(1).contributionMargin()).isEqualTo(21_000L);
        assertThat(result.futureCash().stream().filter(r -> r.sourceKey().startsWith("cost:rent:")).count()).isEqualTo(12);
        assertThat(result.readiness().monthly()).isTrue();
        assertThat(result.readiness().daily()).isTrue();
        assertThat(result.projection().forecastBasis().dataQuality().revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
        assertThat(november.confidence()).isEqualTo("LOW");
        assertThat(result.projection().profitabilityMonthly().getFirst().endingCash()).isNull();
    }

    @Test void confirmedZeroIsDistinctFromMissingAmountAndNoneMeansEmpty() {
        var f = new Fixture();
        f.costs = List.of(f.cost("rent", Driver.FIXED, "RENT", 0L, null, 31, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, null));
        assertThat(f.project().projection().monthlyBaseline().getFirst().cost()).isZero();
        assertThatThrownBy(() -> f.cost("rent", Driver.FIXED, "RENT", null, null, 31, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, null)).isInstanceOf(IllegalArgumentException.class);
        f.confirmations = new Confirmations(Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.NONE,
                Confirmation.NONE, Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.CONFIRMED);
        assertThatThrownBy(f::project).isInstanceOf(IllegalArgumentException.class);
        f.costs = List.of();
        assertThat(f.project().readiness().monthly()).isTrue();
    }

    @Test void netReceiptWithheldFeesAreNotPaidAgainAndHalfWonRoundsUp() {
        var f = new Fixture();
        f.daily = 1;
        f.receipts = List.of(new ReceiptTerm("card", BigDecimal.ONE, 0, new BigDecimal("0.5")));
        f.costs = List.of(f.cost("fee", Driver.REVENUE, "COMMISSION", null, new BigDecimal("0.5"), 31, 0,
                PaymentState.PENDING, CashTreatment.WITHHELD_FROM_REVENUE, null));
        var result = f.project();
        assertThat(result.futureCash()).noneMatch(r -> "OUT".equals(r.direction()));
        assertThat(result.projection().monthlyBaseline().getFirst().remainingCashIn()).isZero();
        assertThat(result.projection().profitabilityMonthly().getFirst().variableCost()).isEqualTo(16L);
        f.costs = List.of();
        assertThatThrownBy(f::project).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void largestRemainderPreservesDailyGrossAndIsIndependentOfReceiptOrder() {
        var f = new Fixture();
        f.daily = 1;
        f.receipts = List.of(new ReceiptTerm("b", new BigDecimal("0.5"), 0, BigDecimal.ZERO),
                new ReceiptTerm("a", new BigDecimal("0.5"), 1, BigDecimal.ZERO));
        var first = f.project();
        assertThat(first.futureCash()).filteredOn(r -> r.sourceKey().equals("revenue:2026-10-01:a"))
                .singleElement().satisfies(r -> { assertThat(r.amount()).isEqualTo(1); assertThat(r.dueDate()).isEqualTo(LocalDate.of(2026,10,2)); });
        f.receipts = f.receipts.reversed();
        assertThat(f.project().futureCash()).isEqualTo(first.futureCash());
    }

    /**
     * 적자 달은 이 서비스의 정상 입력이다 — 언제 얼마가 부족한지가 제품의 질문이다.
     * 순현금흐름이 {@code money()}(0 이상)를 타던 동안에는 비용이 매출보다 큰 달마다
     * Twin 생성 전체가 {@code IllegalArgumentException} 으로 터졌다 (S15P21A308-484).
     */
    @Test void lossMakingMonthKeepsNegativeNetCashFlowInsteadOfFailingTheWholeBaseline() {
        var f = new Fixture();
        f.daily = 1;   // 월 매출 ~31원 < 고정비 2,000원
        var result = f.project();
        var first = result.projection().monthlyBaseline().getFirst();
        assertThat(first.cost()).isNotNull();
        assertThat(first.netCashFlow()).isNegative();
        // 같은 줄의 운영손익과 부호 기준이 어긋나지 않는다.
        assertThat(result.projection().profitabilityMonthly().getFirst().operatingResult()).isNegative();
    }

    @Test void shiftedClampedLeapDateAndOutsideHorizonRowsArePreserved() {
        var f = new Fixture();
        f.today = LocalDate.of(2028, 1, 1);
        f.costs = List.of(f.cost("rent", Driver.FIXED, "RENT", 2_000L, null, 31, 1,
                PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, null));
        var result = f.project();
        assertThat(result.futureCash()).filteredOn(r -> r.sourceKey().equals("cost:rent:2028-01"))
                .singleElement().satisfies(r -> assertThat(r.dueDate()).isEqualTo(LocalDate.of(2028, 2, 29)));
        assertThat(result.futureCash()).anyMatch(r -> r.dueDate().equals(LocalDate.of(2029, 1, 31)));
        assertThat(result.readiness().limitations()).contains("PAYMENTS_OUTSIDE_HORIZON");
        assertThat(result.projection().monthlyBaseline().getFirst().remainingCashOut()).isZero();
    }

    @Test void dueTodayPendingIsRemainingButPaidIsAlreadyInBalance() {
        var f = new Fixture();
        f.costs = List.of(f.cost("rent", Driver.FIXED, "RENT", 2_000L, null, 1, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, null));
        assertThat(f.project().futureCash()).anyMatch(r -> r.sourceKey().equals("cost:rent:2026-10") && r.dueDate().equals(f.today));
        f.costs = List.of(f.cost("rent", Driver.FIXED, "RENT", 2_000L, null, 1, 0, PaymentState.PAID, CashTreatment.SEPARATE_PAYMENT, null));
        assertThat(f.project().futureCash()).noneMatch(r -> r.sourceKey().equals("cost:rent:2026-10"));
        f.today = LocalDate.of(2026,10,2);
        f.costs = List.of(f.cost("rent", Driver.FIXED, "RENT", 2_000L, null, 1, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, null));
        assertThat(f.project().readiness().monthly()).isFalse();
    }

    @Test void unknownCurrentPaymentBlocksCashButPreservesKnownAccrualsForAllMonths() {
        var f = new Fixture();
        f.costs = List.of(f.cost("rent", Driver.FIXED, "RENT", 2_000L, null, 31, 0,
                PaymentState.UNKNOWN, CashTreatment.SEPARATE_PAYMENT, null), f.costs.get(1));
        var result = f.project();
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.readiness().daily()).isFalse();
        assertThat(result.readiness().limitations()).contains("UNRESOLVED_CURRENT_COST_PAYMENT:rent");
        assertThat(result.projection().monthlyBaseline()).allSatisfy(month -> {
            assertThat(month.cost()).isNotNull();
            assertThat(month.cashOut()).isNull();
        });
        assertThat(result.projection().monthlyBaseline().get(1).revenue()).isEqualTo(30_000L);
        assertThat(result.projection().monthlyBaseline().get(1).cost()).isEqualTo(11_000L);
        assertThat(result.projection().baselineOperatingExpenseMonthly().get(1).amount()).isEqualTo(11_000L);
        var november = result.projection().profitabilityMonthly().get(1);
        assertThat(november.variableCost()).isEqualTo(9_000L);
        assertThat(november.contributionMargin()).isEqualTo(21_000L);
        assertThat(november.operatingExpense()).isEqualTo(2_000L);
        assertThat(november.operatingResult()).isEqualTo(19_000L);
        assertThat(november.endingCash()).isNull();
        assertThat(result.futureCash()).noneMatch(r -> r.sourceKey().equals("cost:rent:2026-10"));
    }

    @Test void existingNetScheduleIsUsedOnceAndExplicitReplacementResolvesIt() {
        var f = new Fixture();
        var row = new ScheduledCash("event_1", "IN", 777, f.asOf().plusSeconds(3600), Reconciliation.UNMATCHED);
        f.schedules = List.of(row, row);
        assertThat(f.project().futureCash()).filteredOn(r -> r.sourceKey().equals("event_1")).hasSize(1);
        f.schedules = List.of(row, new ScheduledCash("event_1", "IN", 888, row.dueAt(), Reconciliation.UNMATCHED));
        assertThatThrownBy(f::project).isInstanceOf(IllegalArgumentException.class);
        f.schedules = List.of(new ScheduledCash("event_2", "OUT", 999, row.dueAt(), Reconciliation.UNKNOWN));
        f.payments = List.of(new Payment("extra", PaymentCategory.OTHER, 800, f.today, PaymentState.PENDING, "event_2"));
        f.confirmations = new Confirmations(Confirmation.CONFIRMED, Confirmation.CONFIRMED, Confirmation.NONE,
                Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.CONFIRMED, Confirmation.CONFIRMED);
        var result = f.project();
        assertThat(result.readiness().monthly()).isTrue();
        assertThat(result.futureCash()).filteredOn(r -> r.sourceKey().equals("event_2")).singleElement()
                .satisfies(r -> assertThat(r.amount()).isEqualTo(800));
    }

    @Test void actualMonthToDateIsDisplayedOnceAndNeverRecreatedAsReceipt() {
        var f = new Fixture();
        f.actual = List.of(new ActualCash("actual", f.asOf().minusSeconds(60), "IN", 500, "SALES", "BANK"));
        // The prior instant must be in October, not September.
        f.today = LocalDate.of(2026,10,2);
        f.actual = List.of(new ActualCash("actual", f.asOf().minusSeconds(60), "IN", 500, "SALES", "BANK"));
        var result = f.project();
        var month = result.projection().monthlyBaseline().getFirst();
        assertThat(month.cashIn()).isEqualTo(30_500L);
        assertThat(month.remainingCashIn()).isEqualTo(30_000L);
        assertThat(result.projection().diagnostic().actualCashIn()).isEqualTo(500);
        assertThat(result.futureCash()).noneMatch(r -> r.sourceKey().equals("actual"));
    }

    @Test void missingCashAccountTrainingAndUnacceptedPartialHistoryBlock() {
        var f = new Fixture();
        f.cashBalance = Coverage.INCOMPLETE;
        assertThat(f.project().readiness().monthly()).isFalse();
        f.cashBalance = Coverage.AVAILABLE; f.noHistory = true;
        assertThat(f.project().projection().monthlyBaseline()).isNull();
        assertThat(f.project().readiness().monthly()).isFalse();
        f.noHistory = false; f.acceptPartial = false;
        assertThat(f.project().readiness().monthly()).isFalse();
    }

    @Test void unsupportedPartialCostPeriodAndUnlinkedRecurringPreventReadiness() {
        var f = new Fixture();
        f.costs = List.of(new Cost("rent", "RENT", Driver.FIXED, 2000L, null, f.today.plusDays(1), f.end(),
                null, 31, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT));
        assertThat(f.project().readiness().monthly()).isFalse();
        assertThat(f.project().projection().monthlyBaseline().get(1).cost()).isNull();
        f.costs = List.of();
        f.confirmations = new Confirmations(Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.NONE,
                Confirmation.NONE, Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.CONFIRMED);
        f.observedCosts = List.of(new CostComponent("recurring_1", Driver.FIXED, "RENT", 1000L, null, f.start(), f.end(), "CONFIRMED_RECURRING"));
        assertThat(f.project().readiness().monthly()).isFalse();
        f.costs = List.of(f.cost("rent", Driver.FIXED, "RENT", 2000L, null, 31, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, "recurring_1"));
        f.confirmations = new Confirmations(Confirmation.CONFIRMED, Confirmation.CONFIRMED, Confirmation.NONE,
                Confirmation.NONE, Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.CONFIRMED);
        assertThat(f.project().readiness().monthly()).isTrue();
        assertThat(f.project().projection().monthlyBaseline().getFirst().cost()).isEqualTo(2000L);
    }

    @Test void approvedClosureCannotOverwriteAnObservedDay() {
        var f = new Fixture();
        f.closed = List.of(f.today.minusDays(1));
        assertThatThrownBy(f::project).isInstanceOf(IllegalArgumentException.class);
        f.closed = List.of(f.today.plusDays(1));
        assertThat(f.project().projection().monthlyBaseline().getFirst().revenue()).isEqualTo(30_000L);
        assertThat(f.project().projection().forecastBasis().dataQuality().currentMonthComplete()).isFalse();
    }

    /** 파일 기간에서 채운 0원 휴무는 확인된 휴무와 같은 말이다 (Spec 2026-09-25-pos-file-revenue-coverage). */
    @Test void approvedClosureAgreesWithAFileFilledClosedDay() {
        var f = new Fixture();
        f.fileClosedDay = f.today.minusDays(1);
        f.closed = List.of(f.today.minusDays(1));
        assertThat(f.project().readiness()).isNotNull();
    }

    @Test void todayRemainderNeedsExplicitConfirmationWhenMissingOrPartialAndZeroIsKnown() {
        var f = new Fixture();
        f.defaultCurrentDay = false;
        f.currentDay = null;
        assertThat(f.project().readiness().monthly()).isFalse();
        assertThat(f.project().readiness().daily()).isFalse();
        assertThat(f.project().readiness().limitations()).contains("CURRENT_DAY_REMAINDER_UNCONFIRMED");
        f.currentDay = new CurrentDay(f.today, 0L);
        assertThat(f.project().readiness().daily()).isTrue();
        assertThat(f.project().projection().monthlyBaseline().getFirst().remainingCashIn()).isEqualTo(30_000L);
        f.currentDay = new CurrentDay(f.today.minusDays(1), 1000L);
        assertThat(f.project().readiness().monthly()).isFalse();
    }

    @Test void explicitRemainderPreservesPartialObservedTodayAndDoesNotReceiptTheActualAgain() {
        var f = new Fixture();
        f.observedToday = 400L;
        f.defaultCurrentDay = false;
        f.currentDay = new CurrentDay(f.today, 600L);
        var result = f.project();
        assertThat(result.projection().monthlyBaseline().getFirst().revenue()).isEqualTo(31_000L);
        assertThat(result.projection().monthlyBaseline().getFirst().remainingCashIn()).isEqualTo(30_600L);
        assertThat(result.readiness().daily()).isTrue();
        assertThat(result.projection().forecastBasis().dataQuality().currentMonthComplete()).isFalse();
        f.currentDay = null;
        assertThat(f.project().readiness().monthly()).isFalse();
    }

    @Test void replacementMustResolveTheRecurringCostAcrossItsRemainingPeriod() {
        var f = new Fixture();
        f.observedCosts = List.of(new CostComponent("rp_1", Driver.FIXED, "RENT", 1000L, null, f.start(), f.end(), "CONFIRMED_RECURRING"));
        f.costs = List.of(new Cost("rent", "RENT", Driver.FIXED, 2000L, null, f.start(), LocalDate.of(2026,10,31),
                "rp_1", 31, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT));
        assertThat(f.project().readiness().monthly()).isFalse();
    }

    @Test void closedTodayCannotAlsoHavePositiveApprovedSalesRemainder() {
        var f = new Fixture();
        f.closed = List.of(f.today);
        assertThatThrownBy(f::project).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void confirmedClosedTodaySuppliesZeroRemainderWithoutCurrentDayOverride() {
        var f = new Fixture();
        f.defaultCurrentDay = false;
        f.closed = List.of(f.today);
        var result = f.project();
        assertThat(result.readiness().monthly()).isTrue();
        assertThat(result.readiness().daily()).isTrue();
        assertThat(result.readiness().limitations()).doesNotContain("CURRENT_DAY_REMAINDER_UNCONFIRMED");
        assertThat(result.projection().monthlyBaseline().getFirst().remainingCashIn()).isEqualTo(30_000L);
        assertThat(result.futureCash()).noneMatch(r -> r.sourceKey().equals("revenue:2026-10-01:cash"));
        assertThat(result.projection().forecastBasis().dataQuality().currentMonthComplete()).isFalse();
    }

    @Test void generatedMoneyCannotExceedTheJavascriptSafeIntegerRange() {
        var f = new Fixture();
        f.daily = 9_007_199_254_740_991L;
        assertThatThrownBy(f::project).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReceiptTerm("bad id", BigDecimal.ONE, 0, BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReceiptTerm("card", BigDecimal.ONE, 367, BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReceiptTerm("card", BigDecimal.ONE, 0, new BigDecimal("1.01"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CurrentDay(f.today, -1L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void unrelatednessOfExistingOutflowAndOperatingCostNeedsEvidence() {
        var f = new Fixture();
        f.schedules = List.of(new ScheduledCash("cfe_1", "OUT", 2000, f.asOf().plusSeconds(3600), Reconciliation.UNMATCHED));
        var result = f.project();
        assertThat(result.readiness().monthly()).isFalse();
        assertThat(result.readiness().limitations()).contains("CASH_OUTFLOW_RELATION_UNCONFIRMED");
        f.costs = List.of();
        f.payments = List.of(new Payment("other", PaymentCategory.OTHER, 300, f.today, PaymentState.PENDING, null));
        f.confirmations = new Confirmations(Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.NONE,
                Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.CONFIRMED, Confirmation.CONFIRMED);
        assertThat(f.project().readiness().monthly()).isTrue();
        assertThat(f.project().projection().monthlyBaseline().getFirst().remainingCashOut()).isEqualTo(2300);
    }

    @Test void userPlannedTodayAddsCashButDoesNotInventSalesOrAccrualCosts() {
        var f=new Fixture();var before=f.project();
        f.schedules=List.of(new ScheduledCash("cfe_planned","IN",1234,f.today.atStartOfDay(SEOUL).toInstant(),Reconciliation.UNMATCHED,true));
        var after=f.project();
        assertThat(after.readiness().monthly()).isTrue();
        assertThat(after.projection().monthlyBaseline().getFirst().remainingCashIn())
                .isEqualTo(before.projection().monthlyBaseline().getFirst().remainingCashIn()+1234);
        assertThat(after.projection().monthlyBaseline().getFirst().revenue()).isEqualTo(before.projection().monthlyBaseline().getFirst().revenue());
        assertThat(after.projection().monthlyBaseline().getFirst().cost()).isEqualTo(before.projection().monthlyBaseline().getFirst().cost());
    }
    @Test void plannedOutflowNeedsCostRelationButExplicitReplacementIsCountedOnce() {
        var f=new Fixture();String key="cfe_monthly:"+f.today;
        f.schedules=List.of(new ScheduledCash(key,"OUT",500,f.today.atStartOfDay(SEOUL).toInstant(),Reconciliation.UNMATCHED,true));
        assertThat(f.project().readiness().limitations()).contains("CASH_OUTFLOW_RELATION_UNCONFIRMED");
        f.payments=List.of(new Payment("confirmed",PaymentCategory.OTHER,500,f.today,PaymentState.PENDING,key));
        f.confirmations=new Confirmations(Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.NONE,
                Confirmation.NONE,Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.CONFIRMED);
        var result=f.project();
        assertThat(result.readiness().monthly()).isTrue();
        assertThat(result.futureCash().stream().filter(r->r.sourceKey().equals(key))).hasSize(1);
        assertThat(result.futureCash().stream().filter(r->r.sourceKey().equals(key)).findFirst().orElseThrow().amount()).isEqualTo(500);
    }
    @Test void overdueSinglePlanRemainsBlockedAndDuplicateExactKeysCannotConflict() {
        var f=new Fixture();
        f.schedules=List.of(new ScheduledCash("cfe_past","IN",500,f.asOf().minusSeconds(86400),Reconciliation.UNMATCHED,true));
        assertThat(f.project().readiness().limitations()).contains("UNRESOLVED_SCHEDULE:cfe_past");
        f.schedules=List.of(new ScheduledCash("cfe_dup","IN",500,f.asOf(),Reconciliation.UNMATCHED,true),
                new ScheduledCash("cfe_dup","IN",600,f.asOf(),Reconciliation.UNMATCHED,true));
        assertThatThrownBy(f::project).isInstanceOf(IllegalArgumentException.class);
    }

    private final class Fixture {
        LocalDate today = LocalDate.of(2026,10,1);
        long daily = 1000;
        boolean noHistory, acceptPartial = true;
        Long observedToday;
        LocalDate fileClosedDay;
        boolean defaultCurrentDay = true;
        CurrentDay currentDay;
        Coverage cashBalance = Coverage.AVAILABLE;
        List<LocalDate> closed = List.of();
        List<CostComponent> observedCosts = List.of();
        List<ScheduledCash> schedules = List.of();
        List<ActualCash> actual = List.of();
        List<Payment> payments = List.of();
        List<ReceiptTerm> receipts = List.of(new ReceiptTerm("cash", BigDecimal.ONE, 0, BigDecimal.ZERO));
        Confirmations confirmations = new Confirmations(Confirmation.CONFIRMED, Confirmation.CONFIRMED, Confirmation.NONE,
                Confirmation.NONE, Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.CONFIRMED);
        List<Cost> costs = List.of(cost("rent", Driver.FIXED, "RENT", 2000L, null, 31, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, null),
                cost("material", Driver.REVENUE, "MATERIAL_COST", null, new BigDecimal("0.3"), 31, 0, PaymentState.PENDING, CashTreatment.SEPARATE_PAYMENT, null));
        Instant asOf() { return today.atTime(9,0).atZone(SEOUL).toInstant(); }
        LocalDate start() { return YearMonth.from(today).atDay(1); }
        LocalDate end() { return YearMonth.from(today).plusMonths(11).atEndOfMonth(); }
        Cost cost(String id, Driver driver, String category, Long amount, BigDecimal rate, int day, int offset,
                PaymentState state, CashTreatment treatment, String replaces) {
            return new Cost(id, category, driver, amount, rate, start(), end(), replaces, day, offset, state, treatment);
        }
        ApprovedBaselineProjection project() {
            var days = new ArrayList<RevenueForecaster.SalesDay>();
            if (!noHistory) for (int i=31; i>=1; i--) days.add(new RevenueForecaster.SalesDay(today.minusDays(i), daily, false, true, asOf().minusSeconds(1)));
            if (fileClosedDay != null) days.replaceAll(d -> d.date().equals(fileClosedDay)
                    ? new RevenueForecaster.SalesDay(fileClosedDay, 0, true, false, asOf().minusSeconds(1)) : d);
            if (observedToday != null) days.add(new RevenueForecaster.SalesDay(today, observedToday, false, true, asOf()));
            var input = new BaselineInput(asOf(),1L,1L,100_000,cashBalance,List.of(),days,observedCosts,List.of(),List.of(),actual,schedules,
                    Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,List.of(),observedCosts.size(),List.of());
            var confirmation = defaultCurrentDay ? new CurrentDay(today, daily) : currentDay;
            var assumptions = new ApprovedBaselineAssumptions(1,start(),end(),new Revenue(SourceScope.POS_ONLY,acceptPartial,null,Map.of(),closed,confirmation),
                    costs,receipts,payments,confirmations,null);
            return projector.project(input,assumptions);
        }
    }
}
