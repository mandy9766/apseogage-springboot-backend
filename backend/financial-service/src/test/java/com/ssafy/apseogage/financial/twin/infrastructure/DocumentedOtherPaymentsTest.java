package com.ssafy.apseogage.financial.twin.infrastructure;

import static org.assertj.core.api.Assertions.*;
import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

class DocumentedOtherPaymentsTest {
    static final Instant AS_OF=Instant.parse("2026-07-01T03:00:00Z");
    static final ObjectMapper JSON=new ObjectMapper();
    @Test void supportedInvoiceRequiresExactRawPlannedLink() throws Exception {
        var blockers=new TreeSet<String>();assertThat(read(document(),blockers)).hasSize(1);assertThat(blockers).isEmpty();
        var changed=document();((ObjectNode)changed.path("sourceLedger").path("plannedExpenses").get(0)).put("amount",480001);
        blockers.clear();assertThat(read(changed,blockers)).isEmpty();assertThat(blockers).contains("OTHER_PAYMENT_SOURCE_MISMATCH");
    }
    @Test void absentDocumentAndUnlistedRawInvoiceStayUnknown() throws Exception {
        var absent=document();absent.remove("futureOtherPayments");var blockers=new TreeSet<String>();
        assertThat(read(absent,blockers)).isNull();assertThat(blockers).contains("OTHER_PAYMENT_DOCUMENT_MISSING");
        var omitted=document();omitted.putArray("futureOtherPayments");blockers.clear();
        assertThat(read(omitted,blockers)).isEmpty();assertThat(blockers).contains("OTHER_PAYMENT_SOURCE_UNACCOUNTED");
    }
    @Test void duplicateExpiredUnsupportedAndOutOfCoverageAreRejected() throws Exception {
        for(String mutation:List.of("duplicate","past","coverage","category","status","recognition")) {
            var doc=document();var row=(ObjectNode)doc.path("futureOtherPayments").get(0);var raw=(ObjectNode)doc.path("sourceLedger").path("plannedExpenses").get(0);
            switch(mutation) {
                case "duplicate"->((com.fasterxml.jackson.databind.node.ArrayNode)doc.path("futureOtherPayments")).add(row.deepCopy());
                case "past"->{row.put("dueDate","2026-06-30");raw.put("dueDate","2026-06-30");}
                case "coverage"->doc.put("futureScheduleCoveredThrough","2026-09-30");
                case "category"->row.put("category","MATERIAL_COST");
                case "status"->{row.put("status","CONFIRMED");raw.put("status","CONFIRMED");}
                default->row.put("recognition","MONTHLY");
            }
            var blockers=new TreeSet<String>();read(doc,blockers);assertThat(blockers).as(mutation).isNotEmpty();
        }
    }
    static ObjectNode document() throws Exception {return (ObjectNode)JSON.readTree("""
        {"futureScheduleCoveredThrough":"2027-06-30",
         "futureOtherPayments":[{"sourceRef":"insurance","dueDate":"2026-10-15","amount":480000,"sourceCategory":"보험료","category":"OPERATING_COST","status":"PLANNED","recognition":"ONE_TIME_ON_DUE_DATE"}],
         "sourceLedger":{"plannedExpenses":[{"sourceRecordId":"insurance","dueDate":"2026-10-15","amount":480000,"category":"보험료","status":"PLANNED"}]}}
        """);}
    @SuppressWarnings("unchecked") static List<?> read(JsonNode doc,Set<String> blockers) throws Exception {
        Class<?> type=null;try{type=Class.forName("com.ssafy.apseogage.financial.twin.infrastructure.DocumentedOtherPayments");}catch(ClassNotFoundException ignored){}
        assertThat(type).as("Documented invoices require a source relationship resolver").isNotNull();
        var method=type.getDeclaredMethod("read",JsonNode.class,Instant.class,Instant.class,Set.class);method.setAccessible(true);
        return (List<?>)method.invoke(null,doc,AS_OF,AS_OF,blockers);
    }
}
