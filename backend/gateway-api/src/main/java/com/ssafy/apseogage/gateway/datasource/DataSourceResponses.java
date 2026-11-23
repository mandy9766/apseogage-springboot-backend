package com.ssafy.apseogage.gateway.datasource;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.gateway.common.error.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/** Explicit public projection: arbitrary internal fields are never serialized. */
public final class DataSourceResponses {
    private DataSourceResponses() {}
    public record SourceList(List<Source> sources,Readiness analysisReadiness) {}
    public record Readiness(boolean ready,List<String> missing,String confidenceLevel,String reason) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Source(String dataSourceId,String type,String status,String adapterMode,String seedVersion,
        String displayName,String accountNumberMasked,Long currentBalance,String collectedFrom,String collectedTo,
        List<Gap> collectionGaps,long transactionCount,String lastSucceededAt,SourceError error,List<Job> recentSyncJobs) {}
    public record Gap(String from,String to,String reason) {}
    public record SourceError(String code,String message,String hint) {}
    public record Job(String jobId,String type,String status,long processedCount,String finishedAt) {}
    public record Retention(long keptTransactions,List<String> affectedFeatures,String policy) {}
    public record Disconnected(String dataSourceId,String status,Retention dataRetention,boolean credentialRevoked) {}

    static Disconnected disconnected(JsonNode n,String expectedId) {
        object(n);var retention=n.path("dataRetention");object(retention);
        if(!expectedId.equals(required(n,"dataSourceId")) || !n.path("credentialRevoked").isBoolean()) throw invalid();
        return new Disconnected(expectedId,choice(n,"status","DISCONNECTED"),new Retention(count(retention,"keptTransactions"),
            array(retention.path("affectedFeatures"),DataSourceResponses::text),required(retention,"policy")),n.path("credentialRevoked").booleanValue());
    }

    static SourceList list(JsonNode node) {
        object(node);
        JsonNode r=node.path("analysisReadiness"); object(r);
        if(!r.path("ready").isBoolean()) throw invalid();
        return new SourceList(array(node.path("sources"),n -> source(n,false)),
            new Readiness(r.path("ready").booleanValue(),array(r.path("missing"),DataSourceResponses::text),
                choice(r,"confidenceLevel","HIGH","MEDIUM","LOW"),required(r,"reason")));
    }
    static Source source(JsonNode n,boolean detail) {
        if(detail && n.path("recentSyncJobs").size()>5) throw invalid();
        object(n);
        String id=required(n,"dataSourceId");
        if(!id.matches("ds_[A-Za-z0-9]{26}")) throw invalid();
        String mode=choice(n,"adapterMode","REAL","MOCK","FILE");
        String seed=mode.equals("MOCK") ? required(n,"seedVersion") : null;
        String masked=optional(n,"accountNumberMasked");
        if(masked!=null && (!masked.matches("[0-9* -]+") || !masked.contains("*") || masked.replaceAll("[^0-9]","").length()>8)) throw invalid();
        return new Source(id,choice(n,"type","BANK_ACCOUNT","POS","CARD_SETTLEMENT","DELIVERY_SETTLEMENT","LOAN","HELD_CARD"),
            choice(n,"status","CONNECTING","CONNECTED","PARTIAL","FAILED","DISCONNECTED"),mode,seed,
            required(n,"displayName"),masked,nullableNumber(n,"currentBalance"),date(n,"collectedFrom"),date(n,"collectedTo"),
            array(n.path("collectionGaps"),g -> new Gap(requiredDate(g,"from"),requiredDate(g,"to"),
                choice(g,"reason","PROVIDER_LIMIT","CONNECTION_FAILED","NO_SOURCE_DATA"))),
            count(n,"transactionCount"),timestamp(n,"lastSucceededAt"),error(n.path("error")),
            detail ? array(n.path("recentSyncJobs"),DataSourceResponses::job) : null);
    }
    private static Job job(JsonNode n) {
        object(n); String id=required(n,"jobId"); if(!id.matches("job_[A-Za-z0-9]{26}")) throw invalid();
        return new Job(id,choice(n,"type","INITIAL_SYNC","INCREMENTAL_SYNC"),
            choice(n,"status","QUEUED","RUNNING","SUCCEEDED","FAILED","CANCELLED"),count(n,"processedCount"),timestamp(n,"finishedAt"));
    }
    private static SourceError error(JsonNode n) {
        if(n==null || n.isNull() || n.isMissingNode()) return null;
        object(n); String code=required(n,"code"); if(!code.matches("[A-Z][A-Z0-9_]{0,79}")) throw invalid();
        // Stored upstream messages may contain provider diagnostics. Only public fixed messages leave Gateway.
        return switch(code) {
            case "POS_UNAUTHORIZED" -> new SourceError(code,"POS 인증이 만료되었습니다.","재연결 또는 표준 파일 업로드로 진행할 수 있습니다.");
            case "EXTERNAL_AUTH_FAILED" -> new SourceError(code,"연결 인증을 확인해 주세요.","다시 연결하면 수집을 이어갈 수 있습니다.");
            case "EXTERNAL_PROVIDER_UNAVAILABLE" -> new SourceError(code,"연동 기관에 연결하지 못했습니다.","잠시 후 다시 시도하거나 표준 파일 업로드로 진행할 수 있습니다.");
            default -> new SourceError(code,"데이터 소스 연결 상태를 확인해 주세요.","연결 상태를 확인하고 다시 연결해 주세요.");
        };
    }
    private static void object(JsonNode n) { if(n==null || !n.isObject()) throw invalid(); }
    private static String text(JsonNode n) {
        if(!n.isTextual() || n.asText().isBlank() || n.asText().length()>2000) throw invalid(); return n.asText();
    }
    private static String required(JsonNode n,String key) { return text(n.path(key)); }
    private static String optional(JsonNode n,String key) { var v=n.path(key); return v.isMissingNode() || v.isNull() ? null : text(v); }
    private static String choice(JsonNode n,String key,String... values) {
        String value=required(n,key); if(!Arrays.asList(values).contains(value)) throw invalid(); return value;
    }
    private static long number(JsonNode n) { if(!n.isIntegralNumber() || !n.canConvertToLong()) throw invalid(); return n.longValue(); }
    private static long count(JsonNode n,String key) { long v=number(n.path(key)); if(v<0) throw invalid(); return v; }
    private static Long nullableNumber(JsonNode n,String key) { var v=n.path(key); return v.isMissingNode() || v.isNull() ? null : number(v); }
    private static String date(JsonNode n,String key) { String v=optional(n,key); if(v!=null) try { LocalDate.parse(v); } catch(RuntimeException e) { throw invalid(); } return v; }
    private static String requiredDate(JsonNode n,String key) { String v=date(n,key); if(v==null) throw invalid(); return v; }
    private static String timestamp(JsonNode n,String key) { String v=optional(n,key); if(v!=null) try { OffsetDateTime.parse(v); } catch(RuntimeException e) { throw invalid(); } return v; }
    private static <T> List<T> array(JsonNode n,Function<JsonNode,T> convert) {
        if(!n.isArray()) throw invalid(); var result=new ArrayList<T>(); for(JsonNode item:n) result.add(convert.apply(item)); return List.copyOf(result);
    }
    private static BusinessException invalid() { return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
}
