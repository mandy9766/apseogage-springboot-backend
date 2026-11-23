package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.CardTokens;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import com.ssafy.apseogage.financial.datasource.application.ProviderCredentialResolver;
import com.ssafy.apseogage.financial.common.config.ClockConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.config.AdapterSelectionConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.config.HeldCardAdapterConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeldCardAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.ObjectMapper;

class SsafyHeldCardAdapterTest {

    private static final String LIST = "/edu/creditCard/inquireSignUpCreditCardList";
    private static final String TRANSACTIONS = "/edu/creditCard/inquireCreditCardTransactionList";
    private static final String BILLS = "/edu/creditCard/inquireBillingStatements";
    private static final String NUMBER = "1234567890123456";
    private static final String CVC = "942";
    private static final String SECRET = "held-card-test-token-secret";
    private static final long BUSINESS_ID = 7L;

    private SsafyStubServer stub;
    private SsafyHeldCardAdapter adapter;
    private CardTokens cardTokens;
    private ObjectMapper mapper;
    private final ProviderCredential credential = new ProviderCredential(SecretText.of("business-user-key"));

    @BeforeEach
    void setUp() {
        stub = SsafyStubServer.start();
        mapper = new ObjectMapper();
        cardTokens = new CardTokens(SECRET);
        IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
                stub.baseUrl(), "test-api-key", "", "", "앞서가게", "00100", "001",
                Duration.ofSeconds(2), Duration.ofSeconds(5));
        Clock clock = Clock.systemUTC();
        SsafyHeaderFactory headers = new SsafyHeaderFactory(config,
                new InstitutionTransactionUniqueNoGenerator(clock), clock,
                () -> { throw new AssertionError("business credential must be passed"); });
        adapter = new SsafyHeldCardAdapter(new SsafyFinanceClient(config, headers, mapper),
                cardTokens, new AccountTokens(SECRET));
        stub.respond(LIST, cardList());
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    @Test
    void listReturnsOnlyMaskedAndScopedFields() {
        List<HeldCardPort.Card> cards = adapter.list(BUSINESS_ID, credential);
        assertThat(cards).hasSize(1);
        HeldCardPort.Card card = cards.get(0);
        assertThat(card.cardId()).isEqualTo(cardId());
        assertThat(card.numberMasked()).endsWith("3456").doesNotContain(NUMBER);
        assertThat(card.withdrawalAccountToken()).isEqualTo(
                new AccountTokens(SECRET).tokenOf(ProviderCode.SSAFY_FINANCE, SecretText.of("1234567890123457")));
        assertThat(card.withdrawalWeekday()).isEqualTo(2);
        assertThat(card.toString()).doesNotContain(NUMBER, CVC, "business-user-key");
        assertThat(mapper.writeValueAsString(card)).doesNotContain(NUMBER, CVC, "business-user-key");
    }

    @Test
    void rejectsAnotherBusinessTokenBeforeDetailCall() {
        String anotherBusinessId = cardTokens.tokenOf(ProviderCode.SSAFY_FINANCE, 8L, SecretText.of(NUMBER));
        assertThatThrownBy(() -> adapter.transactions(BUSINESS_ID, credential, anotherBusinessId,
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(NUMBER);
        assertThat(stub.requestBodies()).hasSize(1);
    }

    @Test
    void rejectsDuplicateCardTokenRatherThanChoosingFirst() {
        stub.respond(LIST, """
                {"Header":{"responseCode":"H0000"},"REC":[%s,%s]}"""
                .formatted(cardNode(), cardNode()));
        assertThatThrownBy(() -> adapter.transactions(BUSINESS_ID, credential, cardId(),
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18)))
                .isInstanceOf(IntegrationException.class);
        assertThat(stub.requestBodies()).hasSize(1);
    }

    @Test
    void missingCardRecIsNotAnEmptyCardList() {
        stub.respond(LIST, """
                {"Header":{"responseCode":"H0000"}}""");
        assertThatThrownBy(() -> adapter.list(BUSINESS_ID, credential))
                .isInstanceOf(IntegrationException.class);
        stub.respond(LIST, """
                {"Header":{"responseCode":"H0000"},"REC":null}""");
        assertThatThrownBy(() -> adapter.list(BUSINESS_ID, credential))
                .isInstanceOf(IntegrationException.class);
    }

    @Test
    void transactionsUseFreshListCredentialsAndProjectValidRows() {
        stub.respond(TRANSACTIONS, transactionResponse("12000", "승인", "N", "미결제"));
        HeldCardPort.TransactionPage page = adapter.transactions(BUSINESS_ID, credential, cardId(),
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18));
        assertThat(page.estimatedBalance()).isEqualTo(12000L);
        assertThat(page.transactions()).hasSize(1);
        assertThat(page.transactions().get(0).amount()).isEqualTo(12000L);
        assertThat(page.transactions().get(0).status()).isEqualTo("APPROVED");
        assertThat(page.transactions().get(0).paymentStatus()).isEqualTo("UNPAID");
        assertThat(page.transactions().get(0).billed()).isFalse();
        assertThat(page.toString()).doesNotContain(NUMBER, CVC);
        assertThat(mapper.writeValueAsString(page)).doesNotContain(NUMBER, CVC);
        assertThat(stub.requestBodies()).hasSize(2);
        assertThat(stub.requestBodies().get(1)).contains("\"cardNo\":\"" + NUMBER + "\"")
                .contains("\"cvc\":\"" + CVC + "\"")
                .contains("\"startDate\":\"20260901\"")
                .contains("\"endDate\":\"20260918\"");
    }

