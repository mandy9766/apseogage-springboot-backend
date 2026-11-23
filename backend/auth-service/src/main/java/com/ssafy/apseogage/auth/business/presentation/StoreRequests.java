package com.ssafy.apseogage.auth.business.presentation;

import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** Reject scalar coercion: amounts must be JSON integers and dates must be valid calendar dates. */
public final class StoreRequests {
    private StoreRequests() {}
    public record Create(String name, String address, LocalDate openedAt, String industry, Long minimumReserveAmount) {}

    public static Create parse(JsonNode body) {
        if (body == null || !body.isObject()) throw invalid("body");
        String date = text(body, "openedAt");
        LocalDate openedAt = null;
        if (date != null) {
            try {
                if (!date.matches("\\d{4}-\\d{2}-\\d{2}")) throw invalid("openedAt");
                openedAt = LocalDate.parse(date);
            } catch (DateTimeParseException malformed) { throw invalid("openedAt"); }
        }
        JsonNode reserve = body.get("minimumReserveAmount");
        Long amount = null;
        if (reserve != null && !reserve.isNull()) {
            if (!reserve.isIntegralNumber() || !reserve.canConvertToLong()) throw invalid("minimumReserveAmount");
            amount = reserve.longValue();
        }
        return new Create(text(body, "name"), text(body, "address"), openedAt, text(body, "industry"), amount);
    }
    private static String text(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw invalid(field);
        return value.asText();
    }
    private static BusinessException invalid(String field) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR,
                List.of(ErrorResponse.FieldError.of(field, "입력값 형식을 확인해 주세요.")));
    }
}
