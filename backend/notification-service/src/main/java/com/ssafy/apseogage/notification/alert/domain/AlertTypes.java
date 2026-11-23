package com.ssafy.apseogage.notification.alert.domain;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class AlertTypes {
    private AlertTypes() {}
    public static final Set<String> CODES=Set.of("SALES_DROP","MATERIAL_COST_RATIO_SPIKE","SETTLEMENT_AMOUNT_MISMATCH","SETTLEMENT_DELAY","RECURRING_COST_CHANGED","SCENARIO_SAFETY_MARGIN_DROPPED","LARGE_EXPENSE","FORECAST_DEVIATION","SCENARIO_RISK_CHANGED");
    public static Map<String,Boolean> effective(Map<String,Boolean> overrides) {
        validate(overrides);
        var result=new LinkedHashMap<String,Boolean>();
        CODES.stream().sorted().forEach(code->result.put(code,overrides.getOrDefault(code,true)));
        return Map.copyOf(result);
    }
    public static void validate(Map<String,Boolean> settings) {
        if(settings==null || !CODES.containsAll(settings.keySet()) || settings.values().stream().anyMatch(v->v==null))
            throw new IllegalArgumentException("Invalid notification type settings");
    }
}
