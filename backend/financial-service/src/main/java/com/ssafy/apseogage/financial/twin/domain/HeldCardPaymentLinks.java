package com.ssafy.apseogage.financial.twin.domain;

import static com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import java.time.*;
import java.math.*;
import java.util.*;

/** Validates explicit reconciliation against this version's frozen evidence and forecast cost occurrences. */
final class HeldCardPaymentLinks {
    record Links(Set<String> acceptedPayments,Set<String> replacedOccurrences) {}
    static Links resolve(BaselineInput input,ApprovedBaselineAssumptions a,RevenueForecaster.Forecast forecast,
            boolean newlyApproved,Set<String> blockers) {
        var accepted=new HashSet<String>(); var occurrences=new HashSet<String>();
        var usedEvidence=new HashSet<String>();var sourceKinds=new HashMap<String,Set<String>>();
        var evidence=new HashMap<String,HeldCardEvidence>();input.heldCardEvidence().forEach(e->evidence.put(e.evidenceKey(),e));
        for(var p:a.otherPayments()) if(p.heldCardEvidenceKey()!=null) {
            var e=evidence.get(p.heldCardEvidenceKey());
            if(e!=null) sourceKinds.computeIfAbsent(e.sourceId(),k->new HashSet<>()).add(e.kind());
        }
        var duplicateEvidence=new HashSet<String>();var duplicateOccurrences=new HashSet<String>();
        for(var p:a.otherPayments()) if(p.heldCardEvidenceKey()!=null) {
            if(!usedEvidence.add(p.heldCardEvidenceKey()))duplicateEvidence.add(p.heldCardEvidenceKey());
            if(p.replacesCostOccurrence()!=null && !occurrences.add(p.replacesCostOccurrence().cashKey()))duplicateOccurrences.add(p.replacesCostOccurrence().cashKey());
        }
        occurrences.clear();
        var today=input.asOf().atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
        for(var p:a.otherPayments()) if(p.heldCardEvidenceKey()!=null) {
            var e=evidence.get(p.heldCardEvidenceKey());
            boolean valid=e!=null && e.usable() && e.amount()==p.amount() && !p.dueDate().isBefore(today)
                && !duplicateEvidence.contains(p.heldCardEvidenceKey()) && sourceKinds.get(e.sourceId()).size()==1;
            if(p.replacesCostOccurrence()!=null) {
                var target=p.replacesCostOccurrence();var month=target.accrualMonth();
                var cost=a.costs().stream().filter(c->c.id().equals(target.costId())).findFirst().orElse(null);
                var sales=forecast.months().stream().filter(m->m.month().equals(month)).findFirst().orElse(null);
                valid=valid && cost!=null && sales!=null && !duplicateOccurrences.contains(target.cashKey());
                if(valid) {
                    long amount=cost.driver()==BaselineInput.Driver.FIXED?cost.amount():BigDecimal.valueOf(sales.revenue()).multiply(cost.rate()).setScale(0,RoundingMode.HALF_UP).longValueExact();
                    valid=cost.cashTreatment()==CashTreatment.SEPARATE_PAYMENT && wholeMonths(cost.effectiveFrom(),cost.effectiveTo())
                        && !cost.effectiveFrom().isAfter(month.atDay(1)) && !cost.effectiveTo().isBefore(month.atEndOfMonth())
                        && !(month.equals(YearMonth.from(today)) && cost.currentMonthPayment()==PaymentState.PAID) && amount==p.amount();
                }
            }
            if(!valid) {
                if(newlyApproved)throw new IllegalArgumentException("Invalid held-card payment evidence or cost occurrence");
                blockers.add("UNRESOLVED_HELD_CARD_PAYMENT:"+p.id());continue;
            }
            accepted.add(p.id());
            if(p.replacesCostOccurrence()!=null)occurrences.add(p.replacesCostOccurrence().cashKey());
        }
        return new Links(Set.copyOf(accepted),Set.copyOf(occurrences));
    }
}
