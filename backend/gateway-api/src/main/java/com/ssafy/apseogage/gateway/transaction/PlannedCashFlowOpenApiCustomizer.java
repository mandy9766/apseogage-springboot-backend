package com.ssafy.apseogage.gateway.transaction;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.parameters.*;
import io.swagger.v3.oas.models.responses.*;
import java.math.BigDecimal;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/** Mirror the validated TX-06~09 request and Financial projection in generated OpenAPI. */
@Component
@SuppressWarnings({"rawtypes","unchecked"})
public class PlannedCashFlowOpenApiCustomizer implements OpenApiCustomizer {
    private static final String BASE="/api/v1/businesses/{businessId}/stores/{storeId}/planned-cashflows";
    @Override public void customise(OpenAPI api){
        if(api.getComponents()==null||api.getPaths()==null)return;
        var schemas=api.getComponents().getSchemas();if(schemas==null)return;
        var requestRule=new ObjectSchema().additionalProperties(false).required(List.of("dayOfMonth"))
            .addProperty("frequency",new StringSchema()._enum(List.of("MONTHLY"))._default("MONTHLY"))
            .addProperty("interval",new IntegerSchema()._enum(List.of(1))._default(1))
            .addProperty("dayOfMonth",new IntegerSchema().minimum(BigDecimal.ONE).maximum(BigDecimal.valueOf(31)))
            .addProperty("effectiveFrom",nullable(new StringSchema().format("date")).description("생략 또는 null이면 plannedAt을 사용"))
            .addProperty("effectiveTo",nullable(new StringSchema().format("date")))
            .addProperty("invalidDayPolicy",new StringSchema()._enum(List.of("LAST_CALENDAR_DAY"))._default("LAST_CALENDAR_DAY"));
        schemas.put("PlannedCashFlowRequestRecurrence",requestRule);
        var responseRule=new ObjectSchema().additionalProperties(false).required(List.of("frequency","interval","dayOfMonth","effectiveFrom","invalidDayPolicy"))
            .addProperty("frequency",new StringSchema()._enum(List.of("MONTHLY")))
            .addProperty("interval",new IntegerSchema()._enum(List.of(1)))
            .addProperty("dayOfMonth",new IntegerSchema().minimum(BigDecimal.ONE).maximum(BigDecimal.valueOf(31)))
            .addProperty("effectiveFrom",new StringSchema().format("date"))
            .addProperty("effectiveTo",nullable(new StringSchema().format("date")))
            .addProperty("invalidDayPolicy",new StringSchema()._enum(List.of("LAST_CALENDAR_DAY")));
        schemas.put("PlannedCashFlowResponseRecurrence",responseRule);
        var request=new ObjectSchema().additionalProperties(false).required(List.of("direction","amount","plannedAt"))
            .addProperty("direction",new StringSchema()._enum(List.of("IN","OUT")))
            .addProperty("amount",new IntegerSchema().format("int64").minimum(BigDecimal.ZERO))
            .addProperty("plannedAt",new StringSchema().format("date"))
            .addProperty("category",nullable(new StringSchema()._enum(TransactionContract.CATEGORIES.stream().sorted().toList())))
            .addProperty("description",nullable(new StringSchema().maxLength(255)))
            .addProperty("recurrence",nullable(ref("PlannedCashFlowRequestRecurrence")));
        schemas.put("PlannedCashFlowRequest",request);
        var item=new ObjectSchema().additionalProperties(false).required(List.of("plannedId","direction","amount","plannedAt","category","flowStatus","excluded","createdAt","updatedAt"))
            .addProperty("plannedId",new StringSchema().pattern("^cfe_[A-Za-z0-9]{1,64}$"))
            .addProperty("direction",new StringSchema()._enum(List.of("IN","OUT")))
            .addProperty("amount",new IntegerSchema().format("int64").minimum(BigDecimal.ZERO))
            .addProperty("plannedAt",new StringSchema().format("date"))
            .addProperty("category",new StringSchema()._enum(TransactionContract.CATEGORIES.stream().sorted().toList()))
            .addProperty("description",nullable(new StringSchema().maxLength(255)))
            .addProperty("flowStatus",new StringSchema()._enum(List.of("PLANNED")))
            .addProperty("recurrence",nullable(ref("PlannedCashFlowResponseRecurrence")))
            .addProperty("excluded",new BooleanSchema())
            .addProperty("createdAt",new StringSchema().format("date-time"))
            .addProperty("updatedAt",new StringSchema().format("date-time"));
        schemas.put("PlannedCashFlowItem",item);
        var collection=api.getPaths().get(BASE);var single=api.getPaths().get(BASE+"/{plannedId}");
        if(collection==null||single==null)return;
        collection.getGet().setResponses(new ApiResponses().addApiResponse("200",new ApiResponse().description("매장 및 사업장 공용 예정 목록")
            .content(new Content().addMediaType("application/json",new MediaType().schema(new ArraySchema().items(ref("PlannedCashFlowItem")))))));
        single.getGet().setResponses(new ApiResponses().addApiResponse("200",response("예정 단건","PlannedCashFlowItem")));
        var post=collection.getPost();
        post.addParametersItem(new Parameter().in("header").name("Idempotency-Key").required(true).schema(new StringSchema().format("uuid")));
        post.setRequestBody(new RequestBody().required(true).content(content("PlannedCashFlowRequest")));
        post.setResponses(new ApiResponses().addApiResponse("201",response("생성 또는 같은 키 재생","PlannedCashFlowItem")
            .addHeaderObject("Location",new Header().description("공개 예정 단건 canonical URI").schema(new StringSchema())))
            .addApiResponse("409",response("IDEMPOTENCY_KEY_REUSED: 같은 키에 다른 내용을 보낸 요청","ErrorResponse")));
        var patch=single.getPatch();patch.setRequestBody(new RequestBody().required(true).content(content("PlannedCashFlowRequest")));
        patch.setResponses(new ApiResponses().addApiResponse("200",response("전체 교체","PlannedCashFlowItem")));
        single.getDelete().setResponses(new ApiResponses().addApiResponse("204",new ApiResponse().description("참조되지 않은 예정 삭제"))
            .addApiResponse("409",new ApiResponse().description("PLANNED_CASHFLOW_REFERENCED: 분석·감사 참조가 있으면 삭제 거절. 공용 예정은 현재 TX-02로 제외할 수 없음")));
    }
    private static Schema ref(String name){return new Schema().$ref("#/components/schemas/"+name);}
    private static Schema nullable(Schema value){var nil=new Schema();nil.setTypes(java.util.Set.of("null"));return new Schema().anyOf(List.of(value,nil));}
    private static Content content(String name){return new Content().addMediaType("application/json",new MediaType().schema(ref(name)));}
    private static ApiResponse response(String description,String name){return new ApiResponse().description(description).content(content(name));}
}
