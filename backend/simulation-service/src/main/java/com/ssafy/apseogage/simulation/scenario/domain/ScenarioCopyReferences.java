package com.ssafy.apseogage.simulation.scenario.domain;

import java.util.*;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Remaps explicit local identity references, never arbitrary text containing an ID. */
public final class ScenarioCopyReferences {
    private static final JsonMapper JSON=JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private static final Set<String> ID_FIELDS=Set.of("cardId","fixedCardIds");
    private ScenarioCopyReferences() {}

    public static String remap(String raw,Map<String,String> ids) {
        if(raw==null) return null;
        return JSON.writeValueAsString(remapValue(JSON.readValue(raw,Object.class),"",ids));
    }
    private static Object remapValue(Object value,String field,Map<String,String> ids) {
        if(value instanceof String id && ID_FIELDS.contains(field)) return ids.getOrDefault(id,id);
        if(value instanceof Map<?,?> object) {
            var mapped=new LinkedHashMap<String,Object>();
            object.forEach((key,child)->mapped.put((String)key,remapValue(child,(String)key,ids)));
            return mapped;
        }
        if(value instanceof List<?> array) return array.stream().map(child->remapValue(child,field,ids)).toList();
        return value;
    }
}
