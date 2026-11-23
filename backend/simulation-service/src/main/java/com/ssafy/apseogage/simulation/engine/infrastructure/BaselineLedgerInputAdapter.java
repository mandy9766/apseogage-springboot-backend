package com.ssafy.apseogage.simulation.engine.infrastructure;

import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.*;
import com.ssafy.apseogage.simulation.engine.domain.*;
import java.time.*;
import java.util.*;

/** Schema 2/3 share a dated, reconciled ledger. Observation quality is not execution readiness. */
final class BaselineLedgerInputAdapter {
    public static final long MAX_SAFE_AMOUNT = 9_007_199_254_740_991L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private BaselineLedgerInputAdapter() {}


    public static ApprovedBaselineInputAdapter.Adapted adapt(Map<String,Object> body, long business, long store, long version, Money reserve) {
        try { return validate(body,business,store,version,reserve); }
        catch (RuntimeException invalid) {
            // Never retain response values or nested parser exceptions in public failures.
            throw new IllegalArgumentException("FIN-I01 approved baseline is incomplete or invalid");
        }
    }

    private static ApprovedBaselineInputAdapter.Adapted validate(Map<String,Object> body,long business,long store,long version,Money reserve) {
        require(business>0 && store>0 && version>0);
        require(integer(body.get("businessId"))==business && integer(body.get("storeId"))==store
                && integer(body.get("versionNo"))==version);
        long versionId=integer(body.get("twinVersionId")); require(versionId>0);
        Instant asOf=Instant.parse(string(body.get("asOf")));
        LocalDate date=asOf.atZone(SEOUL).toLocalDate(); YearMonth first=YearMonth.from(date);
        LocalDate end=first.plusMonths(11).atEndOfMonth();
        boolean estimated=body.get("estimatedBaseline")!=null;
        require(!(body.get("approvedBaseline")!=null && estimated));
        Map<?,?> approved=object(body.get(estimated?"estimatedBaseline":"approvedBaseline"));
        int inputVersion=estimated?3:2;
        require(integer(approved.get("inputVersion"))==inputVersion);
        String hash=string(approved.get("assumptionVersion")); require(hash.matches("[0-9a-f]{64}"));
        if(!estimated) {
            require(integer(approved.get("approvedByUserId"))>0);
            require(!Instant.parse(string(approved.get("confirmedAt"))).isAfter(asOf));
        } else {
            require(!approved.containsKey("approvedByUserId") && !approved.containsKey("confirmedAt")
                    && !approved.containsKey("userConfirmed") && !approved.containsKey("confirmations"));
            require(Instant.parse(string(approved.get("asOf"))).equals(asOf));
            require("SYSTEM_ESTIMATED".equals(approved.get("origin")));
            evidence(approved,asOf);
        }
        Map<?,?> assumptions=object(approved.get("assumptions"));
        require(integer(assumptions.get("schemaVersion"))==1);
        if(estimated) require(!assumptions.containsKey("confirmations") && !assumptions.containsKey("userConfirmed"));
        require(!LocalDate.parse(string(assumptions.get("effectiveFrom"))).isAfter(first.atDay(1))
                && !LocalDate.parse(string(assumptions.get("effectiveTo"))).isBefore(end));
        boolean hasContext=approved.containsKey("userId") || approved.containsKey("requestId") || approved.containsKey("minimumReserveAmount");
        Long actor=null, capturedReserve=null; String request=null;
        require(!estimated || hasContext);
        if(hasContext) {
            actor=integer(approved.get("userId")); require(actor>0);
            request=string(approved.get("requestId")); require(request.matches("[A-Za-z0-9_.:-]{1,100}"));
            capturedReserve=nonnegative(approved.get("minimumReserveAmount"));
        }
        nonnegative(reserve.won());
        Map<?,?> ready=object(approved.get("readiness"));
        require(Boolean.TRUE.equals(ready.get("monthly")) && ready.get("daily") instanceof Boolean);
        var limits=new LinkedHashSet<>(strings(body.get("limitations"))); limits.addAll(strings(ready.get("limitations")));
        Map<?,?> basis=object(body.get("forecastBasis"));
        require(Instant.parse(string(basis.get("asOf"))).equals(asOf) && first.toString().equals(basis.get("baseMonth"))
                && hash.equals(basis.get("assumptionVersion")) && "POS_ONLY".equals(basis.get("sourceScope")));
        if(estimated) require(string(approved.get("modelVersion")).equals(basis.get("modelVersion")));
        var provenance=new BaselineProvenance(asOf,string(basis.get("modelVersion")),hash,"POS_ONLY");
        Map<?,?> quality=object(basis.get("dataQuality"));
        status(quality.get("revenueCoverage"));status(quality.get("costCoverage"));status(quality.get("cashCoverage"));
        require(quality.get("currentMonthComplete") instanceof Boolean);
        var mtd=object(body.get("monthToDate")); long start=signed(mtd.get("monthStartBalance"));
        long actualIn=nonnegative(mtd.get("actualCashIn")), actualOut=nonnegative(mtd.get("actualCashOut"));
        long current=signed(body.get("currentCashBalance"));
        require(Math.subtractExact(Math.addExact(start,actualIn),actualOut)==current);
        Set<String> keys=new HashSet<>(), withheldKeys=new HashSet<>();
        for(Object raw:array(assumptions.get("costs"))) {
            var cost=object(raw);
            if("WITHHELD_FROM_REVENUE".equals(cost.get("cashTreatment")))
                for(int i=0;i<12;i++) withheldKeys.add("cost:"+string(cost.get("id"))+":"+first.plusMonths(i));
        }
        var entries=new ArrayList<CashflowEntry>(); long[] in=new long[12],out=new long[12];
        for(Object raw:array(approved.get("futureCash"))) {
            var row=object(raw); String key=string(row.get("sourceKey"));
            require(keys.add(key)); LocalDate due=LocalDate.parse(string(row.get("dueDate"))); require(!due.isBefore(date));
            String direction=string(row.get("direction")); require(Set.of("IN","OUT").contains(direction));
            long amount=nonnegative(row.get("amount")); String category=string(row.get("category"));
            require(!("OUT".equals(direction) && withheldKeys.contains(key)));
            entries.add(new CashflowEntry(due,Money.of("IN".equals(direction)?amount:-amount),CashflowEntry.Origin.EXPECTED,key,category,null));
            if(!due.isAfter(end)) {
                int index=(int)java.time.temporal.ChronoUnit.MONTHS.between(first,YearMonth.from(due));
                if("IN".equals(direction)) in[index]=Math.addExact(in[index],amount); else out[index]=Math.addExact(out[index],amount);
            } else require(limits.contains("PAYMENTS_OUTSIDE_HORIZON"));
        }
        var rows=array(body.get("monthlyBaseline")); require(rows.size()==12);
        var revenue=new ArrayList<Money>(); boolean revenueReady=true;
        String forecastConfidence="HIGH";
        for(int i=0;i<12;i++) {
            var row=object(rows.get(i)); require(first.plusMonths(i).toString().equals(row.get("month")));
            String monthlyConfidence=confidence(row.get("confidence")); strings(row.get("assumptions"));
            if("LOW".equals(monthlyConfidence) || "HIGH".equals(forecastConfidence)) forecastConfidence=monthlyConfidence;
            var states=object(row.get("dataStatus")); status(states.get("revenue"));status(states.get("cost"));status(states.get("cash"));
            if(row.get("revenue")==null) {require(!"AVAILABLE".equals(states.get("revenue")));revenueReady=false;}
            else revenue.add(Money.of(signed(row.get("revenue"))));
            if(row.get("cost")!=null) nonnegative(row.get("cost")); else require(!"AVAILABLE".equals(states.get("cost")));
            require(nonnegative(row.get("remainingCashIn"))==in[i] && nonnegative(row.get("remainingCashOut"))==out[i]);
            require(nonnegative(row.get("cashIn"))==Math.addExact(i==0?actualIn:0,in[i])
                    && nonnegative(row.get("cashOut"))==Math.addExact(i==0?actualOut:0,out[i]));
        }
        var expenses=MonthlyBaselineInputAdapter.expenses(body,first,true);
        if(expenses!=null) expenses.values().forEach(m -> nonnegative(m.won()));
        // The observation header remains valid metadata; a run uses the lowest frozen forecast grade.
        confidence(body.get("confidenceLevel")); var limitations=List.copyOf(limits);
        var monthly=new MonthlyProjectionInput(store,version,date,date,Money.of(current),Money.of(start),Money.of(actualIn),Money.of(actualOut),reserve,null,end,forecastConfidence,limitations,entries);
        var daily=Boolean.TRUE.equals(ready.get("daily"))?new DailyLedgerInput(store,version,date,date,Money.of(current),reserve,forecastConfidence,limitations,entries):null;
        return new ApprovedBaselineInputAdapter.Adapted(new ProjectionInputs(daily,monthly,versionId,revenueReady?revenue:null,expenses,provenance),actor,request,capturedReserve,inputVersion,estimated?object(approved):Map.of());
    }

