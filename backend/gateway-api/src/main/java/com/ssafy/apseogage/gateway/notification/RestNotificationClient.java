package com.ssafy.apseogage.gateway.notification;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.notification.NotificationResponses.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Explicit private transport with one shared deadline covering connect, response headers and complete body. */
@Component
public class RestNotificationClient {
    private static final Duration BUDGET=Duration.ofSeconds(2);
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(BUDGET).followRedirects(HttpClient.Redirect.NEVER).build();
    private final String baseUrl;
    private final ObjectMapper mapper;
    public record Scope(long userId,long businessId,String requestId) {}
    public RestNotificationClient(@Value("${apseogage.notification.base-url:http://notification-service:8083}") String baseUrl,ObjectMapper mapper) {
        this.baseUrl=baseUrl.replaceAll("/+$","");this.mapper=mapper;
    }
    public AlertList list(Scope scope,Map<String,String> params) {
        // Controller has validated every key/value against a finite grammar: no arbitrary URI or query forwarding.
        String query=params.entrySet().stream().map(e->e.getKey()+"="+e.getValue()).collect(Collectors.joining("&"));
        return exchange(scope,"GET","/internal/alerts?"+query,null,AlertList.class,null,
            Integer.parseInt(params.get("page")),Integer.parseInt(params.get("size")));
    }
    public Detail detail(Scope scope,String id) { return exchange(scope,"GET","/internal/alerts/"+id,null,Detail.class,id,null,null); }
    public ReadResult read(Scope scope,String id,ReadRequest body) { return exchange(scope,"PATCH","/internal/alerts/"+id,body,ReadResult.class,id,null,null); }
    public ReadAllResult readAll(Scope scope,ReadAllRequest body) { return exchange(scope,"POST","/internal/alerts/read-all",body,ReadAllResult.class,null,null,null); }
    public Preferences preferences(Scope scope) { return exchange(scope,"GET","/internal/notification-preferences",null,Preferences.class,null,null,null); }
    public PreferenceUpdate updatePreferences(Scope scope,PreferenceRequest body) { return exchange(scope,"PUT","/internal/notification-preferences",body,PreferenceUpdate.class,null,null,null); }
    private <T> T exchange(Scope scope,String method,String path,Object body,Class<T> type,String id,Integer requestedPage,Integer requestedSize) {
        long deadline=System.nanoTime()+BUDGET.toNanos();
        try {
            if(scope.userId()<=0||scope.businessId()<=0)throw unavailable();
            UUID.fromString(scope.requestId());
            String json=body==null?null:mapper.writeValueAsString(body);
            for(int attempt=0;attempt<2;attempt++) {
                long remaining=deadline-System.nanoTime();if(remaining<=0)throw unavailable();
                var builder=HttpRequest.newBuilder(URI.create(baseUrl+path)).timeout(Duration.ofNanos(remaining))
                    .header("X-Internal-Caller","gateway").header("X-User-Id",Long.toString(scope.userId()))
                    .header("X-Business-Id",Long.toString(scope.businessId())).header("X-Request-Id",scope.requestId()).header("Accept","application/json");
                if(json!=null)builder.header("Content-Type","application/json");
                builder.method(method,json==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json));
                CompletableFuture<HttpResponse<String>> pending=client.sendAsync(builder.build(),HttpResponse.BodyHandlers.ofString());
                HttpResponse<String> reply;
                try { reply=pending.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS); }
                catch(ExecutionException ex) {
                    if(method.equals("GET")&&attempt==0&&System.nanoTime()<deadline)continue;
                    throw unavailable();
                } catch(TimeoutException ex) { throw unavailable(); }
                finally { if(!pending.isDone())pending.cancel(true); }
                if(reply.statusCode()>=500&&method.equals("GET")&&attempt==0&&System.nanoTime()<deadline)continue;
                if(reply.statusCode()!=200)throw error(reply.statusCode(),reply.body(),id!=null);
                if(!reply.headers().firstValue("Content-Type").orElse("").toLowerCase(java.util.Locale.ROOT).startsWith("application/json"))throw unavailable();
                JsonNode payload=mapper.readTree(reply.body());
                NotificationPayloadValidator.validate(payload,type,id,requestedPage,requestedSize);
                T result=mapper.treeToValue(payload,type);
                if(System.nanoTime()>deadline)throw unavailable();
                return result;
            }
            throw unavailable();
        } catch(InterruptedException ex) { Thread.currentThread().interrupt();throw unavailable(); }
        catch(BusinessException ex) { throw ex; }
        catch(RuntimeException ex) { throw unavailable(); }
    }
    private BusinessException error(int status,String body,boolean alertOperation) {
        try {
            JsonNode payload=mapper.readTree(body);String code=payload.path("code").asText();
            if(status==400&&code.equals("VALIDATION_ERROR"))return new BusinessException(ErrorCode.VALIDATION_ERROR);
            if(status==404&&alertOperation&&code.equals("RESOURCE_NOT_FOUND"))return new BusinessException(ErrorCode.ALERT_NOT_FOUND);
        } catch(RuntimeException ignored) { /* Never include upstream messages, details, paths or stack traces. */ }
        return unavailable();
    }
    private static BusinessException unavailable() { return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
}
