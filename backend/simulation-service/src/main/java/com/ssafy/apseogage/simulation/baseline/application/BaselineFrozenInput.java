package com.ssafy.apseogage.simulation.baseline.application;

import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository.Row;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapter;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Version/context verification and an immutable, canonical input fingerprint for retry. */
final class BaselineFrozenInput {
    private BaselineFrozenInput() {}
    record Frozen(ApprovedBaselineInputAdapter.Adapted adapted,String json,String hash) {}

    static Frozen validate(Map<String,Object> body,Row row,ObjectMapper mapper) {
        Object envelope=body.get("estimatedBaseline")!=null?body.get("estimatedBaseline"):body.get("approvedBaseline");
        if(!(envelope instanceof Map<?,?> approved)) throw invalid();
        long reserve=ApprovedBaselineInputAdapter.integer(approved.get("minimumReserveAmount"));
        var adapted=ApprovedBaselineInputAdapter.adapt(body,row.businessId(),row.storeId(),row.twinVersion(),Money.of(reserve));
        if(!Objects.equals(adapted.frozenUserId(),row.userId()) || !Objects.equals(adapted.frozenRequestId(),row.requestId())
                || !Objects.equals(adapted.frozenReserve(),reserve)) throw invalid();
        String json=mapper.writeValueAsString(canonical(body));
        String hash;
        try { hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        if(row.inputHash()!=null && !row.inputHash().equals(hash)) throw invalid();
        return new Frozen(adapted,json,hash);
    }

    static Map<String,Object> read(String json,ObjectMapper mapper) {
        return mapper.readerFor(new TypeReference<Map<String,Object>>() {})
                .with(tools.jackson.databind.DeserializationFeature.USE_LONG_FOR_INTS)
                .with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readValue(json);
    }
    static void attachProvenance(Map<String,Object> result,String frozenJson,ObjectMapper mapper) {
        var body=read(frozenJson,mapper);
        Object provenance=body.get("forecastBasis") instanceof Map<?,?> basis?basis.get("dataProvenance"):null;
        result.put("dataProvenance",provenance==null?unknownProvenance():provenance);
    }
    static Map<String,Object> unknownProvenance(){return Map.of("kinds",List.of("UNKNOWN"),"testDataBased",false,"datasets",List.of());}
    private static Object canonical(Object value) {
        if(value instanceof Map<?,?> map) {
            Map<String,Object> result=new TreeMap<>();map.forEach((k,v)->result.put((String)k,canonical(v)));return result;
        }
        if(value instanceof List<?> list) return list.stream().map(BaselineFrozenInput::canonical).toList();
        return value;
    }
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("Frozen baseline identity mismatch");}
}
