package com.ssafy.apseogage.financial.twin.domain;

import static com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection.*;
import com.ssafy.apseogage.financial.twin.domain.FrozenEstimatedBaseline.ItemEvidence;
import com.ssafy.apseogage.financial.twin.domain.FrozenEstimatedBaseline.SourceReference;
import java.math.*;
import java.time.*;
import java.util.*;

/** Pure, approval-independent estimates over verified observations and documented source schedules. */
public final class AutomaticBaselineEstimator {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private static final String VERSION="automatic-cost-cash-v2";
    private static final Set<String> OPERATING=Set.of("MATERIAL_COST","RENT","PAYROLL","UTILITY","SUBSCRIPTION","COMMISSION","MARKETING","OPERATING_COST");
    private static final Map<String,String> CATEGORIES=Map.ofEntries(
            Map.entry("시럽","MATERIAL_COST"),Map.entry("우유","MATERIAL_COST"),Map.entry("원두","MATERIAL_COST"),Map.entry("포장재","MATERIAL_COST"),
            Map.entry("임차료","RENT"),Map.entry("인건비","PAYROLL"),Map.entry("공과금","UTILITY"),Map.entry("POS 구독","SUBSCRIPTION"),Map.entry("통신","SUBSCRIPTION"),
            Map.entry("청소용품","OPERATING_COST"),Map.entry("소모품","OPERATING_COST"),Map.entry("수선비","OPERATING_COST"),Map.entry("보험료","OPERATING_COST"),Map.entry("광고비","MARKETING"),
            Map.entry("장비","EQUIPMENT"),Map.entry("카드대금","CARD_PAYMENT"),Map.entry("대출원금","LOAN_PRINCIPAL"),Map.entry("대출이자","LOAN_INTEREST"),
            Map.entry("사업주인출","OWNER_WITHDRAWAL"),Map.entry("계좌이체","INTERNAL_TRANSFER"),Map.entry("세금납부","TAX"),Map.entry("현금입금","SALES"),Map.entry("정산입금","SALES"));
    /** 추정기 어휘 → 공개 거래 분류. 카드대금은 여러 비용이 섞여 한 분류로 옮기지 않는다(미분류). */
    private static final Map<String,String> PUBLIC_CATEGORY=Map.ofEntries(
            Map.entry("MATERIAL_COST","MATERIAL_COST"),Map.entry("RENT","FIXED_OPEX"),Map.entry("PAYROLL","PAYROLL"),Map.entry("UTILITY","FIXED_OPEX"),
            Map.entry("SUBSCRIPTION","FIXED_OPEX"),Map.entry("COMMISSION","VARIABLE_OPEX"),Map.entry("MARKETING","VARIABLE_OPEX"),Map.entry("OPERATING_COST","VARIABLE_OPEX"),
            Map.entry("EQUIPMENT","FACILITY"),Map.entry("FACILITY_EQUIPMENT","FACILITY"),Map.entry("LOAN","DEBT_PRINCIPAL"),Map.entry("LOAN_PRINCIPAL","DEBT_PRINCIPAL"),
            Map.entry("LOAN_INTEREST","FINANCE_COST"),Map.entry("OWNER_WITHDRAWAL","OWNER_WITHDRAWAL"),Map.entry("INTERNAL_TRANSFER","INTERNAL_TRANSFER"),
            Map.entry("TAX","TAX_ETC"),Map.entry("SALES","SALES"));
    private static final Set<String> NON_OPERATING=Set.of("EQUIPMENT","FACILITY_EQUIPMENT","CARD_PAYMENT","LOAN","LOAN_PRINCIPAL","LOAN_INTEREST","OWNER_WITHDRAWAL","INTERNAL_TRANSFER","TAX","SALES");
    private record Series(String id,String category,String instrument,int day,DayOfWeek weekday,BigDecimal rate,long amount,
            Map<Integer,Long> seasonal,List<Purchase> source) {}
    private record Amounts(long variable,long fixed,List<String> ids) {}

