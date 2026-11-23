package com.ssafy.apseogage.financial.transaction.application;

import java.math.BigDecimal;
import java.util.List;

public interface GeneralClassificationGateway {
    record Suggestion(String category, BigDecimal confidence, String reason) {}
    Suggestion suggest(String direction, List<String> keywords);
}
