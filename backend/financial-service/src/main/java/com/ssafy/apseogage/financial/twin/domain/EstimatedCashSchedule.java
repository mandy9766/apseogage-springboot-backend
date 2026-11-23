package com.ssafy.apseogage.financial.twin.domain;

import static com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import static com.ssafy.apseogage.financial.twin.domain.AutomaticBaselineEstimator.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineProjection.FutureCash;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** Dated execution truth. Numeric receipt/payment fields in estimate summaries do not drive this ledger. */
final class EstimatedCashSchedule {
    record Accrual(LocalDate date,long amount,String category,String instrument,String key) {}
    record Result(List<FutureCash> rows,Map<YearMonth,Long> fees) {}
    private final LocalDate today,end;
    private final BaselineEvidence evidence;
    private final Set<String> blockers,warnings;
    private final Map<String,FutureCash> rows=new TreeMap<>();
    private final Map<YearMonth,Long> fees=new TreeMap<>();
    EstimatedCashSchedule(LocalDate today,LocalDate end,BaselineEvidence evidence,Set<String> blockers,Set<String> warnings) {
        this.today=today;this.end=end;this.evidence=evidence;this.blockers=blockers;this.warnings=warnings;
    }
    Result build(BaselineInput input,RevenueForecaster.DailyForecast forecast,List<ReceiptTerm> shares,List<Accrual> futurePurchases) {
        receipts(input,forecast,shares);
        purchases(futurePurchases);
        obligations();
        var sourceKeys=new HashSet<String>();
        evidence.settlements().forEach(s->sourceKeys.add(s.sourceKey()));evidence.cardBills().forEach(b->sourceKeys.add(b.sourceKey()));
        for(var s:input.scheduledCash()) {
            if(s.reconciliation()==BaselineInput.Reconciliation.MATCHED || !s.pendingAt(input.asOf()))continue;
            if(sourceKeys.contains(s.sourceKey()))continue;
            if(s.reconciliation()==BaselineInput.Reconciliation.UNKNOWN){blockers.add("UNRESOLVED_SCHEDULE");continue;}
            // A distinct user key does not establish an obligation distinct from a source bill or inferred recurrence.
            if(Boolean.TRUE.equals(s.userPlanned()))blockers.add("USER_PLANNED_SOURCE_RELATION_UNRESOLVED");
            else blockers.add("UNMAPPED_SOURCE_SCHEDULE");
        }
        var values=rows.values().stream().sorted(Comparator.comparing(FutureCash::dueDate).thenComparing(FutureCash::sourceKey)).toList();
        if(values.stream().anyMatch(r->r.dueDate().isAfter(end)))warnings.add("PAYMENTS_OUTSIDE_HORIZON");
        return new Result(values,Collections.unmodifiableMap(fees));
    }
    private void receipts(BaselineInput input,RevenueForecaster.DailyForecast forecast,List<ReceiptTerm> shares) {
        var terms=new TreeMap<String,SettlementTerms>();
        for(var t:evidence.settlementTerms()) {
            if(terms.putIfAbsent(t.channel(),t)!=null)blockers.add("DUPLICATE_SETTLEMENT_TERMS");
            if(!"Monday-Sunday sales".equals(t.grouping()) || t.lagBusinessDays()<0 || t.lagBusinessDays()>30
                    || t.deductionBasisPoints()<0 || t.deductionBasisPoints()>=10000)blockers.add("UNSUPPORTED_SETTLEMENT_TERMS");
        }
        var groups=new TreeMap<String,TreeMap<LocalDate,Long>>();
        for(var p:input.posObservations())if(!p.excluded() && !p.oneTime() && !p.knownAt().isAfter(input.asOf()) && !p.date().isAfter(today)) {
            String channel=channel(p.paymentMethod());if(channel==null){blockers.add("UNSUPPORTED_REVENUE_CHANNEL");continue;}
            if("CASH".equals(channel))continue;
            String key=weekKey(channel,p.date());
            groups.computeIfAbsent(key,k->new TreeMap<>()).merge(p.date(),money(p.revenue()),AutomaticBaselineEstimator::add);
        }
        for(var d:forecast.days())if(d.remainingRevenue()>0) {
            var weights=new TreeMap<String,BigDecimal>();shares.forEach(s->weights.put(s.id(),s.share()));
            for(var part:allocate(d.remainingRevenue(),weights).entrySet()) {
                if(part.getKey().equals("CASH"))put(new FutureCash("cash-sales:"+d.date(),d.date(),"IN",part.getValue(),"SALES"));
                else groups.computeIfAbsent(weekKey(part.getKey(),d.date()),k->new TreeMap<>()).merge(d.date(),part.getValue(),AutomaticBaselineEstimator::add);
            }
        }
        var documented=new TreeMap<String,Settlement>();
        for(var s:evidence.settlements()) {
            String key=weekKey(s.channel(),s.periodFrom());
            // First imported week can begin after Monday; the documented period remains authoritative.
            if(s.periodTo().isBefore(s.periodFrom()) || s.periodTo().isAfter(monday(s.periodFrom()).plusDays(6)))blockers.add("UNSUPPORTED_SETTLEMENT_PERIOD");
            if(documented.putIfAbsent(key,s)!=null)blockers.add("DUPLICATE_SETTLEMENT_PERIOD");
            require(s.gross()==add(s.net(),s.deduction()),"Settlement amount mismatch");
            if(!s.paymentVerified()) {
                if(!Set.of("PENDING","SCHEDULED","EXPECTED").contains(s.sourceStatus()))blockers.add("SETTLEMENT_PAYMENT_UNVERIFIED");
                else put(new FutureCash("settlement:"+s.sourceRef(),s.dueDate(),"IN",s.net(),"SALES"));
            }
        }
        for(var entry:groups.entrySet()) {
            String channel=entry.getKey().substring(0,entry.getKey().indexOf(':'));
            var t=terms.get(channel);if(t==null){blockers.add("SETTLEMENT_TERMS_MISSING:"+channel);continue;}
            long gross=entry.getValue().values().stream().reduce(0L,AutomaticBaselineEstimator::add);
            var source=documented.get(entry.getKey());
            long fee;
            if(source!=null) {
                if(source.gross()!=gross)blockers.add("SETTLEMENT_SALES_RELATION_MISMATCH");
                fee=source.deduction();
            } else {
                fee=won(BigDecimal.valueOf(gross).multiply(BigDecimal.valueOf(t.deductionBasisPoints(),4)));
                LocalDate due=businessDays(monday(entry.getValue().firstKey()).plusDays(6),t.lagBusinessDays());
                if(gross>0)put(new FutureCash("weekly-sales:"+entry.getKey(),due,"IN",gross-fee,"SALES"));
            }
            var weights=new TreeMap<String,BigDecimal>();
            entry.getValue().forEach((d,v)->weights.merge(YearMonth.from(d).toString(),BigDecimal.valueOf(v),BigDecimal::add));
            if(gross>0)allocate(fee,weights).forEach((m,v)->fees.merge(YearMonth.parse(m),v,AutomaticBaselineEstimator::add));
        }
    }
    private void purchases(List<Accrual> future) {
        var terms=new TreeMap<String,CardTerms>();
        for(var t:evidence.cardTerms()) {
            if(terms.putIfAbsent(t.cardRef(),t)!=null)blockers.add("DUPLICATE_CARD_TERMS");
            if(t.closeDay()<1 || t.closeDay()>31 || t.paymentDayNextMonth()<1 || t.paymentDayNextMonth()>31
                    || !"next banking day".equals(t.weekendAdjustment()) || !evidence.includedAccounts().contains(t.accountRef()))blockers.add("UNSUPPORTED_CARD_TERMS");
        }
        var bills=new TreeMap<String,CardBill>();
        for(var b:evidence.cardBills()) {
            if(bills.putIfAbsent(b.sourceRef(),b)!=null)blockers.add("DUPLICATE_CARD_BILL");
            if(b.paymentVerified())continue;
            if(b.paidDate()!=null){blockers.add("CARD_PAYMENT_UNVERIFIED");continue;}
            put(new FutureCash("card-bill:"+b.sourceRef(),b.dueDate(),"OUT",b.amount(),"CARD_PAYMENT"));
        }
        var cycles=new TreeMap<String,FutureCash>();
        for(var p:evidence.purchases())if(evidence.includedCards().contains(p.paymentInstrument())) {
            if(p.billRef()!=null) {
                var b=bills.get(p.billRef());
                if(b==null || !b.cardRef().equals(p.paymentInstrument()))blockers.add("PURCHASE_BILL_LINK_UNRESOLVED");
                continue;
            }
            cardAccrual(new Accrual(p.date(),p.amount(),category(p.category()),p.paymentInstrument(),p.sourceKey()),terms,cycles);
        }
        for(var p:future) {
            if(terms.containsKey(p.instrument()))cardAccrual(p,terms,cycles);
            else if(evidence.includedAccounts().contains(p.instrument()))put(new FutureCash("purchase:"+p.key(),p.date(),"OUT",p.amount(),p.category()));
            else blockers.add("PURCHASE_PAYMENT_INSTRUMENT_UNKNOWN");
        }
        cycles.values().forEach(this::put);
    }
    private void cardAccrual(Accrual p,Map<String,CardTerms> terms,Map<String,FutureCash> cycles) {
        var t=terms.get(p.instrument());if(t==null){blockers.add("CARD_TERMS_MISSING");return;}
        if(t.closeDay()<1 || t.closeDay()>31 || t.paymentDayNextMonth()<1 || t.paymentDayNextMonth()>31)return;
        YearMonth cycle=YearMonth.from(p.date());
        if(p.date().getDayOfMonth()>Math.min(t.closeDay(),cycle.lengthOfMonth()))cycle=cycle.plusMonths(1);
        YearMonth pay=cycle.plusMonths(1);LocalDate due=nextBankingDay(pay.atDay(Math.min(t.paymentDayNextMonth(),pay.lengthOfMonth())));
        String key="card-unbilled:"+p.instrument()+":"+cycle;
        var old=cycles.get(key);cycles.put(key,new FutureCash(key,due,"OUT",add(old==null?0:old.amount(),p.amount()),"CARD_PAYMENT"));
    }
    private void obligations() {
        for(var p:validatedOtherPayments(evidence,today,blockers))
            put(new FutureCash("documented-other:"+p.sourceRef(),p.dueDate(),"OUT",p.amount(),p.category()));
        for(var t:evidence.taxNotices()) {
            if("PAID".equals(t.status())) {
                if(t.dueDate().isAfter(today))blockers.add("FUTURE_TAX_MARKED_PAID");
                continue;
            }
            if(!Set.of("SCHEDULED","PENDING","EXPECTED").contains(t.status())){blockers.add("TAX_STATUS_UNKNOWN");continue;}
            put(new FutureCash("tax:"+t.sourceKey(),t.dueDate(),"OUT",t.amount(),"TAX"));
        }
        for(var l:evidence.loanInstallments()) {
            if(l.paymentVerified())continue;
            if(!Set.of("SCHEDULED","PENDING","EXPECTED").contains(l.sourceStatus())){blockers.add("LOAN_PAYMENT_UNVERIFIED");continue;}
            put(new FutureCash("loan-principal:"+l.sourceRef(),l.dueDate(),"OUT",l.principal(),"LOAN_PRINCIPAL"));
            put(new FutureCash("loan-interest:"+l.sourceRef(),l.dueDate(),"OUT",l.interest(),"LOAN_INTEREST"));
        }
    }
    private void put(FutureCash row) {
        if(row.amount()==0)return;
        if(row.dueDate().isBefore(today)){blockers.add("OVERDUE_UNRESOLVED_CASH:"+row.category());return;}
        var old=rows.putIfAbsent(row.sourceKey(),row);
        require(old==null || old.equals(row),"Conflicting cash identity");
    }
    static LocalDate monday(LocalDate d){return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));}
    static String weekKey(String channel,LocalDate d){return channel+":"+monday(d);}
    static LocalDate nextBankingDay(LocalDate date) {while(date.getDayOfWeek()==DayOfWeek.SATURDAY || date.getDayOfWeek()==DayOfWeek.SUNDAY)date=date.plusDays(1);return date;}
    static LocalDate businessDays(LocalDate date,int days){for(int n=0;n<days;n++)date=nextBankingDay(date.plusDays(1));return date;}
}