    public AutomaticBaselineEstimate estimate(BaselineInput input,BaselineEvidence evidence,RevenueForecaster.DailyForecast daily) {
        Objects.requireNonNull(input);Objects.requireNonNull(evidence);Objects.requireNonNull(daily);
        require(input.asOf().equals(evidence.asOf()),"Evidence cutoff mismatch");
        var today=input.asOf().atZone(SEOUL).toLocalDate();var base=YearMonth.from(today);var end=base.plusMonths(11).atEndOfMonth();
        var warnings=new TreeSet<String>(input.limitations());warnings.addAll(daily.forecast().limitations());
        warnings.add("AUTOMATIC_ESTIMATE_NOT_USER_APPROVAL");warnings.add("SOURCE_SCHEDULE_NUMERIC_FIELDS_NON_EXECUTABLE_SUMMARY");
        var blockers=new TreeSet<String>(evidence.blockers());var costBlockers=new TreeSet<String>();
        if(!evidence.bankComplete())costBlockers.add("BANK_SCOPE_OR_RECORDS_UNVERIFIED");
        if(!evidence.cardComplete())costBlockers.add("CARD_PURCHASE_BILL_PAYMENT_UNVERIFIED");
        if(!evidence.settlementComplete())blockers.add("SETTLEMENT_COLLECTION_OR_RECONCILIATION_UNVERIFIED");
        if(evidence.observationThrough()==null || evidence.observationThrough().isBefore(today.minusDays(1)))blockers.add("CURRENT_OBSERVATION_GAP");
        if(!priorCurrentDaysComplete(input,evidence,base,today))blockers.add("CURRENT_MONTH_ACTUALS_INCOMPLETE");
        else if(!daily.forecast().currentMonthComplete()) {
            // Today's incompleteness is disclosed, not rewritten into a complete observed zero.
            warnings.remove("CURRENT_MONTH_ACTUALS_INCOMPLETE");
            warnings.add("CURRENT_DAY_OBSERVATION_INCOMPLETE_ESTIMATED_REMAINDER");
        }
        if(input.revenueCoverage()!=Coverage.AVAILABLE)blockers.add("INSUFFICIENT_REVENUE_HISTORY");
        if(input.cashBalanceCoverage()!=Coverage.AVAILABLE)blockers.add("NO_VERIFIED_CASH_ACCOUNT");
        if(daily.forecast().months().size()!=12)blockers.add("NO_TRAINING_BASIS");
        if(!"SYNTHETIC_WEEKEND_ONLY".equals(evidence.cashCalendarPolicy()))blockers.add("BUSINESS_DAY_CALENDAR_UNKNOWN");
        if(!"same-day operating-account deposit".equals(evidence.cashSalesDepositRule()))blockers.add("CASH_SALES_RULE_UNKNOWN");
        if(evidence.futureScheduleCoveredThrough()==null || evidence.futureScheduleCoveredThrough().isBefore(end))blockers.add("FUTURE_SCHEDULE_COVERAGE_UNKNOWN");
        if(evidence.taxNotices().isEmpty())blockers.add("TAX_DOCUMENT_MISSING");
        if(evidence.loanInstallments().isEmpty())blockers.add("DEBT_DOCUMENT_MISSING");
        var otherPayments=validatedOtherPayments(evidence,today,blockers);
        for(var b:evidence.cardBills())require(!b.observedAt().isAfter(input.asOf()) && !b.closeDate().isAfter(today),"Future card bill evidence");
        for(var s:evidence.settlements())require(!s.observedAt().isAfter(input.asOf()),"Future settlement evidence");
        for(String limit:input.limitations())if(Set.of("AMBIGUOUS_DUPLICATE_POS_DAY_CHANNEL","UNSUPPORTED_RECURRING_COST","CONFLICTING_MATERIAL_COST_ASSUMPTIONS").contains(limit))costBlockers.add(limit);
        var refs=references(input,evidence);
        var itemEvidence=new TreeMap<String,ItemEvidence>();
        boolean retrospective=daily.forecast().limitations().contains("CURRENT_VINTAGE_RETROSPECTIVE_NOT_POINT_IN_TIME");
        itemEvidence.put("revenue",new ItemEvidence("revenue",FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,
                (retrospective?"현재 수집된 과거 자료를 날짜별로 나누어 비교했으며, 당시 확보 가능했던 자료로 수행한 검증은 아닙니다. ":"수집된 POS 관측을 사용합니다. ")+"모델: "+daily.forecast().model(),refs,
                retrospective?List.of("TWELVE_MONTH_ACCURACY_NOT_VALIDATED","CURRENT_VINTAGE_RETROSPECTIVE_NOT_POINT_IN_TIME"):List.of("TWELVE_MONTH_ACCURACY_NOT_VALIDATED")));
        boolean documentedSchedules=!evidence.origins().isEmpty() && blockers.isEmpty() && costBlockers.isEmpty();
        String scheduleDescription="원본 정산 기간·영업일 지연과 카드 마감일·다음 달 결제일을 사용합니다. 실행에는 날짜별 futureCash만 사용하며 요약 지연일·지급일은 수동 조건이 아닙니다. "
                +evidence.settlementTerms().stream().sorted(Comparator.comparing(BaselineEvidence.SettlementTerms::channel)).toList()+" "
                +evidence.cardTerms().stream().sorted(Comparator.comparing(CardTerms::cardRef)).toList();
        var todayRevenue=daily.days().stream().filter(d->d.date().equals(today)).findFirst().orElse(null);
        if(todayRevenue!=null)itemEvidence.put("current-day",new ItemEvidence("current-day",FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,
                "당일 관측 매출은 유지하고 예상 하루 매출에서 차감한 잔여분만 추정합니다.",refs,List.of("INTRADAY_PATTERN_NOT_MODELED")));
        var purchases=verifiedPurchases(input,evidence,today,costBlockers);
        var series=infer(input,evidence,purchases,base,costBlockers,warnings);
        var receipts=receiptShares(input,evidence,base,blockers);
        BigDecimal feeRate=receipts.stream().map(r->r.share().multiply(r.feeRate())).reduce(BigDecimal.ZERO,BigDecimal::add);
        var costs=new ArrayList<Cost>();var components=new ArrayList<CostComponent>();var amounts=new TreeMap<YearMonth,Amounts>();
        var future=new ArrayList<EstimatedCashSchedule.Accrual>();
        for(var month:daily.forecast().months()) {
            var m=month.month();long variable=0,fixed=0;var ids=new ArrayList<String>();var replaced=new HashSet<String>();
            for(var c:input.costComponents())if(Set.of("USER_APPROVED","CONFIRMED_RECURRING").contains(c.source())
                    && !c.effectiveFrom().isAfter(m.atEndOfMonth()) && (c.effectiveTo()==null || !c.effectiveTo().isBefore(today)
                    && !c.effectiveTo().isBefore(m.atDay(1)))
                    && (c.effectiveFrom().isAfter(m.atDay(1)) || c.effectiveTo()!=null && c.effectiveTo().isBefore(m.atEndOfMonth())))
                costBlockers.add("USER_COST_PARTIAL_PERIOD_UNSUPPORTED:"+c.category());
            for(var s:series) {
                String category=s.category();boolean operating=OPERATING.contains(category);
                var overrides=input.costComponents().stream().filter(c->category.equals(category(c.category()))
                        && Set.of("USER_APPROVED","CONFIRMED_RECURRING").contains(c.source()) && !c.effectiveFrom().isAfter(m.atDay(1))
                        && (c.effectiveTo()==null || !c.effectiveTo().isBefore(m.atEndOfMonth()))).toList();
                if(!overrides.isEmpty() && !replaced.add(category))continue;
                boolean user=!overrides.isEmpty();BigDecimal rate=s.rate();long full=s.seasonal().getOrDefault(m.getMonthValue(),s.amount());
                if(user) {
                    if(overrides.stream().anyMatch(c->c.driver()!=overrides.getFirst().driver())){costBlockers.add("CONFLICTING_USER_COST_DRIVERS");continue;}
                    rate=overrides.getFirst().driver()==Driver.REVENUE?overrides.stream().map(CostComponent::rate).reduce(BigDecimal.ZERO,BigDecimal::add):null;
                    full=rate==null?overrides.stream().map(CostComponent::amount).reduce(0L,AutomaticBaselineEstimator::add):0;
                }
                final String instrument=s.instrument();
                var actual=purchases.stream().filter(p->YearMonth.from(p.date()).equals(m) && category.equals(category(p.category()))
                        && !p.oneTime() && (user || p.paymentInstrument().equals(instrument)
                        && (s.rate()!=null || p.date().getDayOfMonth()==s.day()))).toList();
                long actualAmount=actual.stream().map(Purchase::amount).reduce(0L,AutomaticBaselineEstimator::add);
                long remaining=rate==null?full:won(BigDecimal.valueOf(month.remainingRevenue()).multiply(rate));
                long cost;
                if(rate!=null)cost=m.equals(base)?add(actualAmount,remaining):won(BigDecimal.valueOf(month.revenue()).multiply(rate));
                else {
                    if(m.equals(base) && !actual.isEmpty()) {full=actualAmount;remaining=0;}
                    cost=full;
                }
                String id=s.id()+"-"+m;
                if(operating) {
                    costs.add(new Cost(id,category,rate==null?Driver.FIXED:Driver.REVENUE,rate==null?full:null,rate,m.atDay(1),m.atEndOfMonth(),null,
                            s.day(),0,PaymentState.UNKNOWN,CashTreatment.SEPARATE_PAYMENT));
                    String origin=user?overrides.getFirst().source():"SYSTEM_ESTIMATED";
                    components.add(new CostComponent(id,rate==null?Driver.FIXED:Driver.REVENUE,category,rate==null?full:null,rate,m.atDay(1),m.atEndOfMonth(),origin));
                    ids.add(id);if(rate==null)fixed=add(fixed,cost);else variable=add(variable,cost);
                    itemEvidence.put(id,new ItemEvidence(id,user?FrozenEstimatedBaseline.Origin.USER_CONFIRMED:FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,
                            user?"유효 기간 내 사용자 확정값으로 같은 분류 추정을 대체합니다.":rate!=null?base.minusMonths(3)+"~"+base.minusMonths(1)+" 완결 3개월 구매액 / POS 매출. 구매와 소비는 다를 수 있습니다.":
                            s.seasonal().isEmpty()?"최근 완결 3개월 반복 지급의 최근 금액을 유지합니다.":"같은 달의 관측 2회 이상을 평균한 공과금 수준입니다.",refs,
                            rate==null?List.of("RECURRENCE_CONTINUATION_ESTIMATED"):List.of("PURCHASE_NOT_CONSUMPTION","FUTURE_PURCHASE_CADENCE_ESTIMATED")));
                }
                if(user && series.stream().filter(other->other.category().equals(category)).count()>1 && (remaining>0 || rate==null)) {
                    blockers.add("USER_COST_PAYMENT_ALLOCATION_UNRESOLVED:"+category);
                    continue;
                }
                if(remaining<=0)continue;
                if(rate==null) {
                    var date=m.atDay(Math.min(s.day(),m.lengthOfMonth()));
                    if(date.isBefore(today))blockers.add("UNRESOLVED_CURRENT_COST_PAYMENT:"+category);
                    else future.add(new EstimatedCashSchedule.Accrual(date,remaining,category,instrument,id));
                } else {
                    var dates=new ArrayList<LocalDate>();
                    var actualDates=new HashSet<LocalDate>();actual.forEach(p->actualDates.add(p.date()));
                    for(var date=m.atDay(1);!date.isAfter(m.atEndOfMonth());date=date.plusDays(1))
                        if(!date.isBefore(today) && date.getDayOfWeek()==s.weekday() && !actualDates.contains(date))dates.add(date);
                    if(dates.isEmpty())dates.add(m.atEndOfMonth());
                    var weights=new TreeMap<String,BigDecimal>();dates.forEach(d->weights.put(d.toString(),BigDecimal.ONE));
                    for(var part:allocate(remaining,weights).entrySet())future.add(new EstimatedCashSchedule.Accrual(LocalDate.parse(part.getKey()),part.getValue(),category,instrument,id+":"+part.getKey()));
                }
            }
            for(var p:purchases)if(category(p.category())!=null && OPERATING.contains(category(p.category())) && YearMonth.from(p.date()).equals(m)) {
                if(p.oneTime()) {
                    fixed=add(fixed,p.amount());String id="one-time-"+costs.size();
                    costs.add(new Cost(id,category(p.category()),Driver.FIXED,p.amount(),null,m.atDay(1),m.atEndOfMonth(),null,p.date().getDayOfMonth(),0,PaymentState.UNKNOWN,CashTreatment.SEPARATE_PAYMENT));
                    components.add(new CostComponent(id,Driver.FIXED,category(p.category()),p.amount(),null,m.atDay(1),m.atEndOfMonth(),"SOURCE_DOCUMENTED"));ids.add(id);
                    itemEvidence.put(id,new ItemEvidence(id,FrozenEstimatedBaseline.Origin.SOURCE_DOCUMENTED,"관측된 일회성 비용으로 발생 월에만 반영합니다.",refs,List.of("ONE_TIME_NOT_RECURRED")));
                } else if(series.stream().noneMatch(s->s.category().equals(category(p.category())) && s.instrument().equals(p.paymentInstrument())))
                    costBlockers.add("UNSUPPORTED_CURRENT_COST_SERIES:"+category(p.category()));
            }
            for(var payment:otherPayments)if(YearMonth.from(payment.dueDate()).equals(m)) {
                fixed=add(fixed,payment.amount());String id="documented-other:"+payment.sourceRef();ids.add(id);
                costs.add(new Cost(id,payment.category(),Driver.FIXED,payment.amount(),null,m.atDay(1),m.atEndOfMonth(),null,
                        payment.dueDate().getDayOfMonth(),0,PaymentState.UNKNOWN,CashTreatment.SEPARATE_PAYMENT));
                components.add(new CostComponent(id,Driver.FIXED,payment.category(),payment.amount(),null,m.atDay(1),m.atEndOfMonth(),"SOURCE_DOCUMENTED"));
                itemEvidence.put(id,new ItemEvidence(id,FrozenEstimatedBaseline.Origin.SOURCE_DOCUMENTED,
                        "원문 예정 보험료를 지급기일에 일회성 비용과 현금 유출로 반영합니다. 보험 보장 기간별 발생주의 배분은 적용하지 않습니다.",refs,
                        List.of("ONE_TIME_ON_DUE_DATE","INSURANCE_ACCRUAL_SIMPLIFIED_TO_PAYMENT_DATE")));
            }
            amounts.put(m,new Amounts(variable,fixed,List.copyOf(ids)));
        }
        // A confirmed value with no observed payment template cannot invent a payment instrument/day.
        for(var c:input.costComponents())if(Set.of("USER_APPROVED","CONFIRMED_RECURRING").contains(c.source())
                && !c.effectiveFrom().isAfter(end) && (c.effectiveTo()==null || !c.effectiveTo().isBefore(base.atDay(1)))
                && series.stream().noneMatch(s->s.category().equals(category(c.category()))))costBlockers.add("USER_COST_PAYMENT_TEMPLATE_MISSING");
        if(feeRate.signum()>0) {
            costs.add(new Cost("commission","COMMISSION",Driver.REVENUE,null,feeRate,base.atDay(1),end,null,1,0,PaymentState.UNKNOWN,CashTreatment.WITHHELD_FROM_REVENUE));
            components.add(new CostComponent("commission",Driver.REVENUE,"COMMISSION",null,feeRate,base.atDay(1),end,"SYSTEM_ESTIMATED"));
            itemEvidence.put("commission",new ItemEvidence("commission",FrozenEstimatedBaseline.Origin.SOURCE_DOCUMENTED,"주간 정산 공제액을 발생 월에 배분하며 별도 현금 유출로 더하지 않습니다.",refs,List.of("GROUPED_WON_ROUNDING")));
        }
        var schedule=new EstimatedCashSchedule(today,end,evidence,blockers,warnings).build(input,daily,receipts,future);
        documentedSchedules &= blockers.isEmpty();
        itemEvidence.put("source-schedules",new ItemEvidence("source-schedules",documentedSchedules?FrozenEstimatedBaseline.Origin.SOURCE_DOCUMENTED:FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,
                documentedSchedules?scheduleDescription:"정산·카드·납부 일정의 원본 근거 또는 지원 조건이 부족합니다. 수치 요약을 실제 지급 조건으로 사용하지 않습니다.",refs,
                documentedSchedules?List.of("SYNTHETIC_WEEKEND_ONLY_CALENDAR"):List.of("SOURCE_SCHEDULE_UNKNOWN")));
        blockers.addAll(costBlockers);warnings.addAll(blockers);
        boolean ready=blockers.isEmpty();boolean costsReady=costBlockers.isEmpty() && !series.isEmpty();
        var diagnostic=new BaselineAssembler().diagnostic(diagnosticInput(input,evidence,blockers));
        // Reconciliation may discover an unpaired transfer while constructing the observed diagnostic.
        if(!blockers.isEmpty()){ready=false;warnings.addAll(blockers);}
        var calculation=new CalculationBaselineAssumptions(1,base.atDay(1),end,new CalculationBaselineAssumptions.Revenue(SourceScope.POS_ONLY,null,Map.of(),List.of(),
                todayRevenue==null?null:new CurrentDay(today,todayRevenue.remainingRevenue())),costs,receipts,List.of(),evidence.taxNotices().isEmpty()?null:
                evidence.taxNotices().stream().filter(t->!t.dueDate().isBefore(today) && YearMonth.from(t.dueDate()).equals(base) && !"PAID".equals(t.status())).map(TaxNotice::amount).reduce(0L,AutomaticBaselineEstimator::add));
        String model=daily.forecast().modelVersion()+"+"+VERSION;
        String hash=AutomaticBaselineIdentity.hash(Arrays.asList(input.asOf(),input.businessId(),input.storeId(),input.currentCashBalance(),input.cashBalanceCoverage(),
                input.salesDays(),input.posObservations(),input.costComponents(),input.assumptions(),input.scheduledCash(),evidence,calculation,daily,model));
        var basis=new ForecastBasis(input.asOf(),base.toString(),model,hash,new TrainingPeriod(daily.forecast().trainingFrom(),daily.forecast().trainingThrough()),
                daily.forecast().model(),daily.forecast().validation(),daily.forecast().selectionReason(),"POS_ONLY",
                new DataQuality(input.revenueCoverage(),daily.forecast().currentMonthComplete(),input.costCoverage(),input.cashCoverage()),List.copyOf(warnings),input.dataProvenance(),input.heldCardEvidence());
        var monthly=new ArrayList<MonthlyBaseline>();var expenses=new ArrayList<OperatingExpense>();var profit=new ArrayList<Profitability>();
        var current=diagnostic.analyzedMonths().stream().filter(m->m.month().equals(base.toString())).findFirst().orElseThrow();
        for(var sale:daily.forecast().months()) {
            var a=amounts.get(sale.month());long variable=add(a.variable(),schedule.fees().getOrDefault(sale.month(),0L));
            Long cost=costsReady?add(variable,a.fixed()):null;
            var ids=new ArrayList<>(a.ids());if(feeRate.signum()>0)ids.add("commission");
            long in=0,out=0;for(var r:schedule.rows())if(YearMonth.from(r.dueDate()).equals(sale.month())){if("IN".equals(r.direction()))in=add(in,r.amount());else out=add(out,r.amount());}
            long actualIn=sale.month().equals(base)?current.cashIn():0,actualOut=sale.month().equals(base)?current.cashOut():0;
            var status=new DataStatus(input.revenueCoverage(),cost==null?Coverage.INCOMPLETE:Coverage.AVAILABLE,ready?Coverage.AVAILABLE:Coverage.INCOMPLETE);
            Long result=cost==null?null:signed(Math.subtractExact(sale.revenue(),cost));
            monthly.add(new MonthlyBaseline(sale.month().toString(),money(sale.revenue()),cost,result,ready?add(actualIn,in):null,ready?add(actualOut,out):null,
                    ready?in:null,ready?out:null,status,daily.forecast().confidence(),ids));
            expenses.add(new OperatingExpense(sale.month().toString(),cost,status.cost(),ids,List.of()));
            profit.add(new Profitability(sale.month().toString(),cost==null?null:variable,cost==null?null:signed(sale.revenue()-variable),cost==null?null:a.fixed(),result,null));
        }
        return new AutomaticBaselineEstimate(calculation,new BaselineProjection(basis,monthly.isEmpty()?null:monthly,components,expenses,profit,diagnostic),
                schedule.rows(),new ApprovedBaselineProjection.Readiness(ready,ready,List.copyOf(warnings)),new ArrayList<>(itemEvidence.values()),hash);
    }
    private static List<Purchase> verifiedPurchases(BaselineInput input,BaselineEvidence e,LocalDate today,Set<String> blockers) {
        var unique=new TreeMap<String,Purchase>();
        for(var p:e.purchases()) {
            require(!p.observedAt().isAfter(input.asOf()) && !p.date().isAfter(today),"Future purchase evidence");money(p.amount());
            var old=unique.putIfAbsent(p.sourceKey(),p);require(old==null || old.equals(p),"Conflicting purchase identity");
            if(category(p.category())==null)blockers.add("UNSUPPORTED_COST_CATEGORY:"+p.category());
            if("보험료".equals(p.category()) && !p.oneTime())blockers.add("INSURANCE_ONE_TIME_EVIDENCE_REQUIRED");
        }
        for(var p:e.bankPostings())if("OUT".equals(p.direction()) && "OWNER_WITHDRAWAL".equals(category(p.category())))
            unique.putIfAbsent(p.sourceKey(),new Purchase(p.sourceKey(),p.date(),p.amount(),"OWNER_WITHDRAWAL",p.categoryOrigin(),p.accountRef(),null,p.oneTime(),p.observedAt()));
        return unique.values().stream().sorted(Comparator.comparing(Purchase::date).thenComparing(Purchase::sourceKey)).toList();
    }
    static List<DocumentedPayment> validatedOtherPayments(BaselineEvidence e,LocalDate today,Set<String> blockers) {
        if(e.otherPayments()==null){blockers.add("OTHER_PAYMENT_DOCUMENT_MISSING");return List.of();}
        var refs=new HashSet<String>();var valid=new ArrayList<DocumentedPayment>();
        for(var p:e.otherPayments()) {
            if(p.sourceRef()==null || p.sourceRef().isBlank() || !refs.add(p.sourceRef())){blockers.add("DUPLICATE_OTHER_PAYMENT_REFERENCE");continue;}
            if(p.dueDate()==null || p.dueDate().isBefore(today) || e.futureScheduleCoveredThrough()==null || p.dueDate().isAfter(e.futureScheduleCoveredThrough())
                    || p.observedAt()==null || p.observedAt().isAfter(e.asOf()) || p.amount()<=0 || p.amount()>MAX_SAFE_AMOUNT
                    || !"OPERATING_COST".equals(p.category()) || !"PLANNED".equals(p.status()) || !"ONE_TIME_ON_DUE_DATE".equals(p.recognition())) {
                blockers.add("UNSUPPORTED_OTHER_PAYMENT");continue;
            }
            valid.add(p);
        }
        return valid;
    }
    private static List<Series> infer(BaselineInput input,BaselineEvidence e,List<Purchase> purchases,YearMonth base,Set<String> blockers,Set<String> warnings) {
        LocalDate from=base.minusMonths(3).atDay(1),through=base.atDay(1).minusDays(1);var complete=new HashSet<>(e.posCompleteDays());
        for(var d=from;!d.isAfter(through);d=d.plusDays(1))if(!complete.contains(d))blockers.add("THREE_COMPLETE_COST_MONTHS_REQUIRED");
        long revenue=input.salesDays().stream().filter(d->!d.knownAt().isAfter(input.asOf()) && !d.date().isBefore(from) && !d.date().isAfter(through))
                .map(RevenueForecaster.SalesDay::revenue).reduce(0L,AutomaticBaselineEstimator::add);
        if(revenue<=0)blockers.add("COST_RATIO_REVENUE_MISSING");
        var groups=new TreeMap<String,List<Purchase>>();
        for(var p:purchases) {
            String c=category(p.category());if(c==null || (!OPERATING.contains(c) && !"OWNER_WITHDRAWAL".equals(c)) || "COMMISSION".equals(c) || p.oneTime())continue;
            if(p.date().isBefore(from) || p.date().isAfter(through))continue;
            String key=c+"|"+p.paymentInstrument()+"|"+(c.equals("MATERIAL_COST")?0:p.date().getDayOfMonth());
            groups.computeIfAbsent(key,k->new ArrayList<>()).add(p);
        }
        var result=new ArrayList<Series>();
        for(var entry:groups.entrySet()) {
            var rows=entry.getValue();String category=category(rows.getFirst().category()),instrument=rows.getFirst().paymentInstrument();
            var months=new TreeMap<YearMonth,Long>();rows.forEach(p->months.merge(YearMonth.from(p.date()),p.amount(),AutomaticBaselineEstimator::add));
            if(months.size()!=3){blockers.add("INCONSISTENT_RECURRING_HISTORY:"+category);continue;}
            long amount=months.lastEntry().getValue();BigDecimal ratio=null;
            var seasonal=new TreeMap<Integer,Long>();
            if(category.equals("MATERIAL_COST")) {
                if(revenue<=0)continue;
                ratio=BigDecimal.valueOf(months.values().stream().reduce(0L,AutomaticBaselineEstimator::add)).divide(BigDecimal.valueOf(revenue),18,RoundingMode.HALF_UP);
                if(ratio.signum()<=0 || ratio.compareTo(BigDecimal.ONE)>0){blockers.add("MATERIAL_RATIO_OUT_OF_RANGE");continue;}
                warnings.add("PURCHASE_NOT_CONSUMPTION");warnings.add("FUTURE_PURCHASE_CADENCE_ESTIMATED");
            } else if(category.equals("UTILITY")) {
                var history=new TreeMap<YearMonth,Long>();
                for(var p:purchases)if("UTILITY".equals(category(p.category())) && p.paymentInstrument().equals(instrument) && !p.oneTime()
                        && p.date().getDayOfMonth()==rows.getFirst().date().getDayOfMonth()
                        && p.date().isBefore(base.atDay(1)) && complete.contains(p.date()))history.merge(YearMonth.from(p.date()),p.amount(),AutomaticBaselineEstimator::add);
                for(int month=1;month<=12;month++){final int n=month;var values=history.entrySet().stream().filter(a->a.getKey().getMonthValue()==n).map(Map.Entry::getValue).toList();
                    if(values.size()>=2)seasonal.put(month,won(BigDecimal.valueOf(values.stream().reduce(0L,AutomaticBaselineEstimator::add)).divide(BigDecimal.valueOf(values.size()),18,RoundingMode.HALF_UP)));}
                warnings.add(seasonal.size()==12?"UTILITY_SEASONAL_LEVEL_ESTIMATED":"UTILITY_RECENT_LEVEL_WHEN_SEASONAL_HISTORY_MISSING");
            } else {
                long min=Collections.min(months.values()),max=Collections.max(months.values());
                if(BigDecimal.valueOf(max-min).compareTo(BigDecimal.valueOf(Math.max(1,min)).multiply(new BigDecimal("0.15")))>0){blockers.add("UNSTABLE_RECURRING_AMOUNT:"+category);continue;}
            }
            var weekdays=new TreeMap<DayOfWeek,Integer>();rows.forEach(p->weekdays.merge(p.date().getDayOfWeek(),1,Integer::sum));
            DayOfWeek weekday=weekdays.entrySet().stream().max(Comparator.<Map.Entry<DayOfWeek,Integer>>comparingInt(Map.Entry::getValue).thenComparing(Map.Entry::getKey)).orElseThrow().getKey();
            result.add(new Series("estimated-"+(result.size()+1),category,instrument,rows.getLast().date().getDayOfMonth(),weekday,ratio,amount,seasonal,rows));
        }
        if(result.stream().noneMatch(s->s.category().equals("MATERIAL_COST")))blockers.add("MATERIAL_COST_EVIDENCE_MISSING");
        if(result.stream().filter(s->s.rate()!=null).map(Series::rate).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(BigDecimal.ONE)>0)blockers.add("MATERIAL_RATIO_OUT_OF_RANGE");
        return result;
    }
    private static List<ReceiptTerm> receiptShares(BaselineInput input,BaselineEvidence evidence,YearMonth base,Set<String> blockers) {
        var amounts=new TreeMap<String,Long>();
        for(var p:input.posObservations())if(!p.excluded() && !p.oneTime() && !p.knownAt().isAfter(input.asOf())
                && !p.date().isBefore(base.minusMonths(3).atDay(1)) && p.date().isBefore(base.atDay(1))) {
            var channel=channel(p.paymentMethod());if(channel==null){blockers.add("UNSUPPORTED_REVENUE_CHANNEL");continue;}
            amounts.merge(channel,p.revenue(),AutomaticBaselineEstimator::add);
        }
        long sum=amounts.values().stream().reduce(0L,AutomaticBaselineEstimator::add);if(sum==0){blockers.add("RECEIPT_SHARES_UNKNOWN");return List.of();}
        var terms=new ArrayList<ReceiptTerm>();BigDecimal allocated=BigDecimal.ZERO;
        for(var entry:amounts.entrySet()) {
            BigDecimal share=entry.getKey().equals(amounts.lastKey())?BigDecimal.ONE.subtract(allocated):BigDecimal.valueOf(entry.getValue()).divide(BigDecimal.valueOf(sum),18,RoundingMode.DOWN);
            allocated=allocated.add(share);BigDecimal fee=BigDecimal.ZERO;
            if(!entry.getKey().equals("CASH")) {
                var rule=evidence.settlementTerms().stream().filter(t->t.channel().equals(entry.getKey())).findFirst();
                if(rule.isEmpty()){blockers.add("SETTLEMENT_TERMS_MISSING:"+entry.getKey());continue;}
                fee=BigDecimal.valueOf(rule.get().deductionBasisPoints(),4);
            }
            terms.add(new ReceiptTerm(entry.getKey(),share,0,fee));
        }
        if(terms.size()!=amounts.size())return List.of();
        return List.copyOf(terms);
    }
    private static boolean priorCurrentDaysComplete(BaselineInput input,BaselineEvidence evidence,YearMonth base,LocalDate today) {
        var documented=new HashSet<>(evidence.posCompleteDays());var observed=new HashSet<LocalDate>();
        for(var day:input.salesDays())if(day.complete() && !day.knownAt().isAfter(input.asOf()))observed.add(day.date());
        for(var date=base.atDay(1);date.isBefore(today);date=date.plusDays(1))
            if(!documented.contains(date) || !observed.contains(date))return false;
        return true;
    }
    private static List<SourceReference> references(BaselineInput input,BaselineEvidence e) {
        var refs=new ArrayList<SourceReference>();
        for(var o:e.origins()) {require(!o.observedAt().isAfter(input.asOf()),"Future source document");refs.add(new SourceReference("source-document:"+o.manifestHash(),o.observedAt()));}
        if(refs.isEmpty())refs.add(new SourceReference("frozen-observation:"+input.businessId()+":"+input.storeId(),input.asOf()));
        return refs.stream().sorted(Comparator.comparing(SourceReference::sourceRef)).distinct().toList();
    }
    private static BaselineInput diagnosticInput(BaselineInput i,BaselineEvidence e,Set<String> blockers) {
        var paired=new HashSet<String>();for(var t:e.internalTransfers()) {
            if(t.verified()){paired.add(t.outgoingKey());paired.add(t.incomingKey());}else blockers.add("INTERNAL_TRANSFER_UNVERIFIED");
        }
        // 진단의 분류별 집계는 공개 거래 분류(TransactionCategory)로 낸다. 근거 문서의 분류(RENT·CARD_PAYMENT…)는
        // 추정기 내부 어휘라 화면·계약에 없다. 같은 거래의 원장 분류를 먼저 쓰고, 없으면 공개 분류로 옮긴다.
        var ledger=new HashMap<String,String>();for(var c:i.actualCash())ledger.put(c.sourceKey(),c.category());
        var actual=new ArrayList<ActualCash>();
        for(var p:e.bankPostings()) {
            require(!p.observedAt().isAfter(i.asOf()) && !p.date().isAfter(i.asOf().atZone(SEOUL).toLocalDate()),"Future bank evidence");
            if(paired.contains(p.sourceKey()))continue;
            if("INTERNAL_TRANSFER".equals(category(p.category())))blockers.add("INTERNAL_TRANSFER_UNVERIFIED");
            String shown=ledger.containsKey(p.sourceKey())?ledger.get(p.sourceKey()):PUBLIC_CATEGORY.get(category(p.category()));
            actual.add(new ActualCash(p.sourceKey(),p.date().atStartOfDay(SEOUL).toInstant(),p.direction(),p.amount(),Objects.requireNonNullElse(shown,"UNKNOWN"),"BANK_TRANSACTION"));
        }
        if(e.bankPostings().isEmpty())actual.addAll(i.actualCash());
        return new BaselineInput(i.asOf(),i.businessId(),i.storeId(),i.currentCashBalance(),i.cashBalanceCoverage(),i.posObservations(),i.salesDays(),List.of(),i.assumptions(),
                i.settlementTerms(),actual,List.of(),i.revenueCoverage(),i.costCoverage(),i.cashCoverage(),i.completeCashMonths(),i.recurringPatternCount(),i.limitations(),i.dataProvenance(),i.heldCardEvidence());
    }
    static String category(String c){if(c==null)return null;return OPERATING.contains(c)||NON_OPERATING.contains(c)?c:CATEGORIES.get(c);}
    static String channel(String c){return switch(c){case "CARD","EASY_PAY"->"CARD";case "DELIVERY","DELIVERY_APP"->"DELIVERY";case "CASH"->"CASH";default->null;};}
    static long won(BigDecimal value){return money(value.setScale(0,RoundingMode.HALF_UP).longValueExact());}
    static long add(long a,long b){return money(Math.addExact(a,b));}
    static long signed(long value){require(value>=-MAX_SAFE_AMOUNT && value<=MAX_SAFE_AMOUNT,"Signed amount overflow");return value;}
    /** Largest remainders, then stable key; works for weights or shares without losing a won. */
    static Map<String,Long> allocate(long total,SortedMap<String,BigDecimal> weights) {
        money(total);var result=new TreeMap<String,Long>();if(weights.isEmpty())return result;
        BigDecimal sum=weights.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);if(sum.signum()==0)return result;
        var remainders=new TreeMap<String,BigDecimal>();long allocated=0;
        for(var e:weights.entrySet()) {var exact=BigDecimal.valueOf(total).multiply(e.getValue()).divide(sum,24,RoundingMode.DOWN);
            long floor=exact.setScale(0,RoundingMode.DOWN).longValueExact();result.put(e.getKey(),floor);allocated=add(allocated,floor);remainders.put(e.getKey(),exact.subtract(BigDecimal.valueOf(floor)));}
        var keys=new ArrayList<>(weights.keySet());keys.sort(Comparator.<String,BigDecimal>comparing(remainders::get).reversed().thenComparing(k->k));
        for(int n=0;n<total-allocated;n++)result.compute(keys.get(n),(k,v)->v+1);
        return result;
    }
}