    @Test
    void emptyTransactionObjectIsValidButUnexpectedObjectIsNot() {
        stub.respond(TRANSACTIONS, """
                {"Header":{"responseCode":"H0000"},"REC":{}}""");
        HeldCardPort.TransactionPage page = adapter.transactions(BUSINESS_ID, credential, cardId(),
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18));
        assertThat(page.estimatedBalance()).isZero();
        assertThat(page.transactions()).isEmpty();

        stub.respond(TRANSACTIONS, """
                {"Header":{"responseCode":"H0000"},"REC":{"unexpected":1}}""");
        assertThatThrownBy(() -> adapter.transactions(BUSINESS_ID, credential, cardId(),
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18)))
                .isInstanceOf(IntegrationException.class);
    }

    @Test
    void rejectsInvalidAmountsStatusesDuplicatesAndOutOfRangeRows() {
        for (String amount : List.of("-1", "1.5", "9223372036854775808")) {
            stub.respond(TRANSACTIONS, transactionResponse(amount, "승인", "N", "미결제"));
            assertThatThrownBy(() -> adapter.transactions(BUSINESS_ID, credential, cardId(),
                    LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18)))
                    .isInstanceOf(IntegrationException.class)
                    .hasMessageNotContaining(NUMBER).hasMessageNotContaining(CVC);
        }
        stub.respond(TRANSACTIONS, transactionResponse("12000", "거절", "N", "미결제"));
        assertThatThrownBy(() -> transactions()).isInstanceOf(IntegrationException.class);
        stub.respond(TRANSACTIONS, transactionResponse("12000", "승인", "N", "결제중"));
        assertThatThrownBy(() -> transactions()).isInstanceOf(IntegrationException.class);
        stub.respond(TRANSACTIONS, transactionResponse("12000", "승인", "X", "미결제"));
        assertThatThrownBy(() -> transactions()).isInstanceOf(IntegrationException.class);
        stub.respond(TRANSACTIONS, transactionResponse("12000", "승인", "N", "미결제")
                .replace("\"transactionList\":[", "\"transactionList\":[" + transactionNode("12000", "승인", "N", "미결제") + ","));
        assertThatThrownBy(() -> transactions()).isInstanceOf(IntegrationException.class);
        stub.respond(TRANSACTIONS, transactionResponse("12000", "승인", "N", "미결제")
                .replace("20260918", "20260831"));
        assertThatThrownBy(() -> transactions()).isInstanceOf(IntegrationException.class);
    }

    @Test
    void rejectsOtherCardAndMalformedDateWithoutExposingRawData() {
        stub.respond(TRANSACTIONS, transactionResponse("12000", "승인", "N", "미결제")
                .replace("\"cardNo\":\"" + NUMBER + "\"", "\"cardNo\":\"other-card-secret\""));
        assertThatThrownBy(() -> transactions()).isInstanceOf(IntegrationException.class)
                .hasMessageNotContaining("other-card-secret")
                .hasMessageNotContaining(NUMBER).hasMessageNotContaining(CVC);
        stub.respond(TRANSACTIONS, transactionResponse("12000", "승인", "N", "미결제")
                .replace("20260918", "20260230"));
        assertThatThrownBy(() -> transactions()).isInstanceOf(IntegrationException.class);
    }

    @Test
    void billsPreserveTwoWeeklyRowsAndEmptyArray() {
        stub.respond(BILLS, """
                {"Header":{"responseCode":"H0000"},"REC":[{"billingMonth":"202609","billingList":[
                  {"billingWeek":"1","billingDate":"20260908","totalBalance":"12000","status":"미결제","paymentDate":"","paymentTime":""},
                  {"billingWeek":"2","billingDate":"20260915","totalBalance":"18000","status":"결제완료","paymentDate":"20260915","paymentTime":"121500"}
                ]}]}""");
        List<HeldCardPort.WeeklyBill> bills = adapter.bills(BUSINESS_ID, credential, cardId(),
                YearMonth.of(2026, 9), YearMonth.of(2026, 9));
        assertThat(bills).hasSize(2);
        assertThat(bills).extracting(HeldCardPort.WeeklyBill::week).containsExactly(1, 2);
        assertThat(bills.get(0).paymentDate()).isNull();
        assertThat(bills.get(1).paymentDate()).isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(mapper.writeValueAsString(bills)).doesNotContain(NUMBER, CVC);
        assertThat(stub.requestBodies().get(1)).contains("\"startMonth\":\"202609\"")
                .contains("\"endMonth\":\"202609\"")
                .doesNotContain("\"startDate\"");

        stub.respond(BILLS, """
                {"Header":{"responseCode":"H0000"},"REC":[]}""");
        assertThat(adapter.bills(BUSINESS_ID, credential, cardId(), YearMonth.of(2026, 9), YearMonth.of(2026, 9)))
                .isEmpty();
    }

    @Test
    void rejectsInvalidInputsBeforeProviderCall() {
        assertThatThrownBy(() -> adapter.list(0L, credential)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.list(BUSINESS_ID, ProviderCredential.none()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.transactions(BUSINESS_ID, credential, "not-a-token",
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.transactions(BUSINESS_ID, credential, cardId(),
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 10, 2)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.bills(BUSINESS_ID, credential, cardId(),
                YearMonth.of(2025, 1), YearMonth.of(2026, 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(stub.requestBodies()).isEmpty();
    }

    @Test
    void explicitAdapterModeExposesExactlyOneHeldCardPortAndQueryService() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        PropertyPlaceholderAutoConfiguration.class, JacksonAutoConfiguration.class))
                .withUserConfiguration(ClockConfig.class, IntegrationConfig.class,
                        AdapterSelectionConfig.class, HeldCardAdapterConfig.class, HeldCardQueryService.class)
                .withBean(ProviderCredentialResolver.class,
                        () -> org.mockito.Mockito.mock(ProviderCredentialResolver.class));
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(HeldCardPort.class);
            assertThat(context.getBean(HeldCardPort.class)).isInstanceOf(
                    com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter.class);
            assertThat(context).hasSingleBean(HeldCardQueryService.class);
        });
        runner.withPropertyValues(
                "apseogage.integration.financial.adapter=real",
                "apseogage.integration.financial.ssafy.base-url=https://example.invalid/ssafy/api/v1",
                "apseogage.integration.financial.ssafy.api-key=dummy-api-key",
                "apseogage.integration.account-token-secret=dummy-token-secret")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(HeldCardPort.class);
                    assertThat(context.getBean(HeldCardPort.class)).isInstanceOf(SsafyHeldCardAdapter.class);
                    assertThat(context).hasSingleBean(HeldCardQueryService.class);
                });
    }

    private HeldCardPort.TransactionPage transactions() {
        return adapter.transactions(BUSINESS_ID, credential, cardId(),
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 18));
    }

    private String cardId() {
        return cardTokens.tokenOf(ProviderCode.SSAFY_FINANCE, BUSINESS_ID, SecretText.of(NUMBER));
    }

    private static String cardList() {
        return """
                {"Header":{"responseCode":"H0000"},"REC":[%s]}""".formatted(cardNode());
    }

    private static String cardNode() {
        return """
                {"cardNo":"%s","cvc":"%s","cardUniqueNo":"42","cardName":"카페 카드",
                 "cardIssuerCode":"001","cardIssuerName":"테스트 카드사","withdrawalAccountNo":"1234567890123457",
                 "withdrawalDate":"2","limitAmount":"100000"}""".formatted(NUMBER, CVC);
    }

    private static String transactionResponse(String amount, String status, String billed, String paymentStatus) {
        return """
                {"Header":{"responseCode":"H0000"},"REC":{"cardNo":"%s","estimatedBalance":"12000",
                 "transactionList":[%s]}}""".formatted(NUMBER, transactionNode(amount, status, billed, paymentStatus));
    }

    private static String transactionNode(String amount, String status, String billed, String paymentStatus) {
        return """
                {"transactionUniqueNo":"tx-1","categoryId":"4","categoryName":"카페","merchantId":"7",
                 "merchantName":"재료상","transactionDate":"20260918","transactionTime":"101500",
                 "transactionBalance":"%s","cardStatus":"%s","billStatementsYn":"%s",
                 "billStatementsStatus":"%s"}""".formatted(amount, status, billed, paymentStatus);
    }
}