    private static void evidence(Map<?,?> estimated,Instant asOf) {
        var rows=array(estimated.get("evidence")); require(!rows.isEmpty());var ids=new HashSet<String>();
        for(Object raw:rows) {
            var item=object(raw);require(ids.add(string(item.get("itemId"))));
            require(Set.of("SYSTEM_ESTIMATED","SOURCE_DOCUMENTED","USER_CONFIRMED").contains(item.get("origin")));
            string(item.get("method"));strings(item.get("limitations"));
            var refs=array(item.get("sourceRefs"));require(!refs.isEmpty());
            for(Object reference:refs) {
                var ref=object(reference);string(ref.get("sourceRef"));
                require(!Instant.parse(string(ref.get("observedAt"))).isAfter(asOf));
            }
        }
    }

    public static long integer(Object value) {return MonthlyBaselineInputAdapter.integer(value);}
    private static long signed(Object value) {long n=integer(value);require(n>=-MAX_SAFE_AMOUNT && n<=MAX_SAFE_AMOUNT);return n;}
    private static long nonnegative(Object value) {long n=signed(value);require(n>=0);return n;}
    private static void status(Object v){require("AVAILABLE".equals(v)||"INCOMPLETE".equals(v));}
    private static String confidence(Object v){require(Set.of("HIGH","MEDIUM","LOW").contains(v));return (String)v;}
    private static String string(Object v){require(v instanceof String && !((String)v).isBlank());return (String)v;}
    private static Map<?,?> object(Object v){require(v instanceof Map);return (Map<?,?>)v;}
    private static List<?> array(Object v){require(v instanceof List);return (List<?>)v;}
    private static List<String> strings(Object v){return array(v).stream().map(BaselineLedgerInputAdapter::string).toList();}
    private static void require(boolean condition){if(!condition)throw new IllegalArgumentException();}
}
