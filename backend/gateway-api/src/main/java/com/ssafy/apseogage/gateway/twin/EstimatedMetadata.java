package com.ssafy.apseogage.gateway.twin;

import static com.ssafy.apseogage.gateway.twin.RestBaselineCalculationClient.require;
import java.time.Instant;
import java.util.*;
import tools.jackson.databind.JsonNode;

/** Validates estimation evidence before an explicit public DTO allowlist is applied. */
final class EstimatedMetadata {
    private EstimatedMetadata() {}
    static void validate(JsonNode value,Instant asOf) {
        require(value.isObject() && value.path("inputVersion").isIntegralNumber() && value.path("inputVersion").intValue()==3
                && "SYSTEM_ESTIMATED".equals(value.path("origin").asText()));
        require(!value.has("approvedByUserId") && !value.has("confirmedAt"));
        var rows=value.path("evidence");require(rows.isArray() && !rows.isEmpty());var ids=new HashSet<String>();
        for(var row:rows) {
            text(row,"itemId");require(ids.add(row.path("itemId").asText()));text(row,"method");
            require(Set.of("SYSTEM_ESTIMATED","SOURCE_DOCUMENTED","USER_CONFIRMED").contains(row.path("origin").asText()));
            require(row.path("limitations").isArray());for(var limit:row.path("limitations"))require(limit.isTextual());
            var refs=row.path("sourceRefs");require(refs.isArray() && !refs.isEmpty());
            for(var ref:refs) {text(ref,"sourceRef");text(ref,"observedAt");require(!Instant.parse(ref.path("observedAt").asText()).isAfter(asOf));}
        }
    }
    private static void text(JsonNode value,String field) {require(value.path(field).isTextual() && !value.path(field).asText().isBlank());}
}
