package com.ssafy.apseogage.financial.e2e;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Synthetic, loopback-only provider boundary. Never records request bodies or credentials. */
final class HeldCardLocalProvider implements AutoCloseable {
    private final HttpServer server;
    private final JsonMapper json = JsonMapper.builder().build();
    private final LocalDate day;
    private volatile long firstPurchase = 12000;
    HeldCardLocalProvider(LocalDate day) throws IOException {
        this.day = day;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ssafy/api/v1", exchange -> {
            int status = 200;
            String body;
            try {
                if (!"POST".equals(exchange.getRequestMethod())) throw new IllegalArgumentException();
                body = response(exchange.getRequestURI().getPath().substring("/ssafy/api/v1".length()),
                        json.readTree(exchange.getRequestBody().readAllBytes()));
            } catch (RuntimeException failure) {
                status = 400;
                body = "{\"Header\":{\"responseCode\":\"TEST_REJECTED\"}}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
    }
    String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/ssafy/api/v1"; }
    void correctFirstPurchase() { firstPurchase = 13000; }
    private String response(String path, JsonNode request) {
        if (path.equals("/member/search")) {
            if (!request.path("userId").asText().matches("biz_[0-9A-HJKMNP-TV-Z]{26}@apseogage\\.local")
                    || !"synthetic-app-key".equals(request.path("apiKey").asText())) throw new IllegalArgumentException();
            return "{\"Header\":{\"responseCode\":\"H0000\"},\"userKey\":\"synthetic-user-key\"}";
        }
        if (!"synthetic-app-key".equals(request.path("Header").path("apiKey").asText())
                || !"synthetic-user-key".equals(request.path("Header").path("userKey").asText())) throw new IllegalArgumentException();
        String rec = switch (path) {
            case "/edu/demandDeposit/inquireDemandDepositAccountList" -> """
                [{"bankCode":"001","bankName":"Local synthetic bank","userName":"Synthetic",
                  "accountNo":"1234567890123457","accountName":"Local account","accountTypeCode":"1",
                  "accountTypeName":"Checking","accountCreatedDate":"20260901","accountExpiryDate":"99991231",
                  "dailyTransferLimit":"500000000","oneTimeTransferLimit":"100000000","accountBalance":"1000000",
                  "lastTransactionDate":"","currency":"KRW"}]
                """;
            case "/edu/accountAuth/openAccountAuth" -> "{\"transactionUniqueNo\":\"local-verification\"}";
            case "/edu/accountAuth/checkAuthCode" -> {
                if (!"1234".equals(request.path("authCode").asText())) throw new IllegalArgumentException();
                yield "{\"status\":\"SUCCESS\",\"transactionUniqueNo\":\"local-verification\"}";
            }
            // No historical transactions are fabricated, including the synthetic verification action.
            case "/edu/demandDeposit/inquireTransactionHistoryList" -> {
                inSlice(request);
                yield "{\"totalCount\":\"0\",\"list\":[]}";
            }
            case "/edu/creditCard/inquireSignUpCreditCardList" -> """
                [{"cardNo":"1234567890123456","cvc":"942","cardUniqueNo":"42","cardName":"Local synthetic card",
                  "cardIssuerCode":"001","cardIssuerName":"Local issuer","withdrawalAccountNo":"1234567890123457",
                  "withdrawalDate":"2"}]
                """;
            case "/edu/creditCard/inquireCreditCardTransactionList" ->
                "{\"cardNo\":\"1234567890123456\",\"estimatedBalance\":\"" + (firstPurchase + 18000) + "\",\"transactionList\":["
                    + (inSlice(request) ? purchase("local-purchase-1", firstPurchase) + "," + purchase("local-purchase-2", 18000) : "") + "]}";
            case "/edu/creditCard/inquireBillingStatements" -> "[]";
            default -> throw new IllegalArgumentException("Unexpected provider route");
        };
        return "{\"Header\":{\"responseCode\":\"H0000\"},\"REC\":" + rec + "}";
    }
    private boolean inSlice(JsonNode request) {
        var from = LocalDate.parse(request.path("startDate").asText(), DateTimeFormatter.BASIC_ISO_DATE);
        var to = LocalDate.parse(request.path("endDate").asText(), DateTimeFormatter.BASIC_ISO_DATE);
        if (to.isBefore(from)) throw new IllegalArgumentException();
        return !day.isBefore(from) && !day.isAfter(to);
    }
    private String purchase(String id, long amount) {
        return """
            {"transactionUniqueNo":"%s","categoryId":"4","categoryName":"Materials","merchantId":"7",
             "merchantName":"Local synthetic supplier","transactionDate":"%s","transactionTime":"101500",
             "transactionBalance":"%d","cardStatus":"승인","billStatementsYn":"N","billStatementsStatus":"미결제"}
            """.formatted(id, day.format(DateTimeFormatter.BASIC_ISO_DATE), amount);
    }
    @Override public void close() { server.stop(0); }
}
