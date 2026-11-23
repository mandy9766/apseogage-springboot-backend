package com.ssafy.apseogage.gateway.importfile;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.error.ErrorResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Private HTTP transport; never passes through upstream raw bodies or external scope headers. */
@Component
public class RestDeliveryImportClient {
    public static final int MAX_BYTES=20*1024*1024;
    private static final int MAX_PUBLIC_DETAILS=20;
    private static final int MAX_PUBLIC_FIELD_LENGTH=80;
    private static final int MAX_PUBLIC_REASON_LENGTH=240;
    private final RestClient client;
    private final ObjectMapper mapper;
    public record Scope(long userId,long businessId,Long storeId,String requestId) {
        Scope forStore(long id) { return new Scope(userId,businessId,id,requestId); }
    }
    public record Reply<T>(int status,T body) {}
    public record PrivateJob(long storeId,JsonNode job) {}
    public RestDeliveryImportClient(@Value("${apseogage.financial.base-url:http://financial-service:8081}") String baseUrl,ObjectMapper mapper) {
        SimpleClientHttpRequestFactory factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        // Validation includes private S3 PUT (Financial overall storage timeout is 60s).
        factory.setReadTimeout(Duration.ofSeconds(70));
        client=RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();this.mapper=mapper;
    }
    public ImportResponses.Validation validate(Scope scope,MultipartFile file,String type,String platform) {
        return validate(scope,file,type,platform,null);
    }
    public ImportResponses.Validation validate(Scope scope,MultipartFile file,String type,String platform,String provenance) {
        if(file.getSize()>MAX_BYTES) throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        byte[] bytes;
        try(var input=file.getInputStream()) { bytes=input.readNBytes(MAX_BYTES+1); }
        catch(IOException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
        if(bytes.length>MAX_BYTES) throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        var form=new LinkedMultiValueMap<String,Object>();
        String filename=file.getOriginalFilename()==null?("POS_STANDARD".equals(type)?"upload.csv":"upload.xlsx"):file.getOriginalFilename();
        // Filename cannot inject multipart headers; FormHttpMessageConverter generates a new boundary.
        String safeName=filename.replace('\r','_').replace('\n','_').replace('"','_');
        form.add("file",new ByteArrayResource(bytes){@Override public String getFilename(){return safeName;}});
        form.add("importType",type);form.add("platform",platform);
        if(provenance!=null) form.add("provenance",provenance);
        return decode(exchange(scope,HttpMethod.POST,"/internal/imports/validate",null,form,MediaType.MULTIPART_FORM_DATA).body(),ImportResponses.Validation.class);
    }
    public Reply<ImportResponses.Acceptance> accept(Scope scope,UUID key,ImportResponses.Intake body) {
        var response=exchange(scope,HttpMethod.POST,"/internal/imports",key,body,MediaType.APPLICATION_JSON);
        return new Reply<>(response.status(),decode(response.body(),ImportResponses.Acceptance.class));
    }
    /** 시연 가게 불러오기. {@code kind} 는 컨트롤러가 고정한 {@code pos}·{@code settlements} 뿐이다. */
    public Reply<ImportResponses.Acceptance> demoSeedImport(Scope scope,UUID key,String kind) {
        var response=exchange(scope,HttpMethod.POST,"/internal/demo-seed-imports/"+kind,key,null,null);
        return new Reply<>(response.status(),decode(response.body(),ImportResponses.Acceptance.class));
    }
    /** 켜진 시연 가게는 버전이 있어야 하고, 꺼진 가게는 버전을 싣지 않는다. 어긋나면 fail-closed. */
    public ImportResponses.DemoSeedStatus demoSeedStatus(Scope scope) {
        var status=decode(exchange(scope,HttpMethod.GET,"/internal/demo-seed",null,null,null).body(),ImportResponses.DemoSeedStatus.class);
        if(status.enabled()!=(status.seedVersion()!=null && !status.seedVersion().isBlank())) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return status;
    }
    public ImportResponses.Result result(Scope scope,String id) {
        return decode(exchange(scope,HttpMethod.GET,"/internal/imports/"+segment(id),null,null,null).body(),ImportResponses.Result.class);
    }
    public PrivateJob job(Scope scope,String id) {
        JsonNode wrapper=exchange(scope,HttpMethod.GET,"/internal/import-jobs/"+segment(id),null,null,null).body();
        long store=wrapper.path("storeId").asLong(0);
        if(store<=0 || !wrapper.path("job").isObject()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new PrivateJob(store,wrapper.get("job"));
    }
    public Reply<ImportResponses.RetryAcceptance> retry(Scope scope,String id,UUID key) {
        var reply=exchange(scope,HttpMethod.POST,"/internal/import-jobs/"+segment(id)+"/retry",key,null,null);
        if(reply.body().path("storeId").asLong(0)!=scope.storeId()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new Reply<>(reply.status(),decode(reply.body().path("job"),ImportResponses.RetryAcceptance.class));
    }
    public <T> T decode(JsonNode node,Class<T> type) {
        try { return mapper.treeToValue(node,type); }
        catch(RuntimeException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
    private Reply<JsonNode> exchange(Scope scope,HttpMethod method,String path,UUID key,Object body,MediaType type) {
        try {
            var spec=client.method(method).uri(path).header("X-Internal-Caller","gateway-api")
                .header("X-User-Id",Long.toString(scope.userId())).header("X-Business-Id",Long.toString(scope.businessId()))
                .header("X-Request-Id",scope.requestId());
            if(scope.storeId()!=null) spec.header("X-Store-Id",scope.storeId().toString());
            if(key!=null) spec.header("Idempotency-Key",key.toString());
            if(type!=null) spec.contentType(type);
            if(body!=null) spec.body(body);
            var response=spec.retrieve().toEntity(String.class);
            if(response.getBody()==null) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
            return new Reply<>(response.getStatusCode().value(),mapper.readTree(response.getBody()));
        } catch(HttpClientErrorException e) {
            ErrorCode code=ErrorCode.SERVICE_UNAVAILABLE;
            List<ErrorResponse.FieldError> details=List.of();
            try {
                JsonNode error=mapper.readTree(e.getResponseBodyAsString());
                String name=error.path("code").asText();
                ErrorCode candidate=ErrorCode.valueOf(name);
                if(candidate.status().value()==e.getStatusCode().value()) {
                    code=candidate;
                    details=publicValidationDetails(candidate,error.path("details"));
                }
            } catch(RuntimeException ignored) { /* malformed/unknown errors fail closed, never echo raw text */ }
            throw new BusinessException(code,details);
        } catch(RestClientException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
        catch(BusinessException e) { throw e; }
        catch(RuntimeException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
    private static List<ErrorResponse.FieldError> publicValidationDetails(ErrorCode code,JsonNode details) {
        if((code!=ErrorCode.FILE_COLUMN_MISSING && code!=ErrorCode.UNSUPPORTED_FILE_TYPE) || !details.isArray()) return List.of();
        var safe=new ArrayList<ErrorResponse.FieldError>();
        for(JsonNode detail:details) {
            if(safe.size()>=MAX_PUBLIC_DETAILS) break;
            if(!detail.isObject() || !detail.path("field").isTextual() || !detail.path("reason").isTextual()) continue;
            String field=detail.path("field").asText();
            String reason=detail.path("reason").asText();
            if(field.isBlank() || reason.isBlank() || field.length()>MAX_PUBLIC_FIELD_LENGTH || reason.length()>MAX_PUBLIC_REASON_LENGTH) continue;
            safe.add(ErrorResponse.FieldError.of(field,reason));
        }
        return List.copyOf(safe);
    }
    private static String segment(String id) {
        if(id==null || !id.matches("[A-Za-z0-9_]+")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return id;
    }
}
