package com.ssafy.apseogage.financial.twin.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.apseogage.financial.twin.domain.BaselineEvidence.DocumentedPayment;
import java.time.*;
import java.util.*;

/** Runs only on the scoped, hash-verified captured source document, not user planned cash rows. */
final class DocumentedOtherPayments {
    static List<DocumentedPayment> read(JsonNode doc,Instant observed,Instant asOf,Set<String> blockers) {
        if(!doc.path("futureOtherPayments").isArray()) {blockers.add("OTHER_PAYMENT_DOCUMENT_MISSING");return null;}
        var raw=doc.path("sourceLedger").path("plannedExpenses");
        if(!raw.isArray()){blockers.add("OTHER_PAYMENT_SOURCE_MISSING");return List.of();}
        var result=new ArrayList<DocumentedPayment>();var references=new HashSet<String>();
        var today=asOf.atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
        LocalDate through;
        try {through=LocalDate.parse(doc.path("futureScheduleCoveredThrough").asText());}
        catch(DateTimeException ex){blockers.add("FUTURE_SCHEDULE_COVERAGE_UNKNOWN");return List.of();}
        for(var row:doc.path("futureOtherPayments")) {
            String ref=row.path("sourceRef").asText();
            if(ref.isBlank() || !references.add(ref)){blockers.add("DUPLICATE_OTHER_PAYMENT_REFERENCE");continue;}
            var matches=new ArrayList<JsonNode>();for(var source:raw)if(ref.equals(source.path("sourceRecordId").asText()))matches.add(source);
            if(matches.size()!=1 || !exact(row,matches.getFirst())) {blockers.add("OTHER_PAYMENT_SOURCE_MISMATCH");continue;}
            try {
                LocalDate due=LocalDate.parse(row.path("dueDate").asText());
                if(due.isBefore(today) || due.isAfter(through) || observed.isAfter(asOf)
                        || !row.path("amount").isIntegralNumber() || !row.path("amount").canConvertToLong()
                        || row.path("amount").asLong()<=0 || row.path("amount").asLong()>9_007_199_254_740_991L
                        || !"보험료".equals(row.path("sourceCategory").asText()) || !"OPERATING_COST".equals(row.path("category").asText())
                        || !"PLANNED".equals(row.path("status").asText()) || !"ONE_TIME_ON_DUE_DATE".equals(row.path("recognition").asText())) {
                    blockers.add("UNSUPPORTED_OTHER_PAYMENT");continue;
                }
                result.add(new DocumentedPayment(ref,due,row.path("amount").asLong(),"OPERATING_COST","PLANNED","ONE_TIME_ON_DUE_DATE",observed));
            } catch(DateTimeException ex){blockers.add("UNSUPPORTED_OTHER_PAYMENT");}
        }
        for(var source:raw)if(!references.contains(source.path("sourceRecordId").asText()))blockers.add("OTHER_PAYMENT_SOURCE_UNACCOUNTED");
        return result.stream().sorted(Comparator.comparing(DocumentedPayment::dueDate).thenComparing(DocumentedPayment::sourceRef)).toList();
    }
    private static boolean exact(JsonNode row,JsonNode source) {
        for(String field:List.of("dueDate","amount","status"))if(!row.hasNonNull(field) || !row.path(field).equals(source.path(field)))return false;
        return row.hasNonNull("sourceCategory") && row.path("sourceCategory").equals(source.path("category"));
    }
}
