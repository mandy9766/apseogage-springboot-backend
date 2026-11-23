package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 제공자 응답을 {@code JsonNode} 로 읽을 때의 <b>런타임 동작</b>을 고정한다.
 *
 * <h2>왜 필요한가</h2>
 * Jackson 2 에서 Jackson 3 으로 옮기면서 {@code asText()} 가 <b>사라지지 않았다</b> —
 * Jackson 3 에도 {@code public final String asText()} 가 있고 내부적으로
 * {@code asString()} 에 위임한다. 즉 <b>컴파일러가 아무 경고도 주지 않는다.</b>
 * 그런데 없는 필드({@code MissingNode})·{@code null} 필드({@code NullNode})·숫자 노드에
 * 대한 동작은 두 버전에서 갈릴 수 있다.
 *
 * <p>{@code SsafyFinancialAccountAdapter} 의 {@code text() -> asText() -> Won.fromText()}
 * 경로가 정확히 그 위에 서 있다. 여기서 동작이 바뀌면 금액이 조용히 0 이 되거나 파싱이
 * 터진다 — 어느 쪽이든 Twin·Simulation 까지 흘러간다.
 *
 * <p>그래서 이 테스트는 <b>Jackson 을 직접 검사하지 않는다.</b> 우리가 의존하는
 * 정규화 결과를 고정한다. 라이브러리를 바꿔도 이 단정이 그대로 통과해야 한다.
 *
 * <h2>제공자가 실제로 이렇게 준다</h2>
 * SSAFY 는 금액을 <b>문자열</b>로 준다 ({@code "accountBalance": "3290000"}). 그러나
 * 명세 요청 명세표는 같은 필드를 {@code Long} 으로 적는다 (capability-matrix §2.5 의 3.6).
 * 문서와 실제가 어긋나는 필드이므로 <b>숫자로 와도 문자열로 와도</b> 같은 값이 나와야 한다.
 */
class SsafyJsonBehaviourTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final Long BUSINESS_ID = 7L;
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-08T01:00:00Z"), KST);

	private SsafyStubServer stub;
	private SsafyFinancialAccountAdapter adapter;

	@BeforeEach
	void setUp() {
		stub = SsafyStubServer.start();
		IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
				stub.baseUrl(), "test-api-key", "test-user-key", "test@example.com", "앞서가게",
				"00100", "001", Duration.ofSeconds(2), Duration.ofSeconds(5));
		SsafyHeaderFactory headerFactory = new SsafyHeaderFactory(config,
				new InstitutionTransactionUniqueNoGenerator(CLOCK), CLOCK, config::userKey);
		adapter = new SsafyFinancialAccountAdapter(
				new SsafyFinanceClient(config, headerFactory, new ObjectMapper()),
				new AccountTokens("json-behaviour-secret"));
	}

	@AfterEach
	void tearDown() {
		stub.close();
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("금액 필드는 문자열로 와도 숫자로 와도 같은 값이 된다")
	class AmountTyping {

		@Test
		@DisplayName("계좌 잔액 — 문자열 \"3290000\"")
		void accountBalanceAsString() {
			stub.respond(ACCOUNT_LIST, accountList("\"3290000\""));

			assertThat(firstAccount().currentBalance()).isEqualTo(3_290_000L);
		}

		@Test
		@DisplayName("계좌 잔액 — JSON 숫자 3290000. 명세 TYPE 이 Long 이라 이렇게 올 수 있다")
		void accountBalanceAsNumber() {
			stub.respond(ACCOUNT_LIST, accountList("3290000"));

			assertThat(firstAccount().currentBalance()).isEqualTo(3_290_000L);
		}

		@Test
		@DisplayName("거래 금액·거래후잔액 — 문자열")
		void transactionAmountAsString() {
			stub.respond(TRANSACTIONS, transactions("\"1\"", "\"500000\"", "\"1000000\"", "\"입금 요약\""));

			NormalizedTransaction tx = firstTransaction();
			assertThat(tx.amount()).isEqualTo(500_000L);
			assertThat(tx.balanceAfter()).isEqualTo(1_000_000L);
		}

		@Test
		@DisplayName("거래 금액·거래후잔액 — JSON 숫자")
		void transactionAmountAsNumber() {
			stub.respond(TRANSACTIONS, transactions("\"1\"", "500000", "1000000", "\"입금 요약\""));

			NormalizedTransaction tx = firstTransaction();
			assertThat(tx.amount()).isEqualTo(500_000L);
			assertThat(tx.balanceAfter()).isEqualTo(1_000_000L);
		}
	}

	@Nested
	@DisplayName("없는 필드와 null 필드는 둘 다 '값 없음' 이다 — 빈 문자열이나 0 이 아니다")
	class AbsentFields {

		@Test
		@DisplayName("transactionSummary 필드가 아예 없으면 summary 는 null 이다")
		void missingSummaryIsNull() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"1","list":[
					  {"transactionUniqueNo":"1","transactionDate":"20260908","transactionTime":"120000",
					   "transactionType":"1","transactionBalance":"500000"}
					]}}""");

			assertThat(firstTransaction().description()).isNull();
		}

		@Test
		@DisplayName("transactionSummary 가 null 이면 summary 는 null 이다 — 빈 문자열이 아니다")
		void nullSummaryIsNull() {
			stub.respond(TRANSACTIONS, transactions("\"1\"", "\"500000\"", "\"1000000\"", "null"));

			assertThat(firstTransaction().description()).isNull();
		}

		@Test
		@DisplayName("transactionAfterBalance 가 없으면 balanceAfter 는 null 이고 metadata 에도 넣지 않는다")
		void missingBalanceAfterIsNull() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"1","list":[
					  {"transactionUniqueNo":"1","transactionDate":"20260908","transactionTime":"120000",
					   "transactionType":"1","transactionBalance":"500000","transactionSummary":"입금"}
					]}}""");

			NormalizedTransaction tx = firstTransaction();
			assertThat(tx.balanceAfter()).isNull();
			assertThat(tx.metadata()).doesNotContainKey("balanceAfter");
		}

		@Test
		@DisplayName("빈 문자열 필드는 metadata 에 넣지 않는다 — 값이 없는 것과 같게 다룬다")
		void blankFieldsAreDropped() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"1","list":[
					  {"transactionUniqueNo":"1","transactionDate":"20260908","transactionTime":"120000",
					   "transactionType":"1","transactionBalance":"500000","transactionSummary":"입금",
					   "transactionAccountNo":"","transactionMemo":""}
					]}}""");

			assertThat(firstTransaction().metadata())
					.doesNotContainKey("counterpartyAccountMasked")
					.doesNotContainKey("memo");
		}

		@Test
		@DisplayName("계좌의 선택 필드가 없어도 매핑이 깨지지 않는다")
		void accountOptionalFieldsAbsent() {
			stub.respond(ACCOUNT_LIST, """
					{"Header":{"responseCode":"H0000"},"REC":[
					  {"bankCode":"001","accountNo":"0011234567890123","accountTypeCode":"1",
					   "accountBalance":"1000","accountCreatedDate":"20260101"}
					]}""");

			NormalizedAccount account = firstAccount();
			assertThat(account.currentBalance()).isEqualTo(1_000L);
			assertThat(account.openedAt()).isEqualTo(LocalDate.of(2026, 1, 1));
			assertThat(account.bankName()).isNull();
			assertThat(account.currency()).isNull();
			assertThat(account.lastTransactionAt()).isNull();
		}

		@Test
		@DisplayName("accountTypeCode 가 없으면 현금성 계좌로 보지 않는다 — 없는 값을 1 로 추정하지 않는다")
		void accountWithoutTypeCodeIsSkipped() {
			stub.respond(ACCOUNT_LIST, """
					{"Header":{"responseCode":"H0000"},"REC":[
					  {"bankCode":"001","accountNo":"0011234567890123",
					   "accountBalance":"1000","accountCreatedDate":"20260101"}
					]}""");

			// text() 가 MissingNode 에 "" 를 돌려주면 "1".equals("") 로 걸러진다.
			// null 을 돌려줘도 마찬가지다. 어느 쪽이든 수집 대상이 아니어야 한다 (FR-DATA-020).
			assertThat(adapter.fetchAccounts(BUSINESS_ID, ProviderCredential.none())).isEmpty();
		}
	}

	@Nested
	@DisplayName("REC.totalCount 는 문자열로도 숫자로도 온다")
	class TotalCountTyping {

		@Test
		@DisplayName("문자열 \"1\" 이어도 목록 길이와 같다고 판정한다")
		void totalCountAsString() {
			stub.respond(TRANSACTIONS, transactions("\"1\"", "\"500000\"", "\"1000000\"", "\"입금\""));

			assertThat(slice().transactions()).hasSize(1);
		}

		@Test
		@DisplayName("숫자 1 이어도 목록 길이와 같다고 판정한다")
		void totalCountAsNumber() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":1,"list":[
					  {"transactionUniqueNo":"1","transactionDate":"20260908","transactionTime":"120000",
					   "transactionType":"1","transactionBalance":"500000","transactionSummary":"입금"}
					]}}""");

			assertThat(slice().transactions()).hasSize(1);
		}
	}

	@Nested
	@DisplayName("REC 자체가 없거나 비어도 예외 없이 빈 결과가 된다 (§2.4.4)")
	class EmptyRec {

		@Test
		@DisplayName("계좌가 없으면 REC 가 응답에 없다 — 빈 목록이다")
		void accountListWithoutRec() {
			stub.respond(ACCOUNT_LIST, """
					{"Header":{"responseCode":"H0000"}}""");

			assertThat(adapter.fetchAccounts(BUSINESS_ID, ProviderCredential.none())).isEmpty();
		}

		@Test
		@DisplayName("거래가 없으면 list 가 빈 배열이다")
		void emptyTransactionList() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"0","list":[]}}""");

			assertThat(slice().transactions()).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	private static final String ACCOUNT_LIST = "/edu/demandDeposit/inquireDemandDepositAccountList";
	private static final String TRANSACTIONS = "/edu/demandDeposit/inquireTransactionHistoryList";

	private NormalizedAccount firstAccount() {
		return adapter.fetchAccounts(BUSINESS_ID, ProviderCredential.none()).get(0);
	}

	private NormalizedTransaction firstTransaction() {
		return slice().transactions().get(0);
	}

	private TransactionSlice slice() {
		AccountRef account = adapter.accountRef(
				com.ssafy.apseogage.financial.integration.domain.SecretText.of("0011234567890123"));
		return adapter.fetchTransactions(BUSINESS_ID, ProviderCredential.none(), account,
				LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
	}

	/** @param balance 따옴표를 포함해 넘긴다 — 문자열/숫자 두 형태를 같은 틀로 시험하기 위해서다 */
	private static String accountList(String balance) {
		return """
				{"Header":{"responseCode":"H0000"},"REC":[
				  {"bankCode":"001","bankName":"한국은행","userName":"홍길동",
				   "accountNo":"0011234567890123","accountName":"수시입출금","accountTypeCode":"1",
				   "accountTypeName":"수시입출금","accountCreatedDate":"20260101",
				   "accountExpiryDate":"20310101","dailyTransferLimit":"500000000",
				   "oneTimeTransferLimit":"100000000","accountBalance":%s,
				   "lastTransactionDate":"20260908","currency":"KRW"}
				]}""".formatted(balance);
	}

	private static String transactions(String totalCount, String balance, String afterBalance, String summary) {
		return """
				{"Header":{"responseCode":"H0000"},"REC":{"totalCount":%s,"list":[
				  {"transactionUniqueNo":"1","transactionDate":"20260908","transactionTime":"120000",
				   "transactionType":"1","transactionTypeName":"입금","transactionAccountNo":"",
				   "transactionBalance":%s,"transactionAfterBalance":%s,
				   "transactionSummary":%s,"transactionMemo":""}
				]}}""".formatted(totalCount, balance, afterBalance, summary);
	}
}
