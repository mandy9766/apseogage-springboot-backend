package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection.CategoryAmount;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BaselineAssemblerTest {
    static final Instant AS_OF = Instant.parse("2026-09-15T03:00:00Z");
    static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    final BaselineAssembler assembler = new BaselineAssembler();

    @Test void separatesVariableFixedAndOperatingDenominator() {
        var input = input(List.of(cost("material", Driver.REVENUE, "MATERIAL_COST", null, new BigDecimal(".35")),
                cost("rent", Driver.FIXED, "RENT", 15L, null)), List.of(), Coverage.AVAILABLE);
        var out = assembler.assemble(input, forecast());
        assertThat(out.monthlyBaseline().getFirst().cost()).isEqualTo(50);
        assertThat(out.profitabilityMonthly().getFirst().contributionMargin()).isEqualTo(65);
        assertThat(out.profitabilityMonthly().getFirst().operatingResult()).isEqualTo(50);
        assertThat(out.baselineOperatingExpenseMonthly().getFirst().amount()).isEqualTo(50);
    }

    @Test void addsOnlyRemainingCashToCurrentBalance() {
        var flow = new ScheduledCash("remaining", "IN", 30, Instant.parse("2026-09-20T03:00:00Z"), Reconciliation.UNMATCHED);
        var out = assembler.assemble(input(List.of(), List.of(flow), Coverage.AVAILABLE), forecast());
        var month = out.monthlyBaseline().getFirst();
        assertThat(month.cashIn()).isEqualTo(50);
        assertThat(month.remainingCashIn()).isEqualTo(30);
        assertThat(out.profitabilityMonthly().getFirst().endingCash()).isEqualTo(150);
        assertThat(out.monthlyBaseline().get(1).remainingCashIn()).isEqualTo(out.monthlyBaseline().get(1).cashIn());
    }

    @Test void netSettlementIsNotDoubleAddedOrFeeDeductedTwice() {
        var net = ScheduledCash.settlement("sale-1", 100, new BigDecimal(".03"),
                Instant.parse("2026-09-20T03:00:00Z"), Reconciliation.UNMATCHED);
        var out = assembler.assemble(input(List.of(), List.of(net, net), Coverage.AVAILABLE), forecast());
        assertThat(out.monthlyBaseline().getFirst().remainingCashIn()).isEqualTo(97);
        assertThat(out.monthlyBaseline().getFirst().remainingCashOut()).isZero();
    }

    @Test void matchedSettlementIsNotPaidAgainAndConflictingDuplicatesFail() {
        var matched = new ScheduledCash("sale", "IN", 97, AS_OF.plusSeconds(99), Reconciliation.MATCHED);
        assertThat(assembler.assemble(input(List.of(), List.of(matched), Coverage.AVAILABLE), forecast())
                .monthlyBaseline().getFirst().remainingCashIn()).isZero();
        var conflict = new ScheduledCash("sale", "IN", 98, AS_OF.plusSeconds(99), Reconciliation.UNMATCHED);
        assertThatThrownBy(() -> assembler.assemble(input(List.of(), List.of(matched, conflict), Coverage.AVAILABLE), forecast()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"-1,IN", "0,IN", "-1,OUT", "0,OUT"})
    void unresolvedCashDueAtOrBeforeBasisCannotBecomeAvailableZero(long seconds, String direction) {
        var unpaid = new ScheduledCash("unpaid", direction, 30, AS_OF.plusSeconds(seconds), Reconciliation.UNMATCHED);
        var out = assembler.assemble(input(List.of(), List.of(unpaid), Coverage.AVAILABLE), forecast());
        assertThat(out.monthlyBaseline()).allSatisfy(month -> {
            assertThat(month.dataStatus().cash()).isEqualTo(Coverage.INCOMPLETE);
            assertThat(month.cashIn()).isNull();
            assertThat(month.cashOut()).isNull();
            assertThat(month.remainingCashIn()).isNull();
            assertThat(month.remainingCashOut()).isNull();
        });
        assertThat(out.profitabilityMonthly()).allSatisfy(month -> assertThat(month.endingCash()).isNull());
    }

    @Test void matchedOrZeroCashDueAtOrBeforeBasisDoesNotInventAnUnpaidBalance() {
        var flows = List.of(
                new ScheduledCash("matched-before", "IN", 30, AS_OF.minusSeconds(1), Reconciliation.MATCHED),
                new ScheduledCash("matched-at", "OUT", 30, AS_OF, Reconciliation.MATCHED),
                new ScheduledCash("zero-before", "IN", 0, AS_OF.minusSeconds(1), Reconciliation.UNMATCHED),
                new ScheduledCash("zero-at", "OUT", 0, AS_OF, Reconciliation.UNMATCHED));
        var out = assembler.assemble(input(List.of(), flows, Coverage.AVAILABLE), forecast());
        assertThat(out.monthlyBaseline().getFirst().dataStatus().cash()).isEqualTo(Coverage.AVAILABLE);
        assertThat(out.monthlyBaseline().getFirst().remainingCashIn()).isZero();
        assertThat(out.monthlyBaseline().getFirst().remainingCashOut()).isZero();
        assertThat(out.profitabilityMonthly().getFirst().endingCash()).isEqualTo(120);
    }

    @Test void missingCostsAndCashRemainNullWhileObservedZeroIsPreserved() {
        var out = assembler.assemble(input(List.of(), List.of(), Coverage.INCOMPLETE), forecast());
        assertThat(out.monthlyBaseline().getFirst().cost()).isNull();
        assertThat(out.monthlyBaseline().getFirst().cashIn()).isNull();
        assertThat(out.baselineOperatingExpenseMonthly().getFirst().amount()).isNull();
        assertThat(out.diagnostic().availableCash()).isNull();
        assertThat(out.diagnostic().monthlyAverageCashIn()).isNull();
        assertThat(out.diagnostic().eligibleMonthCount()).isZero();
    }

    @Test void principalAndTaxAreExcludedFromExpenseDenominator() {
        var out = assembler.assemble(input(List.of(cost("loan", Driver.FIXED, "LOAN", 99L, null),
                cost("tax", Driver.FIXED, "TAX", 80L, null), cost("rent", Driver.FIXED, "RENT", 15L, null)),
                List.of(), Coverage.AVAILABLE), forecast());
        assertThat(out.baselineOperatingExpenseMonthly().getFirst().amount()).isEqualTo(15);
        assertThat(out.baselineOperatingExpenseMonthly().getFirst().excludedComponentIds()).containsExactly("loan", "tax");
    }

    @Test void overflowAbortsInsteadOfReturningMissingAmounts() {
        var input = input(List.of(cost("a", Driver.FIXED, "RENT", Long.MAX_VALUE, null),
                cost("b", Driver.FIXED, "PAYROLL", 1L, null)), List.of(), Coverage.AVAILABLE);
        assertThatThrownBy(() -> assembler.assemble(input, forecast())).isInstanceOf(ArithmeticException.class);
    }

    @Test void unclassifiedCostCannotCrashOrBecomeAnAttestedZeroDenominator() {
        var out=assembler.assemble(input(List.of(cost("unknown",Driver.FIXED,null,10L,null)),List.of(),Coverage.AVAILABLE),forecast());
        assertThat(out.monthlyBaseline().getFirst().cost()).isNull();
        assertThat(out.baselineOperatingExpenseMonthly().getFirst().dataStatus()).isEqualTo(Coverage.INCOMPLETE);
    }

    @Test void averagingUsesOnlyCompleteFinishedMonthsAndKeepsComparisonWindowSeparate() {
        var input = new BaselineInput(AS_OF,1,2L,120,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("july",Instant.parse("2026-07-02T00:00:00Z"),"IN",100,"SALES","BANK"),
                    new ActualCash("aug",Instant.parse("2026-08-02T00:00:00Z"),"IN",300,"SALES","BANK"),
                    new ActualCash("sep",Instant.parse("2026-09-02T00:00:00Z"),"IN",900,"SALES","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2026,7),YearMonth.of(2026,8),YearMonth.of(2026,9)),0,List.of());
        var d=assembler.assemble(input,forecast()).diagnostic();
        assertThat(d.eligibleMonthCount()).isEqualTo(2);
        assertThat(d.monthlyAverageCashIn()).isEqualTo(200);
        assertThat(d.actualCashIn()).isEqualTo(900);
        assertThat(d.analyzedMonths().getFirst().month()).isEqualTo("2025-10");
        assertThat(d.completedComparisonMonths().getFirst().month()).isEqualTo("2025-09");
        assertThat(d.completedComparisonMonths().getLast().month()).isEqualTo("2026-08");
    }

    @Test void averagesTwelveFinishedMonthsIncludingTheOneBeforeTheAnalysisWindow() {
        // base 는 2026-09. analyzed 는 2025-10..2026-09 라 2025-09 를 담지 못한다.
        // 평균은 completed(2025-09..2026-08) 를 쓰므로 2025-09 도 분모에 들어가야 한다.
        var input = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("sep25",Instant.parse("2025-09-02T00:00:00Z"),"IN",100,"SALES","BANK"),
                    new ActualCash("aug26",Instant.parse("2026-08-02T00:00:00Z"),"IN",300,"SALES","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2025,9),YearMonth.of(2026,8)),0,List.of());
        var d=assembler.assemble(input,forecast()).diagnostic();
        assertThat(d.eligibleMonthCount()).isEqualTo(2);
        assertThat(d.monthlyAverageCashIn()).isEqualTo(200);
    }

    @Test void currentUnfinishedMonthNeverEntersTheAverage() {
        // 이번 달(2026-09)이 완전하다고 들어와도 평균 창(completed)에 없으므로 분모에 못 들어간다.
        var input = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("sep26",Instant.parse("2026-09-02T00:00:00Z"),"IN",900,"SALES","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2026,9)),0,List.of());
        var d=assembler.assemble(input,forecast()).diagnostic();
        assertThat(d.eligibleMonthCount()).isZero();
        assertThat(d.monthlyAverageCashIn()).isNull();
    }

    @Test void countsStoredUnknownCategoryAsUnclassified() {
        // 저장되는 미분류 값은 'UNKNOWN' 이다. 이것을 놓치면 화면이 "확인할 거래 0건" 을 띄운다.
        var input = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("a",Instant.parse("2026-08-02T00:00:00Z"),"IN",100,"UNKNOWN","BANK"),
                    new ActualCash("b",Instant.parse("2026-08-03T00:00:00Z"),"IN",100,"UNCLASSIFIED","BANK"),
                    new ActualCash("c",Instant.parse("2026-08-04T00:00:00Z"),"IN",100,null,"BANK"),
                    new ActualCash("d",Instant.parse("2026-08-05T00:00:00Z"),"IN",100,"RENT","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,List.of(),0,List.of());
        assertThat(assembler.assemble(input,forecast()).diagnostic().unclassifiedCount()).isEqualTo(3);
    }

    @Test void zeroCostComponentsAreNotAttestedAsCompleteEvenWhenCoverageSaysAvailable() {
        // coverage 가 AVAILABLE 이어도 합칠 항목이 하나도 없으면 비용을 확인한 것이 아니다.
        // 이 둘이 어긋나 있던 동안 운영손익이 null 을 언박싱하며 NPE 로 터졌다 (S15P21A308-484).
        var out = assembler.assemble(input(List.of(), List.of(), Coverage.AVAILABLE), forecast());
        var month = out.monthlyBaseline().getFirst();
        assertThat(month.cost()).isNull();
        assertThat(month.netCashFlow()).isNull();
        // 금액이 null 인데 상태가 AVAILABLE 이면 화면이 그 조합을 해석할 수 없다 (FR-TWIN-008).
        assertThat(month.dataStatus().cost()).isEqualTo(Coverage.INCOMPLETE);
        // 0원 으로 대체하지 않는다 — "비용이 없다" 와 "비용을 모른다" 는 다른 뜻이다.
        var profitability = out.profitabilityMonthly().getFirst();
        assertThat(profitability.variableCost()).isNull();
        assertThat(profitability.operatingExpense()).isNull();
        assertThat(profitability.operatingResult()).isNull();
    }

    @Test void netAverageComesFromTheSumDifferenceAndMayDivergeByOneWonFromTheShownAverages() {
        // 완결 2개월, in 합 1 · out 합 2. 각각 반올림하면 1원·1원이라 화면의 뺄셈은 0 이 된다.
        // 합계차를 한 번만 반올림하면 -1/2 = -0.5 → HALF_UP → -1 이다. 이쪽이 참값에 가깝다.
        // 화면에서 뺄셈이 안 맞아 보일 수 있으나 의도된 동작이다.
        var input = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("in-jul",Instant.parse("2026-07-02T00:00:00Z"),"IN",1,"SALES","BANK"),
                    new ActualCash("out-aug",Instant.parse("2026-08-03T00:00:00Z"),"OUT",2,"PAYROLL","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2026,7),YearMonth.of(2026,8)),0,List.of());
        var d=assembler.assemble(input,forecast()).diagnostic();
        assertThat(d.eligibleMonthCount()).isEqualTo(2);
        assertThat(d.monthlyAverageCashIn()).isEqualTo(1);
        assertThat(d.monthlyAverageCashOut()).isEqualTo(1);
        assertThat(d.monthlyAverageNetCashFlow()).isEqualTo(-1);
    }

    @Test void netAverageIsNullWithoutFinishedMonthsInsteadOfZero() {
        var d = assembler.assemble(input(List.of(), List.of(), Coverage.INCOMPLETE), forecast()).diagnostic();
        assertThat(d.eligibleMonthCount()).isZero();
        assertThat(d.monthlyAverageNetCashFlow()).isNull();
    }

    @Test void splitsMonthlyAverageSpendingByCategoryDescendingWithUnclassifiedKept() {
        // 완결 2개월(2026-07·08). 분류별 값은 그 창의 **월평균**이라 합이 monthlyAverageCashOut 이다.
        var input = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("pay",Instant.parse("2026-07-02T00:00:00Z"),"OUT",300,"PAYROLL","BANK"),
                    new ActualCash("mat1",Instant.parse("2026-08-03T00:00:00Z"),"OUT",500,"MATERIAL_COST","BANK"),
                    new ActualCash("mat2",Instant.parse("2026-08-04T00:00:00Z"),"OUT",100,"MATERIAL_COST","BANK"),
                    new ActualCash("u1",Instant.parse("2026-08-05T00:00:00Z"),"OUT",70,"UNKNOWN","BANK"),
                    new ActualCash("u2",Instant.parse("2026-08-06T00:00:00Z"),"OUT",20,"UNCLASSIFIED","BANK"),
                    new ActualCash("u3",Instant.parse("2026-08-07T00:00:00Z"),"OUT",10,null,"BANK"),
                    // 유입은 지출 집계에 섞이지 않는다.
                    new ActualCash("sale",Instant.parse("2026-08-08T00:00:00Z"),"IN",9000,"SALES","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2026,7),YearMonth.of(2026,8)),0,List.of());
        var d=assembler.assemble(input,forecast()).diagnostic();
        assertThat(d.eligibleMonthCount()).isEqualTo(2);
        assertThat(d.monthlyAverageCashOutByCategory())
                .extracting(CategoryAmount::category,CategoryAmount::monthlyAverage,CategoryAmount::transactionCount)
                .containsExactly(tuple("MATERIAL_COST",300L,2),tuple("PAYROLL",150L,1),tuple("UNKNOWN",50L,3));
        // 부분의 합 = 전체. 화면이 "나가는 돈을 카테고리로 나눈 월평균" 이라고 말할 수 있는 근거다.
        assertThat(d.monthlyAverageCashOut()).isEqualTo(500);
        assertThat(d.monthlyAverageCashOutByCategory().stream().mapToLong(CategoryAmount::monthlyAverage).sum())
                .isEqualTo(d.monthlyAverageCashOut());
        assertThat(d.unclassifiedCount()).isEqualTo(3);
    }

    @Test void categorySplitFollowsTheAverageWindowNotTheAnalysisWindow() {
        // 2025-09 는 평균 창(completed)에는 있으나 분석 기간(2025-10..2026-09)에는 없다.
        // 분류별 월평균은 평균 창을 따르므로 2025-09 지출이 들어가고, transactionCount 에는 안 들어간다.
        var input = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("sep25",Instant.parse("2025-09-02T00:00:00Z"),"OUT",400,"PAYROLL","BANK"),
                    new ActualCash("aug26",Instant.parse("2026-08-02T00:00:00Z"),"OUT",100,"PAYROLL","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2025,9),YearMonth.of(2026,8)),0,List.of());
        var d=assembler.assemble(input,forecast()).diagnostic();
        assertThat(d.monthlyAverageCashOut()).isEqualTo(250);
        assertThat(d.monthlyAverageCashOutByCategory()).extracting(CategoryAmount::monthlyAverage).containsExactly(250L);
        assertThat(d.transactionCount()).isEqualTo(1);
    }

    @Test void categorySplitIsNullWithoutFinishedMonthsAndEmptyWhenNothingWentOut() {
        var missing=assembler.assemble(input(List.of(),List.of(),Coverage.INCOMPLETE),forecast()).diagnostic();
        assertThat(missing.eligibleMonthCount()).isZero();
        assertThat(missing.monthlyAverageCashOutByCategory()).isNull();
        // 완결 월이 있고 OUT 만 없으면 "나간 돈이 없음" 이 관측 사실이다.
        var inflowOnly = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("in",Instant.parse("2026-08-02T00:00:00Z"),"IN",100,"SALES","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2026,8)),0,List.of());
        var d=assembler.assemble(inflowOnly,forecast()).diagnostic();
        assertThat(d.monthlyAverageCashOut()).isZero();
        assertThat(d.monthlyAverageCashOutByCategory()).isEmpty();
    }

    @Test void legacySnapshotDerivesOnlyMissingAggregatesFromItsFrozenInputForBothSchemas() {
        var input = new BaselineInput(AS_OF,1,2L,0,Coverage.AVAILABLE,List.of(),List.of(),List.of(),List.of(),List.of(),
                List.of(new ActualCash("old-out",Instant.parse("2026-08-02T00:00:00Z"),"OUT",300,"PAYROLL","BANK")),
                List.of(),Coverage.INCOMPLETE,Coverage.INCOMPLETE,Coverage.INCOMPLETE,
                List.of(YearMonth.of(2026,8)),0,List.of());
        var projection = assembler.assemble(input,forecast());
        var mapper = new tools.jackson.databind.ObjectMapper();
        var tree = (tools.jackson.databind.node.ObjectNode) mapper.valueToTree(projection);
        var diagnostic = (tools.jackson.databind.node.ObjectNode) tree.path("diagnostic");
        diagnostic.remove("monthlyAverageNetCashFlow");
        diagnostic.remove("monthlyAverageCashOutByCategory");
        var original = mapper.writeValueAsString(tree);
        var reader = new com.ssafy.apseogage.financial.twin.infrastructure.FrozenDiagnosticReader(mapper);
        assertThat(reader.read(original,mapper.writeValueAsString(input),1)).isEqualTo(projection);
        assertThat(reader.read(original,mapper.writeValueAsString(Map.of("observation",input)),2)).isEqualTo(projection);
        assertThat(mapper.writeValueAsString(tree)).isEqualTo(original);
        // Missing, malformed and mismatched frozen evidence never invents an aggregate.
        for (String evidence : List.of("{}", "not-json", mapper.writeValueAsString(Map.of("observation",input))))
            assertThat(reader.read(original,evidence,1).diagnostic().monthlyAverageCashOutByCategory()).isNull();
        var mismatched = (tools.jackson.databind.node.ObjectNode) mapper.valueToTree(input);
        mismatched.put("asOf","2026-09-17T00:00:00Z");
        assertThat(reader.read(original,mapper.writeValueAsString(mismatched),1).diagnostic().monthlyAverageNetCashFlow()).isNull();
        mismatched = (tools.jackson.databind.node.ObjectNode) mapper.valueToTree(input);
        mismatched.set("actualCash",mapper.createArrayNode());
        assertThat(reader.read(original,mapper.writeValueAsString(mismatched),1).diagnostic().monthlyAverageNetCashFlow()).isNull();
        mismatched.set("actualCash",mapper.createArrayNode().addNull());
        assertThat(reader.read(original,mapper.writeValueAsString(mismatched),1).diagnostic().monthlyAverageNetCashFlow()).isNull();
        mismatched = (tools.jackson.databind.node.ObjectNode) mapper.valueToTree(input);
        ((tools.jackson.databind.node.ObjectNode) mismatched.path("actualCash").get(0)).putNull("occurredAt");
        assertThat(reader.read(original,mapper.writeValueAsString(mismatched),1).diagnostic().monthlyAverageNetCashFlow()).isNull();
        // Explicit null means unknown, not an old schema: do not overwrite it.
        diagnostic.putNull("monthlyAverageNetCashFlow");
        diagnostic.putNull("monthlyAverageCashOutByCategory");
        var explicitNull = mapper.writeValueAsString(tree);
        assertThat(reader.read(explicitNull,mapper.writeValueAsString(input),1).diagnostic().monthlyAverageNetCashFlow()).isNull();
    }

    static CostComponent cost(String id, Driver driver, String category, Long amount, BigDecimal rate) {
        return new CostComponent(id, driver, category, amount, rate, FROM, null, "USER_APPROVED");
    }
    static BaselineInput input(List<CostComponent> costs, List<ScheduledCash> future, Coverage coverage) {
        return new BaselineInput(AS_OF, 1, 2L, 120, Coverage.AVAILABLE, List.of(), List.of(), costs,
                List.of(), List.of(), List.of(new ActualCash("actual", AS_OF.minusSeconds(1), "IN", 20, "SALES", "BANK")),
                future, coverage, coverage, coverage, List.of(), 0, List.of());
    }
    static RevenueForecaster.Forecast forecast() {
        return new RevenueForecaster.Forecast(IntStream.range(0, 12).mapToObj(i ->
                new RevenueForecaster.RevenueMonth(YearMonth.of(2026, 9).plusMonths(i), 100, i == 0 ? 20 : 0, i == 0 ? 80 : 100)).toList(),
                "test-model", "RECENT_LEVEL", "LOW", List.of(), true, FROM, LocalDate.of(2026, 9, 14), List.of(), "TEST");
    }
}
