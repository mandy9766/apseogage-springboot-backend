package com.ssafy.apseogage.financial.pattern;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.pattern.application.*;
import com.ssafy.apseogage.financial.pattern.domain.*;
import com.ssafy.apseogage.financial.pattern.infrastructure.*;
import com.ssafy.apseogage.financial.pattern.presentation.RecurringCandidateResponse;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AiClassificationReviewTest {
    static RecurringPatternEntity row(ReviewReason reason, Integer payees) {
        var detected = new DetectedCandidate(
                new CandidateKey(new MerchantGroup(77, 42L, Direction.OUT, "개인명"), Frequency.MONTHLY),
                new Periodicity(Frequency.MONTHLY, 30, 5, 9500), 100_000, 1000, 3,
                LocalDate.of(2026, 6, 5), LocalDate.of(2026, 8, 5), LocalDate.of(2026, 9, 5),
                9200, List.of(1L, 2L, 3L));
        var judgement = new CategoryJudgement(RecurringCategory.UNCLASSIFIED,
                ClassificationSource.MERCHANT_RULE, 0, "미분류", true,
                ReviewReason.UNCLASSIFIED, List.of(), null);
        return RecurringPatternEntity.detected("rp_review", detected, judgement,
                new CandidateReview(true, reason), payees, Instant.parse("2026-09-18T00:00:00Z"));
    }

    @Test void aiPreservesMixedAmountWarning() {
        var row = row(ReviewReason.MIXED_AMOUNTS, null);
        row.applyAiSuggestion(RecurringCategory.RENT, 7800, "분류 근거", Instant.now());
        assertThat(row.getReviewReason()).isEqualTo(ReviewReason.MIXED_AMOUNTS);
    }

    @Test void aiPreservesPayeeWarning() {
        var row = row(ReviewReason.PAYEE_COUNT_UNCERTAIN, 2);
        row.applyAiSuggestion(RecurringCategory.PAYROLL, 9500, "분류 근거", Instant.now());
        assertThat(row.getReviewReason()).isEqualTo(ReviewReason.PAYEE_COUNT_UNCERTAIN);
    }

    @Test void payrollResponsePreservesAiReason() {
        var row = row(ReviewReason.UNCLASSIFIED, null);
        row.applyAiSuggestion(RecurringCategory.PAYROLL, 7500, "반복되는 인건비 성격의 지출입니다.", Instant.now());
        var response = RecurringCandidateResponse.from(new RecurringCandidateView(row, List.of(), null, null));
        assertThat(response.counterparty()).isEqualTo("개인명");
        assertThat(response.categoryReason()).isEqualTo("반복되는 인건비 성격의 지출입니다.");
    }

    @Test void forwardsMerchantAndOriginalDescription() throws Exception {
        var request = new java.util.concurrent.atomic.AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/ai/transaction-classifications", exchange -> {
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"category\":\"SUPPLY\",\"confidence\":0.8,\"reason\":\"생두 납품\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        try {
            var client = new AiTransactionClassificationClient("http://127.0.0.1:" + server.getAddress().getPort());
            client.suggest(new TransactionClassificationGateway.Context(Direction.OUT, Frequency.MONTHLY,
                "THREE_OR_MORE", "STABLE", List.of(), List.of("9월 생두 납품"), "합동커피상사"));
            assertThat(request.get()).contains("합동커피상사", "9월 생두 납품");
        } finally { server.stop(0); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "1.000001", "-0.000001", "1e100", "\"NaN\"", "\"Infinity\"", "true", "\"0.9\""})
    void rejectsInvalidConfidenceBeforeRounding(String confidence) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/ai/transaction-classifications", exchange -> {
            byte[] response = ("{\"category\":\"RENT\",\"confidence\":" + confidence
                    + ",\"reason\":\"근거\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var client = new AiTransactionClassificationClient("http://127.0.0.1:" + server.getAddress().getPort());
            assertThatThrownBy(() -> client.suggest(new TransactionClassificationGateway.Context(
                    Direction.OUT, Frequency.MONTHLY, "THREE_OR_MORE", "STABLE", List.of(RecurringCategory.RENT))))
                    .isInstanceOfSatisfying(BusinessException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.AI_SCHEMA_ERROR));
        } finally { server.stop(0); }
    }
}
