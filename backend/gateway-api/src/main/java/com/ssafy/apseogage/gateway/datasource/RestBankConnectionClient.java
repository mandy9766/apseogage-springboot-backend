package com.ssafy.apseogage.gateway.datasource;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.*;
import tools.jackson.databind.node.ObjectNode;

@Component
public class RestBankConnectionClient {
    public record Scope(long userId,long businessId,String businessPublicId,Long storeId,String requestId) {}
    public record Reply(int status,JsonNode body) {}
    enum Kind { ACCOUNTS,START,VERIFY,CONNECT,RECONNECT,SYNC,JOB }
    private static final Set<ErrorCode> ERRORS=Set.of(ErrorCode.VALIDATION_ERROR,ErrorCode.RESOURCE_NOT_FOUND,
        ErrorCode.DATA_SOURCE_NOT_FOUND,ErrorCode.DATA_SOURCE_ALREADY_CONNECTED,ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE,
        ErrorCode.POS_RECONNECT_REQUIRES_CONFIRMATION,ErrorCode.BANK_ACCOUNT_VERIFICATION_ALREADY_USED,
        ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED,ErrorCode.BANK_ACCOUNT_NOT_VERIFIED,ErrorCode.BANK_ACCOUNT_VERIFICATION_FAILED,
        ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED,ErrorCode.BANK_ACCOUNT_VERIFICATION_IN_PROGRESS,
        ErrorCode.BANK_ACCOUNT_NO_LONGER_AVAILABLE,ErrorCode.EXTERNAL_AUTH_FAILED,ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE,
        ErrorCode.IDEMPOTENCY_KEY_REUSED,ErrorCode.SYNC_ALREADY_RUNNING,ErrorCode.NO_CONNECTED_DATA_SOURCE,
        ErrorCode.JOB_NOT_FOUND,ErrorCode.RATE_LIMITED);
    private final RestClient client;
    private final ObjectMapper mapper;
    public RestBankConnectionClient(@Value("${apseogage.financial.base-url}") String baseUrl,ObjectMapper mapper){
        client=InternalRestSupport.client(baseUrl,Duration.ofSeconds(5),Duration.ofSeconds(30));this.mapper=mapper;
    }
    Reply call(Scope scope,String path,Object body,UUID key,Kind kind) {
        try {
            var request=client.method(body==null?HttpMethod.GET:HttpMethod.POST).uri("/internal"+path)
                .header("X-Internal-Caller","gateway-api").header("X-User-Id",Long.toString(scope.userId()))
                .header("X-Business-Id",Long.toString(scope.businessId())).header("X-Business-Public-Id",scope.businessPublicId())
                .header("X-Request-Id",scope.requestId());
            if(scope.storeId()!=null)request.header("X-Store-Id",scope.storeId().toString());
            if(key!=null)request.header("Idempotency-Key",key.toString());
            if(body!=null)request.contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(mapper.writeValueAsString(body));
            var result=request.retrieve().toEntity(String.class);
            int status=result.getStatusCode().value();
            boolean allowed=switch(kind){case START,CONNECT -> status==200 || status==201;case SYNC -> status==200 || status==202;default -> status==200;};
            if(!allowed || result.getBody()==null)throw unavailable();
            return new Reply(status,project(mapper.readTree(result.getBody()),kind));
        }catch(RestClientResponseException e){throw mapped(e);}
        catch(BusinessException e){throw e;}
        catch(RuntimeException e){throw unavailable();}
    }
    private BusinessException mapped(RestClientResponseException e){
        try{
            var body=mapper.readTree(e.getResponseBodyAsString());
            var code=ErrorCode.valueOf(body.path("code").asText());
            if(!ERRORS.contains(code) || code.status().value()!=e.getStatusCode().value())return unavailable();
            // Only the remaining-attempt count is public. Provider diagnostics never leave this boundary.
            var details=new ArrayList<ErrorResponse.FieldError>();
            if(code==ErrorCode.BANK_ACCOUNT_VERIFICATION_FAILED && body.path("details").isArray())
                for(var detail:body.path("details"))if("attemptsRemaining".equals(detail.path("field").asText()) && detail.path("reason").asText().matches("[0-9]{1,2}"))
                    details.add(ErrorResponse.FieldError.of("attemptsRemaining",detail.path("reason").asText()));
            return new BusinessException(code,details);
        }catch(RuntimeException ignored){return unavailable();}
    }
    private JsonNode project(JsonNode n,Kind kind){
        if(!n.isObject())throw unavailable();
        if(kind==Kind.ACCOUNTS){
            if(!n.path("accounts").isArray())throw unavailable();
            var out=mapper.createObjectNode();
            if(n.hasNonNull("seedVersion")) {
                if(!"MOCK".equals(n.path("provider").asText()) || !"MOCK".equals(n.path("adapterMode").asText())
                    || !text(n,"seedVersion").matches("[0-9]+\\.[0-9]+\\.[0-9]+")) throw unavailable();
                out.put("provider","MOCK");out.put("adapterMode","MOCK");out.put("seedVersion",text(n,"seedVersion"));
            }
            var accounts=out.putArray("accounts");
            for(var a:n.path("accounts")){
                text(a,"accountId");text(a,"bankName");masked(a);number(a,"balance");bool(a,"connected");
                accounts.add(fields(a,"accountId bankName accountNumberMasked accountType balance connected"));
            }
            // 시드 라우팅 사업장만 채워진다. 없으면 빈 배열 — 화면은 항상 배열을 받는다.
            var loans=out.putArray("loanAccounts");
            if(n.has("loanAccounts")) {
                if(!n.path("loanAccounts").isArray())throw unavailable();
                for(var l:n.path("loanAccounts")){
                    text(l,"loanId");text(l,"productName");number(l,"outstandingBalance");bool(l,"connected");
                    loans.add(fields(l,"loanId productName outstandingBalance connected"));
                }
            }
            return out;
        }
        String idField=switch(kind){case START,VERIFY -> "verificationId";case CONNECT,RECONNECT -> "dataSourceId";default -> "jobId";};
        String prefix=switch(kind){case START,VERIFY -> "av";case CONNECT,RECONNECT -> "ds";default -> "job";};
        publicId(n,idField,prefix);text(n,"status");
        if(kind==Kind.START || kind==Kind.VERIFY || kind==Kind.CONNECT || kind==Kind.RECONNECT)masked(n);
        if(kind==Kind.START){text(n,"challengeHint");number(n,"attemptsRemaining");timestamp(n,"expiresAt");timestamp(n,"createdAt");}
        if(kind==Kind.VERIFY){if(!"VERIFIED".equals(n.path("status").asText()))throw unavailable();timestamp(n,"verifiedAt");timestamp(n,"usableUntil");}
        if(kind==Kind.CONNECT || kind==Kind.RECONNECT){
            if(!"CONNECTED".equals(n.path("status").asText()) || !Set.of("REAL","MOCK").contains(text(n,"adapterMode")))throw unavailable();
            text(n,"nextAction");timestamp(n,kind==Kind.CONNECT?"createdAt":"reconnectedAt");
        }
        if(kind==Kind.SYNC || kind==Kind.JOB){
            if(!Set.of("QUEUED","RUNNING","SUCCEEDED","FAILED","CANCELLED").contains(n.path("status").asText()))throw unavailable();
            if(!Set.of("INITIAL_SYNC","INCREMENTAL_SYNC").contains(text(n,"type")))throw unavailable();timestamp(n,"acceptedAt");
        }
        if(kind==Kind.JOB){
            publicId(n,"requestedJobId","job");bool(n,"partial");number(n,"processedCount");
            var out=fields(n,"jobId requestedJobId type status partial acceptedAt completedAt processedCount");
            if(!n.path("sources").isArray())throw unavailable();var sources=out.putArray("sources");
            for(var s:n.path("sources")){publicId(s,"dataSourceId","ds");text(s,"status");bool(s,"partial");bool(s,"retriable");number(s,"processedCount");sources.add(fields(s,"dataSourceId status partial processedCount errorCode retriable"));}
            return out;
        }
        return fields(n,switch(kind){
            case START -> "verificationId status verificationMethod bankName accountNumberMasked challengeHint challengeCode attemptsRemaining expiresAt createdAt";
            case VERIFY -> "verificationId status bankName accountNumberMasked verifiedAt usableUntil";
            case CONNECT -> "dataSourceId type status adapterMode seedVersion displayName accountNumberMasked nextAction createdAt";
            case RECONNECT -> "dataSourceId type status adapterMode displayName accountNumberMasked nextAction reconnectedAt";
            case SYNC -> "jobId requestId type status acceptedAt";
            default -> throw unavailable();
        });
    }
    private ObjectNode fields(JsonNode n,String fields){
        var out=mapper.createObjectNode();
        for(String f:fields.split(" "))if(n.has(f)){
            var value=n.get(f);
            if(value.isObject() || value.isArray() || (value.isTextual() && value.asText().length()>2000))throw unavailable();
            out.set(f,value);
        }
        return out;
    }
    private static String text(JsonNode n,String f){var v=n.path(f);if(!v.isTextual() || v.asText().isBlank() || v.asText().length()>2000)throw unavailable();return v.asText();}
    private static void publicId(JsonNode n,String f,String p){if(!text(n,f).matches(p+"_[A-Za-z0-9]{26}"))throw unavailable();}
    private static void masked(JsonNode n){var v=n.path("accountNumberMasked");if(v.isMissingNode() || v.isNull())return;String s=text(n,"accountNumberMasked");if(!s.matches("[0-9* -]+") || !s.contains("*") || s.replaceAll("[^0-9]","").length()>8)throw unavailable();}
    private static void number(JsonNode n,String f){if(!n.path(f).isIntegralNumber() || !n.path(f).canConvertToLong())throw unavailable();}
    private static void bool(JsonNode n,String f){if(!n.path(f).isBoolean())throw unavailable();}
    private static void timestamp(JsonNode n,String f){java.time.OffsetDateTime.parse(text(n,f));}
    private static BusinessException unavailable(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
}
