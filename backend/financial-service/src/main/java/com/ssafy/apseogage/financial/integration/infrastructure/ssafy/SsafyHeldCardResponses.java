package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.CardTokens;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** Strict, allow-list projection of card provider JSON. Never include raw values in errors. */
final class SsafyHeldCardResponses {

    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("uuuuMM")
            .withResolverStyle(ResolverStyle.STRICT);

    private SsafyHeldCardResponses() {}

    record Selected(HeldCardPort.Card card, SecretText number, SecretText cvc) {}

    static List<Selected> cards(JsonNode root, long businessId, CardTokens cardTokens,
            AccountTokens accountTokens) {
        JsonNode rec = root.path("REC");
        if (rec.isMissingNode() || rec.isNull()) {
            throw invalid("REC card list missing");
        }
        if (!rec.isArray()) {
            throw invalid("REC card list shape");
        }
        List<Selected> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode node : rec) {
            if (!node.isObject()) {
                throw invalid("card entry shape");
            }
            SecretText number = SecretText.of(required(node, "cardNo"));
            SecretText cvc = SecretText.of(required(node, "cvc"));
            String token = cardTokens.tokenOf(ProviderCode.SSAFY_FINANCE, businessId, number);
            if (!seen.add(token)) {
                throw invalid("duplicate card token");
            }
            String withdrawal = required(node, "withdrawalAccountNo");
            String accountToken = accountTokens.tokenOf(ProviderCode.SSAFY_FINANCE, SecretText.of(withdrawal));
            int weekday = positiveInt(node, "withdrawalDate", 7);
            HeldCardPort.Card card = new HeldCardPort.Card(token,
                    optional(node, "cardIssuerCode"), optional(node, "cardIssuerName"),
                    optional(node, "cardName"), maskCard(number.reveal()),
                    optional(node, "cardUniqueNo"), accountToken, weekday);
            result.add(new Selected(card, number, cvc));
        }
        return List.copyOf(result);
    }

    static HeldCardPort.TransactionPage transactions(JsonNode root, Selected selected,
            LocalDate from, LocalDate to) {
        JsonNode rec = root.path("REC");
        if (!rec.isObject()) {
            throw invalid("REC transaction shape");
        }
        if (rec.isEmpty()) {
            return new HeldCardPort.TransactionPage(selected.card().cardId(), 0L, List.of());
        }
        if (!selected.number().reveal().equals(required(rec, "cardNo"))) {
            throw invalid("transaction card mismatch");
        }
        long estimatedBalance = amount(rec, "estimatedBalance");
        JsonNode rows = rec.get("transactionList");
        if (rows == null || !rows.isArray()) {
            throw invalid("transactionList shape");
        }
        List<HeldCardPort.Transaction> transactions = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode row : rows) {
            if (!row.isObject()) {
                throw invalid("transaction entry shape");
            }
            String id = required(row, "transactionUniqueNo");
            if (!ids.add(id)) {
                throw invalid("duplicate transaction ID");
            }
            LocalDate date = date(row, "transactionDate");
            if (date.isBefore(from) || date.isAfter(to)) {
                throw invalid("transaction outside requested range");
            }
            transactions.add(new HeldCardPort.Transaction(id,
                    optional(row, "categoryId"), optional(row, "categoryName"),
                    optional(row, "merchantId"), optional(row, "merchantName"), date,
                    time(row, "transactionTime"), amount(row, "transactionBalance"),
                    transactionStatus(required(row, "cardStatus")),
                    billed(required(row, "billStatementsYn")),
                    paymentStatus(required(row, "billStatementsStatus"))));
        }
        return new HeldCardPort.TransactionPage(selected.card().cardId(), estimatedBalance, transactions);
    }

    static List<HeldCardPort.WeeklyBill> bills(JsonNode root, Selected selected,
            YearMonth from, YearMonth to) {
        JsonNode rec = root.path("REC");
        if (!rec.isArray()) {
            throw invalid("REC bill shape");
        }
        List<HeldCardPort.WeeklyBill> bills = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (JsonNode monthNode : rec) {
            if (!monthNode.isObject()) {
                throw invalid("billing month shape");
            }
            YearMonth month = month(monthNode, "billingMonth");
            if (month.isBefore(from) || month.isAfter(to)) {
                throw invalid("billing month outside requested range");
            }
            JsonNode rows = monthNode.get("billingList");
            if (rows == null || !rows.isArray()) {
                throw invalid("billingList shape");
            }
            for (JsonNode row : rows) {
                if (!row.isObject()) {
                    throw invalid("billing entry shape");
                }
                int week = positiveInt(row, "billingWeek", 6);
                if (!keys.add(month + ":" + week)) {
                    throw invalid("duplicate weekly bill");
                }
                LocalDate billingDate = date(row, "billingDate");
                if (!YearMonth.from(billingDate).equals(month)) {
                    throw invalid("billing date/month mismatch");
                }
                String status = paymentStatus(required(row, "status"));
                String paymentDate = blankAsNull(optional(row, "paymentDate"));
                String paymentTime = blankAsNull(optional(row, "paymentTime"));
                if ((paymentDate == null) != (paymentTime == null)) {
                    throw invalid("incomplete payment timestamp");
                }
                bills.add(new HeldCardPort.WeeklyBill(selected.card().cardId(), month, week,
                        billingDate, amount(row, "totalBalance"), status,
                        paymentDate == null ? null : parseDate(paymentDate, "paymentDate"),
                        paymentTime == null ? null : parseTime(paymentTime, "paymentTime")));
            }
        }
        return List.copyOf(bills);
    }

    private static String maskCard(String number) {
        if (number.length() <= 4) {
            return "****";
        }
        return "*".repeat(number.length() - 4) + number.substring(number.length() - 4);
    }

    private static String blankAsNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String required(JsonNode node, String field) {
        String value = optional(node, field);
        if (value == null || value.isBlank()) {
            throw invalid("missing " + field);
        }
        return value;
    }

    private static String optional(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual() && !value.isNumber()) {
            throw invalid("invalid " + field);
        }
        return value.asText();
    }

    private static long amount(JsonNode node, String field) {
        String value = required(node, field);
        if (!value.matches("[0-9]+")) {
            throw invalid("invalid " + field);
        }
        try {
            return Long.parseLong(value);
        }
        catch (NumberFormatException e) {
            throw invalid("invalid " + field);
        }
    }

    private static int positiveInt(JsonNode node, String field, int maximum) {
        String value = required(node, field);
        if (!value.matches("[0-9]+")) {
            throw invalid("invalid " + field);
        }
        try {
            int result = Integer.parseInt(value);
            if (result >= 1 && result <= maximum) {
                return result;
            }
        }
        catch (NumberFormatException ignored) {
            // The error below deliberately excludes the provider value.
        }
        throw invalid("invalid " + field);
    }

    private static LocalDate date(JsonNode node, String field) {
        return parseDate(required(node, field), field);
    }

    private static LocalDate parseDate(String raw, String field) {
        try {
            if (raw.length() != 8) {
                throw invalid("invalid " + field);
            }
            return LocalDate.parse(raw, DATE);
        }
        catch (DateTimeException e) {
            throw invalid("invalid " + field);
        }
    }

    private static LocalTime time(JsonNode node, String field) {
        return parseTime(required(node, field), field);
    }

    private static LocalTime parseTime(String raw, String field) {
        try {
            if (raw.length() != 6) {
                throw invalid("invalid " + field);
            }
            return LocalTime.parse(raw, TIME);
        }
        catch (DateTimeException e) {
            throw invalid("invalid " + field);
        }
    }

    private static YearMonth month(JsonNode node, String field) {
        String raw = required(node, field);
        try {
            if (raw.length() != 6) {
                throw invalid("invalid " + field);
            }
            return YearMonth.parse(raw, MONTH);
        }
        catch (DateTimeException e) {
            throw invalid("invalid " + field);
        }
    }

    private static String transactionStatus(String raw) {
        return switch (raw) {
            case "승인" -> "APPROVED";
            case "취소" -> "CANCELLED";
            default -> throw invalid("unsupported cardStatus");
        };
    }

    private static String paymentStatus(String raw) {
        return switch (raw) {
            case "미결제" -> "UNPAID";
            case "결제완료" -> "PAID";
            default -> throw invalid("unsupported payment status");
        };
    }

    private static boolean billed(String raw) {
        return switch (raw) {
            case "Y" -> true;
            case "N" -> false;
            default -> throw invalid("unsupported billStatementsYn");
        };
    }

    private static IntegrationException invalid(String field) {
        return new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE,
                null, "Held-card provider response invalid: " + field);
    }
}
