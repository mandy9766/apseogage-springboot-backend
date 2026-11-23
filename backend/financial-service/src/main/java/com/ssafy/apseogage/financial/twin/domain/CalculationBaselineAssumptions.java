package com.ssafy.apseogage.financial.twin.domain;

import static com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Numerical calculation inputs. Evidence is separate; no user approval is implied. */
public record CalculationBaselineAssumptions(int schemaVersion,LocalDate effectiveFrom,LocalDate effectiveTo,
        Revenue revenue,List<Cost> costs,List<ReceiptTerm> receipts,List<Payment> otherPayments,Long taxReserveAmount) {
    public CalculationBaselineAssumptions {
        require(schemaVersion==1,"Unsupported calculation assumption schema");
        Objects.requireNonNull(effectiveFrom);Objects.requireNonNull(effectiveTo);
        require(!effectiveTo.isBefore(effectiveFrom) && wholeMonths(effectiveFrom,effectiveTo),"Invalid calculation period");
        Objects.requireNonNull(revenue);costs=List.copyOf(costs);receipts=List.copyOf(receipts);otherPayments=List.copyOf(otherPayments);
        unique(costs.stream().map(Cost::id).toList());unique(receipts.stream().map(ReceiptTerm::id).toList());
        unique(otherPayments.stream().map(Payment::id).toList());
        if(!receipts.isEmpty()) require(receipts.stream().map(ReceiptTerm::share).reduce(BigDecimal.ZERO,BigDecimal::add)
                .compareTo(BigDecimal.ONE)==0,"Receipt shares must sum to one");
        var fees=receipts.stream().map(r->r.share().multiply(r.feeRate())).reduce(BigDecimal.ZERO,BigDecimal::add);
        var withheld=costs.stream().filter(c->c.cashTreatment()==CashTreatment.WITHHELD_FROM_REVENUE)
                .map(Cost::rate).reduce(BigDecimal.ZERO,BigDecimal::add);
        require(fees.compareTo(withheld)==0,"Withheld commission must equal weighted receipt fee rate");
        if(taxReserveAmount!=null) money(taxReserveAmount);
    }
    public record Revenue(SourceScope sourceScope,BigDecimal monthlyGrowthRate,Map<Integer,BigDecimal> seasonality,
            List<LocalDate> closedDates,CurrentDay currentDay) {
        public Revenue {
            Objects.requireNonNull(sourceScope);seasonality=Collections.unmodifiableMap(new TreeMap<>(seasonality));
            closedDates=List.copyOf(closedDates);
            require(new HashSet<>(closedDates).size()==closedDates.size(),"Duplicate closed date");
            if(monthlyGrowthRate!=null) require(monthlyGrowthRate.compareTo(BigDecimal.ONE.negate())>0
                    && monthlyGrowthRate.compareTo(BigDecimal.ONE)<=0,"Invalid growth");
            seasonality.forEach((m,v)->require(m!=null && m>=1 && m<=12 && v!=null && v.signum()>=0
                    && v.compareTo(BigDecimal.valueOf(MAX_SAFE_AMOUNT))<=0,"Invalid seasonality"));
        }
    }
    private static void unique(List<String> ids) {
        require(ids.size()<=366 && new HashSet<>(ids).size()==ids.size(),"Duplicate or excessive calculation items");
    }
}
