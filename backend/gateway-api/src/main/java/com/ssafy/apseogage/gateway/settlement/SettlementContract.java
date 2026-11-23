package com.ssafy.apseogage.gateway.settlement;

import static com.ssafy.apseogage.gateway.settlement.SettlementResponses.*;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/** Reject malformed success rather than fabricating zero amounts or completed matching. */
final class SettlementContract {
    static final Set<String> CHANNELS = Set.of("CARD", "DELIVERY", "EASY_PAY");
    static final Set<String> STATUSES = Set.of("PENDING", "MATCHED", "DELAYED", "AMOUNT_MISMATCH", "UNMATCHED", "PARTIAL");
    static final Set<String> MATCH_STATUSES = Set.of("MATCHED", "UNMATCHED");
    static final long SAFE = 9007199254740991L;
    static BusinessException invalid() { return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    static JsonNode field(JsonNode n, String key) {
        if (n == null || !n.isObject() || !n.has(key)) throw invalid();
        return n.get(key);
    }
    static String text(JsonNode n, String k, boolean nullable) {
        var v = field(n,k);
        if (nullable && v.isNull()) return null;
        if (!v.isTextual()) throw invalid();
        return v.asText();
    }
    static String code(JsonNode n, String k, Set<String> allowed, boolean nullable) {
        var v = text(n,k,nullable);
        if (v != null && !allowed.contains(v)) throw invalid();
        return v;
    }
    static String id(JsonNode n, String k, String prefix, boolean nullable) {
        var v=text(n,k,nullable);
        if (v != null && !v.matches(prefix+"[A-Za-z0-9]{1,64}")) throw invalid();
        return v;
    }
    static Long number(JsonNode n, String k, boolean nullable, boolean signed) {
        var v=field(n,k);
        if(nullable && v.isNull()) return null;
        if(!v.isIntegralNumber() || !v.canConvertToLong()) throw invalid();
        long value=v.longValue();
        if(value > SAFE || value < (signed ? -SAFE : 0)) throw invalid();
        return value;
    }
    static BigDecimal decimal(JsonNode n, String k, boolean nullable) {
        var v=field(n,k);
        if(nullable && v.isNull()) return null;
        if(!v.isNumber()) throw invalid();
        var d=v.decimalValue();
        if(d.abs().compareTo(BigDecimal.valueOf(SAFE)) > 0) throw invalid();
        return d;
    }
    static String date(JsonNode n, String k, boolean nullable, boolean offset) {
        var v=text(n,k,nullable);
        if(v!=null) try { if(offset) OffsetDateTime.parse(v); else LocalDate.parse(v); }
        catch(RuntimeException e) { throw invalid(); }
        return v;
    }
    static <T> List<T> array(JsonNode n, String k, Function<JsonNode,T> convert) {
        var v=field(n,k);
        if(!v.isArray()) throw invalid();
        var values=new ArrayList<T>();
        for(var item:v) values.add(convert.apply(item));
        return List.copyOf(values);
    }
    static Settlements settlements(JsonNode n) {
        var s=field(n,"summary");
        return new Settlements(array(n,"content",SettlementContract::item),
            new Summary(number(s,"expectedTotal",false,false),number(s,"depositedTotal",false,false),
                number(s,"unmatchedCount",false,false),decimal(s,"averageLagDays",true)));
    }
    static Item item(JsonNode n) {
        Long lag=number(n,"settlementLagDays",true,true);
        if(lag!=null && (lag>Integer.MAX_VALUE || lag<Integer.MIN_VALUE)) throw invalid();
        return new Item(id(n,"settlementId","sch_",false),code(n,"platform",CHANNELS,false),
            date(n,"salesDate",false,false),number(n,"grossSalesAmount",false,false),
            number(n,"feeAmount",false,false),number(n,"deductionAmount",false,false),
            number(n,"expectedSettlementAmount",false,false),date(n,"expectedSettlementDate",false,false),
            number(n,"actualDepositAmount",true,false),date(n,"actualDepositDate",true,false),
            number(n,"settlementDiffAmount",true,true),lag==null?null:lag.intValue(),
            code(n,"reconciliationStatus",STATUSES,false),code(n,"cashFlowStatus",Set.of("OBSERVED","EXPECTED"),false));
    }
    static Reconciliations reconciliations(JsonNode n) {
        return new Reconciliations(array(n,"content",v->new Reconciliation(
            id(v,"reconciliationId","rcn_",true),code(v,"status",MATCH_STATUSES,false),
            code(v,"side",Set.of("EXPECTED","DEPOSIT"),false),id(v,"eventId","cfe_",false),
            code(v,"platform",CHANNELS,true),number(v,"amount",false,false),date(v,"expectedAt",true,false),
            array(v,"candidateMatches",SettlementContract::candidate))));
    }
    static Candidate candidate(JsonNode n) {
        var score=decimal(n,"score",false);
        if(score.signum()<0 || score.compareTo(BigDecimal.ONE)>0) throw invalid();
        return new Candidate(id(n,"eventId","cfe_",false),number(n,"amount",false,false),
            date(n,"occurredAt",false,true),score,number(n,"lagDays",false,true));
    }
    static Linked linked(JsonNode n) {
        var rebuild=field(n,"twinRebuildRequired");
        if(!rebuild.isBoolean()) throw invalid();
        return new Linked(id(n,"reconciliationId","rcn_",false),code(n,"status",MATCH_STATUSES,false),
            number(n,"diffAmount",false,true),number(n,"lagDays",false,true),rebuild.booleanValue());
    }
}
