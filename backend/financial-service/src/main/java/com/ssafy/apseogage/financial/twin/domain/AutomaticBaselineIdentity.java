package com.ssafy.apseogage.financial.twin.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Length-framed canonical values, excluding storage identities and generated public row identifiers. */
final class AutomaticBaselineIdentity {
    private static final Set<String> STORAGE_KEYS=Set.of("id","sourceId","sourceRecordId","sourceKey","componentId",
            "bankPaymentKey","bankPrincipalKey","bankInterestKey","outgoingKey","incomingKey","replacesRecurringPatternId","twinVersionId");
    private AutomaticBaselineIdentity() {}
    static String hash(Object value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical(value).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static String canonical(Object value) {
        if(value==null)return "null";
        if(value instanceof BigDecimal d)return frame(d.stripTrailingZeros().toPlainString());
        if(value instanceof Map<?,?> m) {
            return "map"+m.entrySet().stream().map(e->canonical(e.getKey())+canonical(e.getValue())).sorted().collect(java.util.stream.Collectors.joining());
        }
        if(value instanceof Collection<?> c)return "list"+c.stream().map(AutomaticBaselineIdentity::canonical).sorted().map(AutomaticBaselineIdentity::frame).collect(java.util.stream.Collectors.joining());
        if(value.getClass().isRecord()) {
            var result=new StringBuilder(value.getClass().getSimpleName());
            for(var field:value.getClass().getRecordComponents())if(!STORAGE_KEYS.contains(field.getName()) || value instanceof BaselineEvidence.TaxNotice && field.getName().equals("sourceKey")) {
                try{result.append(frame(field.getName())).append(frame(canonical(field.getAccessor().invoke(value))));}
                catch(ReflectiveOperationException e){throw new IllegalArgumentException("Unhashable evidence",e);}
            }
            return result.toString();
        }
        return frame(value.toString());
    }
    private static String frame(String v){return v.length()+":"+v;}
}
