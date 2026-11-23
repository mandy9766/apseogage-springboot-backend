package com.ssafy.apseogage.gateway.transaction;

import static com.ssafy.apseogage.gateway.transaction.TransactionResponses.*;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/** Validate before projecting: a malformed success is unavailable, never a fabricated empty list. */
final class TransactionContract {
    static final Set<String> CATEGORIES=Set.of("SALES","MATERIAL_COST","PAYROLL","FIXED_OPEX","VARIABLE_OPEX","FACILITY","FINANCE_COST","DEBT_PRINCIPAL","FINANCE_INCOME","TAX_ETC","INTERNAL_TRANSFER","OWNER_INJECTION","OWNER_WITHDRAWAL","UNKNOWN");
    static final Set<String> DIRECTIONS=Set.of("IN","OUT");
    static final Set<String> SCOPES=Set.of("THIS_ONLY","SAME_MERCHANT");
    static final Set<String> STATUSES=Set.of("OBSERVED","EXPECTED","PLANNED","SCENARIO");
    static final Set<String> CLASSIFICATIONS=Set.of("FINANCIAL_DATA","MERCHANT_RULE","AI_INTERPRETED","USER_INPUT","UNCLASSIFIED");
    static final Set<String> EVENTS=Set.of("BANK_TRANSACTION","POS_SALE","SETTLEMENT","PAYROLL","RENT","UTILITY","MATERIAL","LOAN_REPAYMENT","TAX","EQUIPMENT","INTERNAL_TRANSFER","OWNER_INJECTION","OWNER_WITHDRAWAL","USER_PLANNED");
    static final Set<String> SOURCES=Set.of("BANK","POS","SETTLEMENT_FILE","LOAN","USER","SCENARIO");
    static final Set<String> REASONS=Set.of("PERSONAL","INTERNAL_TRANSFER","OTHER");
    static BusinessException invalid(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
    static JsonNode field(JsonNode n,String key){if(n==null||!n.isObject()||!n.has(key))throw invalid(); return n.get(key);}
    static String text(JsonNode n,String k,boolean nullable){var v=field(n,k);if(nullable&&v.isNull())return null;if(!v.isTextual())throw invalid();return v.asText();}
    static String code(JsonNode n,String k,Set<String> allowed,boolean nullable){var v=text(n,k,nullable);if(v!=null&&!allowed.contains(v))throw invalid();return v;}
    static long number(JsonNode n,String k){var v=field(n,k);if(!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<0||v.longValue()>9007199254740991L)throw invalid();return v.longValue();}
    static int integer(JsonNode n,String k){long v=number(n,k);if(v>Integer.MAX_VALUE)throw invalid();return(int)v;}
    static boolean bool(JsonNode n,String k){var v=field(n,k);if(!v.isBoolean())throw invalid();return v.booleanValue();}
    static String date(JsonNode n,String k,boolean nullable){var v=text(n,k,nullable);if(v!=null)try{OffsetDateTime.parse(v);}catch(RuntimeException e){throw invalid();}return v;}
    static String id(JsonNode n,String k,String prefix,boolean nullable){var v=text(n,k,nullable);if(v!=null&&!v.matches(prefix+"[A-Za-z0-9]+"))throw invalid();return v;}
    static <T> List<T> array(JsonNode n,String key,int max,Function<JsonNode,T> convert){var a=field(n,key);if(!a.isArray()||a.size()>max)throw invalid();var out=new ArrayList<T>();for(var v:a)out.add(convert.apply(v));return List.copyOf(out);}
    static PageInfo page(JsonNode n){int size=integer(n,"size"),number=integer(n,"number"),pages=integer(n,"totalPages");long total=number(n,"totalElements");boolean next=bool(n,"hasNext");if(size<1||size>100||pages!=(total+size-1)/size||next!=((long)number+1<pages))throw invalid();return new PageInfo(number,size,total,pages,next);}
    static Page list(JsonNode n){var p=page(field(n,"page"));var rows=array(n,"content",p.size(),TransactionContract::item);var s=field(n,"summary");return new Page(rows,p,new Summary(number(s,"totalIn"),number(s,"totalOut"),number(s,"unclassifiedCount")));}
    static Item item(JsonNode n){var confidence=field(n,"confidence");if(!confidence.isNull()&&(!confidence.isNumber()||confidence.decimalValue().signum()<0||confidence.decimalValue().compareTo(java.math.BigDecimal.ONE)>0))throw invalid();var version=field(n,"twinVersion");return new Item(id(n,"eventId","cfe_",false),code(n,"eventType",EVENTS,false),code(n,"direction",DIRECTIONS,false),number(n,"amount"),code(n,"status",STATUSES,false),date(n,"occurredAt",true),date(n,"expectedAt",true),code(n,"category",CATEGORIES,false),text(n,"counterparty",true),text(n,"memo",true),text(n,"description",true),code(n,"sourceType",SOURCES,false),text(n,"sourceId",true),id(n,"recurringPatternId","rp_",true),confidence.isNull()?null:confidence.decimalValue(),code(n,"classificationSource",CLASSIFICATIONS,false),bool(n,"needsReview"),bool(n,"excluded"),version.isNull()?null:number(n,"twinVersion"),bool(n,"oneTime"));}
    static RulePage rules(JsonNode n){var p=page(field(n,"page"));return new RulePage(array(n,"content",p.size(),v->new Rule(id(v,"ruleId","rule_",false),text(v,"counterpartyPattern",true),code(v,"category",CATEGORIES,true),bool(v,"excluded"),code(v,"excludeReason",REASONS,true),number(v,"appliedCount"),code(v,"createdBy",Set.of("USER_INPUT","MERCHANT_RULE"),false),date(v,"createdAt",false),bool(v,"revertible"))),p);}
    static Change change(JsonNode n,String requested){String actual=id(n,"transactionId","cfe_",false);if(!actual.equals(requested))throw invalid();var r=field(n,"createdRule");return new Change(actual,code(n,"category",CATEGORIES,true),code(n,"classificationSource",CLASSIFICATIONS,false),bool(n,"excluded"),code(n,"appliedScope",SCOPES,false),number(n,"affectedTransactionCount"),r.isNull()?null:new CreatedRule(id(r,"ruleId","rule_",false),text(r,"counterpartyPattern",true),bool(r,"revertible")),text(n,"memo",true),bool(n,"twinRebuildRequired"),bool(n,"oneTime"));}
    static ClassificationScope scope(JsonNode n,long privateStore,String publicStore){var m=field(n,"matchCondition");if(number(m,"storeId")!=privateStore)throw invalid();String token=text(n,"scopeToken",false);if(token.isBlank())throw invalid();return new ClassificationScope(code(n,"appliedScope",SCOPES,false),new Match(text(m,"counterparty",true),code(m,"direction",DIRECTIONS,false),publicStore,date(m,"periodFrom",true),date(m,"periodTo",true)),number(n,"affectedTransactionCount"),array(n,"sample",100,v->new Sample(id(v,"transactionId","cfe_",false),date(v,"occurredAt",true),number(v,"amount"),code(v,"category",CATEGORIES,true))),token);}
    static Proposal proposal(JsonNode n, String requested) {
        String actual = id(n, "transactionId", "cfe_", false);
        var confidence = field(n, "confidence");
        String reason = text(n, "reason", false);
        if (!actual.equals(requested) || !confidence.isNumber() || confidence.decimalValue().signum() < 0
            || confidence.decimalValue().compareTo(java.math.BigDecimal.ONE) > 0 || reason.isBlank()
            || reason.length() > 500 || !bool(n, "needsConfirmation")) throw invalid();
        String category = code(n, "category", CATEGORIES, false);
        String source = code(n, "source", Set.of("MERCHANT_RULE", "AI_INTERPRETED", "UNCLASSIFIED", "USER_INPUT"), false);
        if (source.equals("AI_INTERPRETED") && (category.equals("UNKNOWN") || confidence.decimalValue().compareTo(new java.math.BigDecimal("0.60")) < 0)) throw invalid();
        return new Proposal(actual, category, confidence.decimalValue(), source, reason, true);
    }
    static Revert revert(JsonNode n,String requested){String id=id(n,"ruleId","rule_",false);if(!id.equals(requested))throw invalid();return new Revert(id,number(n,"revertedCount"),number(n,"skippedCount"),bool(n,"twinRebuildRequired"));}
}
