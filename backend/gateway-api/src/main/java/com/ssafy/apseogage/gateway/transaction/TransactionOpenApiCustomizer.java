package com.ssafy.apseogage.gateway.transaction;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.parameters.*;
import java.util.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/** Required nullable JSON keys and bounded query parameters mirror the runtime projection. */
@Component
@SuppressWarnings({"rawtypes","unchecked"})
public class TransactionOpenApiCustomizer implements OpenApiCustomizer {
    private static final String BASE="/api/v1/businesses/{businessId}/stores/{storeId}";
    @Override public void customise(OpenAPI api){
        if(api.getComponents()==null||api.getComponents().getSchemas()==null)return;
        var schemas=api.getComponents().getSchemas();
        for(String name:List.of("TransactionPageInfo","TransactionPage","TransactionSummary","TransactionItem","TransactionRulePage","TransactionRule","TransactionChangeResult","TransactionCreatedRule","TransactionScope","TransactionMatch","TransactionScopeSample","TransactionRevertResult")){
            Schema schema=schemas.get(name);if(schema!=null&&schema.getProperties()!=null)schema.setRequired(new ArrayList<>(schema.getProperties().keySet()));
        }
        Map<String,List<String>> nullable=Map.of(
            "TransactionItem",List.of("occurredAt","expectedAt","counterparty","memo","sourceId","recurringPatternId","confidence","twinVersion"),
            "TransactionRule",List.of("counterpartyPattern","category","excludeReason"),
            "TransactionChangeResult",List.of("category","createdRule","memo"),
            "TransactionCreatedRule",List.of("counterpartyPattern"),
            "TransactionMatch",List.of("counterparty","periodFrom","periodTo"),
            "TransactionScopeSample",List.of("occurredAt","category"));
        nullable.forEach((name,fields)->{Schema schema=schemas.get(name);if(schema==null)return;fields.forEach(key->{
            Schema old=(Schema)schema.getProperties().get(key);if(old!=null){Schema nil=new Schema();nil.setTypes(Set.of("null"));schema.addProperty(key,new Schema().anyOf(List.of(old,nil)));}
        });});
        enumeration(schemas,"TransactionItem","eventType",TransactionContract.EVENTS);
        enumeration(schemas,"TransactionItem","sourceType",TransactionContract.SOURCES);
        enumeration(schemas,"TransactionItem","status",TransactionContract.STATUSES);
        for(String name:List.of("TransactionItem","TransactionRule","TransactionChangeResult","TransactionScopeSample"))enumeration(schemas,name,"category",TransactionContract.CATEGORIES);
        for(String name:List.of("TransactionItem","TransactionChangeResult"))enumeration(schemas,name,"classificationSource",TransactionContract.CLASSIFICATIONS);
        for(String name:List.of("TransactionItem","TransactionMatch"))enumeration(schemas,name,"direction",TransactionContract.DIRECTIONS);
        for(String name:List.of("TransactionChangeResult","TransactionScope"))enumeration(schemas,name,"appliedScope",TransactionContract.SCOPES);
        enumeration(schemas,"TransactionRule","excludeReason",TransactionContract.REASONS);
        enumeration(schemas,"TransactionRule","createdBy",Set.of("USER_INPUT","MERCHANT_RULE"));
        var list=api.getPaths().get(BASE+"/transactions").getGet();
        list.setParameters(pathsOnly(list.getParameters()));
        for(String key:List.of("eventId","from","to","direction","category","status","classification","excluded","keyword","page","size"))list.addParametersItem(query(key));
        var rules=api.getPaths().get(BASE+"/classification-rules").getGet();
        rules.setParameters(pathsOnly(rules.getParameters()));for(String key:List.of("page","size"))rules.addParametersItem(query(key));
        var scope=api.getPaths().get(BASE+"/transactions/{transactionId}/classification-scope").getGet();
        scope.setParameters(pathsOnly(scope.getParameters()));scope.addParametersItem(new Parameter().in("query").name("applyScope").required(true).schema(strings(TransactionContract.SCOPES)));
        Schema request=new ObjectSchema().additionalProperties(false).required(List.of("applyScope"));
        request.addProperty("category",strings(TransactionContract.CATEGORIES)).addProperty("excluded",new BooleanSchema())
            .addProperty("oneTime",new Schema().anyOf(List.of(new BooleanSchema(),new Schema().types(Set.of("null")))))
            .addProperty("excludeReason",strings(TransactionContract.REASONS)).addProperty("applyScope",strings(TransactionContract.SCOPES))
            .addProperty("scopeToken",new StringSchema().maxLength(256)).addProperty("memo",new StringSchema().maxLength(200));
        request.setDescription("category, excluded, oneTime 중 하나 필수. oneTime null/생략은 기존 값 유지, true/false는 THIS_ONLY만 허용. excluded=true는 excludeReason 필수. SAME_MERCHANT는 최신 TX-05 scopeToken 필수.");
        schemas.put("TransactionChangeRequest",request);
        api.getPaths().get(BASE+"/transactions/{transactionId}").getPatch().setRequestBody(new RequestBody().required(true)
            .content(new Content().addMediaType("application/json",new MediaType().schema(new Schema().$ref("#/components/schemas/TransactionChangeRequest")))));
    }
    private static List<Parameter> pathsOnly(List<Parameter> original){return original==null?new ArrayList<>():new ArrayList<>(original.stream().filter(p->"path".equals(p.getIn())).toList());}
    private static Schema strings(Set<String> values){return new StringSchema()._enum(values.stream().sorted().toList());}
    private static void enumeration(Map<String,Schema> schemas,String name,String field,Set<String> values){Schema schema=schemas.get(name);if(schema==null)return;Schema p=(Schema)schema.getProperties().get(field);if(p==null)return;if(p.getAnyOf()!=null)p=(Schema)p.getAnyOf().get(0);p.setEnum(values.stream().sorted().toList());}
    private static Parameter query(String key){
        Schema value=switch(key){
            case "eventId" -> new StringSchema().pattern("^cfe_[A-Za-z0-9]{1,64}$").description("정확한 거래 조회. from/to가 모두 없으면 기본 날짜 제한을 적용하지 않는다.");
            case "page" -> new IntegerSchema().minimum(java.math.BigDecimal.ZERO)._default(0);
            case "size" -> new IntegerSchema().minimum(java.math.BigDecimal.ONE).maximum(java.math.BigDecimal.valueOf(100))._default(20);
            case "from","to" -> new StringSchema().format("date");
            case "direction" -> strings(TransactionContract.DIRECTIONS);
            case "status" -> strings(TransactionContract.STATUSES);
            case "classification" -> strings(Set.of("UNCLASSIFIED","NEEDS_REVIEW","CONFIRMED"));
            case "excluded" -> new BooleanSchema()._default(false);
            case "keyword" -> new StringSchema().maxLength(100);
            default -> new StringSchema().description("TransactionCategory 콤마 구분 목록");
        };
        return new Parameter().in("query").name(key).required(false).schema(value);
    }
}
