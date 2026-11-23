package com.ssafy.apseogage.gateway.scenario;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ObjectSchema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/**
 * The draft and saved list handlers share GET /scenarios with different query conditions.
 * Springdoc merges their ObjectNode/Map returns into an overlapping oneOf containing a dangling
 * JsonNode ref. Both handlers return JSON objects; preserve the existing free-form object contract
 * without inventing fields or changing runtime routing. Required for whole-Gateway type export.
 */
@Component
public class ScenarioListOpenApiCustomizer implements OpenApiCustomizer {
    @Override public void customise(OpenAPI api) {
        if(api.getPaths()==null)return;
        var path=api.getPaths().get("/api/v1/businesses/{businessId}/stores/{storeId}/scenarios");
        if(path==null || path.getGet()==null || path.getGet().getResponses()==null)return;
        var response=path.getGet().getResponses().get("200");
        if(response==null || response.getContent()==null)return;
        response.getContent().values().forEach(media->{
            io.swagger.v3.oas.models.media.Schema<?> schema=media.getSchema();
            if(schema!=null && schema.getOneOf()!=null && schema.getOneOf().stream()
                .anyMatch(s->"#/components/schemas/JsonNode".equals(s.get$ref()))) {
                media.setSchema(new ObjectSchema().additionalProperties(true));
            }
        });
    }
}
