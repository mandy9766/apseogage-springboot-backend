package com.ssafy.apseogage.gateway.twin;

import com.ssafy.apseogage.gateway.common.error.*;
import java.math.BigDecimal;
import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.*;

/** Parse raw JSON before coercion can discard a fractional won or an untrusted actor field. */
public class BaselineRequests {
    private final ObjectMapper json;
    public BaselineRequests(ObjectMapper mapper) {
        json=mapper.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
    }
    public record Trend(String type,BigDecimal monthlyGrowthRate) {}
    public record Season(Integer month,BigDecimal revenueRate) {}
    @Schema(name="TwinAssumptionSaveRequest",requiredProperties={"userConfirmed","baselineAssumptions"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record Save(Trend revenueTrend,BigDecimal materialCostRate,List<Season> seasonality,
        Boolean userConfirmed,BaselineAssumptions baselineAssumptions) {}
    @Schema(name="TwinBaselineRetryRequest",requiredProperties={"twinVersion"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record Retry(Long twinVersion) {}
    public <T> T read(String body,Class<T> type) {
        try {JsonNode tree=json.readTree(body);validateMoney(tree);T result=json.treeToValue(tree,type);if(result==null)throw new IllegalArgumentException();return result;}
        catch(RuntimeException bad){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    }
    private static void validateMoney(JsonNode node) {
        if(node==null)return;
        if(node.isObject())for(String field:node.propertyNames()) {
            JsonNode value=node.get(field);
            if(java.util.Set.of("amount","taxReserveAmount","remainingRevenue").contains(field) && !value.isNull()) {
                if(!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue()<0 || value.longValue()>RestBaselineCalculationClient.MAX)
                    throw new IllegalArgumentException();
            }
            validateMoney(value);
        }
        else if(node.isArray())for(JsonNode child:node)validateMoney(child);
    }
    public Save save(String body) {
        Save result=read(body,Save.class);
        if(!Boolean.TRUE.equals(result.userConfirmed()) || result.baselineAssumptions()==null)
            throw new BusinessException(ErrorCode.ASSUMPTION_NOT_CONFIRMED);
        return result;
    }
}
