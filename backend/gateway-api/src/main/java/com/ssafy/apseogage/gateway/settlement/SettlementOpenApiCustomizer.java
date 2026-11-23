package com.ssafy.apseogage.gateway.settlement;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.parameters.*;
import io.swagger.v3.oas.models.responses.*;
import java.util.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/** Keep Map/JsonNode controller validation visible to generated clients. */
@Component
@SuppressWarnings({"rawtypes", "unchecked"})
public class SettlementOpenApiCustomizer implements OpenApiCustomizer {
    private static final String BASE="/api/v1/businesses/{businessId}/stores/{storeId}";
    @Override public void customise(OpenAPI api) {
        if(api.getComponents()==null || api.getComponents().getSchemas()==null || api.getPaths()==null) return;
        var schemas=api.getComponents().getSchemas();
        for(String name:List.of("SettlementItem","SettlementSummary","SettlementList","SettlementCandidate",
            "ReconciliationItem","ReconciliationList","ReconciliationLinked")) {
            Schema schema=schemas.get(name);
            if(schema!=null && schema.getProperties()!=null) schema.setRequired(new ArrayList<>(schema.getProperties().keySet()));
        }
        enumeration(schemas,"SettlementItem","platform",SettlementContract.CHANNELS);
        enumeration(schemas,"SettlementItem","reconciliationStatus",SettlementContract.STATUSES);
        enumeration(schemas,"SettlementItem","cashFlowStatus",Set.of("EXPECTED","OBSERVED"));
        enumeration(schemas,"ReconciliationItem","platform",SettlementContract.CHANNELS);
        enumeration(schemas,"ReconciliationItem","side",Set.of("EXPECTED","DEPOSIT"));
        for(String name:List.of("ReconciliationItem","ReconciliationLinked"))
            enumeration(schemas,name,"status",SettlementContract.MATCH_STATUSES);
        Map.of("SettlementItem",List.of("actualDepositAmount","actualDepositDate","settlementDiffAmount","settlementLagDays"),
            "SettlementSummary",List.of("averageLagDays"),
            "ReconciliationItem",List.of("reconciliationId","platform","expectedAt")).forEach((name,fields)->{
            Schema s=schemas.get(name); if(s==null || s.getProperties()==null)return;
            fields.forEach(field->{
                Schema old=(Schema)s.getProperties().get(field);
                if(old!=null) { var nil=new Schema();nil.setTypes(Set.of("null"));s.addProperty(field,new Schema().anyOf(List.of(old,nil))); }
            });
        });
        var settlements=api.getPaths().get(BASE+"/settlements");
        var reconciliations=api.getPaths().get(BASE+"/reconciliations");
        var delete=api.getPaths().get(BASE+"/reconciliations/{reconciliationId}");
        if(settlements==null || reconciliations==null || delete==null)return;
        var read=settlements.getGet();
        read.setParameters(pathsOnly(read.getParameters()));
        for(String key:List.of("from","to"))read.addParametersItem(new Parameter().in("query").name(key)
            .schema(new StringSchema().format("date")).description("매출일 기준, 양끝 포함"));
        read.addParametersItem(new Parameter().in("query").name("platform").schema(strings(SettlementContract.CHANNELS)));
        var matches=reconciliations.getGet();
        matches.setParameters(pathsOnly(matches.getParameters()));
        matches.addParametersItem(new Parameter().in("query").name("status").schema(strings(SettlementContract.MATCH_STATUSES)));
        var link=reconciliations.getPost();
        link.setParameters(pathsOnly(link.getParameters()));
        link.addParametersItem(new Parameter().in("header").name("Idempotency-Key").required(true).schema(new StringSchema().format("uuid")));
        Schema request=new ObjectSchema().additionalProperties(false).required(List.of("expectedEventId","depositEventId"))
            .addProperty("expectedEventId",new StringSchema().pattern("^cfe_[A-Za-z0-9]{1,64}$"))
            .addProperty("depositEventId",new StringSchema().pattern("^cfe_[A-Za-z0-9]{1,64}$"));
        var nil=new Schema();nil.setTypes(Set.of("null"));
        request.addProperty("reason",new Schema().anyOf(List.of(new StringSchema().maxLength(200),nil))
            .description("허용 오차 초과 시 비어 있지 않은 사유 필수"));
        schemas.put("ReconciliationLinkRequest",request);
        link.setRequestBody(new RequestBody().required(true).content(content("ReconciliationLinkRequest")));
        link.getResponses().addApiResponse("201",new ApiResponse().description("새 연결 생성; Location은 공개 대사 목록")
            .content(content("ReconciliationLinked")));
        link.getResponses().addApiResponse("200",new ApiResponse().description("동일 요청 재확인; 해제 후에는 UNMATCHED")
            .content(content("ReconciliationLinked")));
        delete.getDelete().setResponses(new ApiResponses().addApiResponse("204",new ApiResponse().description("연결 해제")));
    }
    private static Content content(String name) {
        return new Content().addMediaType("application/json",new MediaType().schema(new Schema().$ref("#/components/schemas/"+name)));
    }
    private static List<Parameter> pathsOnly(List<Parameter> source) {
        return source==null?new ArrayList<>():new ArrayList<>(source.stream().filter(p->"path".equals(p.getIn())).toList());
    }
    private static Schema strings(Set<String> values) { return new StringSchema()._enum(values.stream().sorted().toList()); }
    private static void enumeration(Map<String,Schema> schemas,String name,String key,Set<String> values) {
        Schema schema=schemas.get(name);
        if(schema!=null && schema.getProperties()!=null) {
            Schema field=(Schema)schema.getProperties().get(key);
            if(field!=null) field.setEnum(values.stream().sorted().toList());
        }
    }
}
