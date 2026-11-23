package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDataset;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Mock ↔ Real 계약 테스트 (FR-DATA-015, FR-DATA-021, FR-DATA-022).
 *
 * <p>"Mock과 실제 Adapter가 같은 정규화 결과를 생성한다"(FR-DATA-015)를 확인한다.
 *
 * <h2>어떻게 비교하는가</h2>
 * 12개월 Seed 픽스처를 <b>SSAFY 응답 형태로 역직렬화해</b> 스텁 서버에 태우고,
 * real Adapter 가 그것을 읽어 만든 정규화 결과를 Mock 의 결과와 맞춘다.
 * 같은 사실을 두 경로로 표현했을 때 같은 값이 나와야 한다.
 *
 * <h2>일부러 비교하지 않는 것</h2>
 * {@code provider} 와 {@code externalRecordId} 는 <b>달라야 정상</b>이다 —
 * 어느 제공자에서 왔는지, 원본 식별자가 무엇인지는 경로마다 다른 사실이다.
 * 이 둘까지 같기를 요구하면 Mock 이 실데이터인 척하게 된다.
 */
class FinancialAccountPortContractTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.ofPattern("yyyyMMdd");
	private static final DateTimeFormatter HHMMSS = DateTimeFormatter.ofPattern("HHmmss");

	private static final Long BUSINESS_ID = 4_2L;
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-08T01:00:00Z"), KST);

	private SsafyStubServer stub;
	private SeedDataset seed;
	private FinancialAccountPort mock;
	private SsafyFinancialAccountAdapter real;

	@BeforeEach
	void setUp() {
		SeedDatasets datasets = SeedDatasets.fromClasspath();
		seed = datasets.forBusiness(BUSINESS_ID);
		mock = new MockFinancialAccountAdapter(datasets);

		stub = SsafyStubServer.start();
		stub.respond("/edu/demandDeposit/inquireDemandDepositAccountList", accountListJson());
		stub.respond("/edu/demandDeposit/inquireTransactionHistoryList", transactionHistoryJson());

		IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
				stub.baseUrl(), "test-api-key", "test-user-key", "test@example.com", "앞서가게",
				"00100", "001", Duration.ofSeconds(2), Duration.ofSeconds(5));
		// 계약 테스트는 계정 API 를 타지 않는다 — 설정에 userKey 가 있는 경로다.
		SsafyHeaderFactory headerFactory = new SsafyHeaderFactory(config,
				new InstitutionTransactionUniqueNoGenerator(CLOCK), CLOCK, config::userKey);
		real = new SsafyFinancialAccountAdapter(
				new SsafyFinanceClient(config, headerFactory, new ObjectMapper()),
				new AccountTokens("contract-test-secret"));
	}

	@AfterEach
	void tearDown() {
		stub.close();
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("계좌 — 두 경로가 같은 잔액·계좌유형·개설일을 만든다")
	void accountsMatch() {
		NormalizedAccount fromMock = mock.fetchAccounts(BUSINESS_ID, ProviderCredential.none()).get(0);
		NormalizedAccount fromReal = real.fetchAccounts(BUSINESS_ID, ProviderCredential.none()).get(0);

		assertThat(fromReal.businessId()).isEqualTo(fromMock.businessId());
		assertThat(fromReal.currentBalance()).isEqualTo(fromMock.currentBalance());
		assertThat(fromReal.accountType()).isEqualTo(fromMock.accountType());
		assertThat(fromReal.openedAt()).isEqualTo(fromMock.openedAt());
		assertThat(fromReal.currency()).isEqualTo(fromMock.currency());
		assertThat(fromReal.account().accountNumberMasked()).isEqualTo(fromMock.account().accountNumberMasked());
	}

	@Test
	@DisplayName("거래 — 건수·합계·방향·발생시각·잔액이 모두 같다")
	void transactionsMatch() {
		TransactionSlice fromMock = fetch(mock);
		TransactionSlice fromReal = fetch(real);

		assertThat(fromReal.transactions()).hasSameSizeAs(fromMock.transactions());
		assertThat(fromReal.totalAmount()).isEqualTo(fromMock.totalAmount());

		for (int i = 0; i < fromMock.transactions().size(); i++) {
			NormalizedTransaction expected = fromMock.transactions().get(i);
			NormalizedTransaction actual = fromReal.transactions().get(i);

			assertThat(actual.businessId()).isEqualTo(expected.businessId());
			assertThat(actual.occurredAt()).isEqualTo(expected.occurredAt());
			assertThat(actual.direction()).isEqualTo(expected.direction());
			assertThat(actual.amount()).isEqualTo(expected.amount());
			assertThat(actual.balanceAfter()).isEqualTo(expected.balanceAfter());
			assertThat(actual.description()).isEqualTo(expected.description());
		}
	}

	@Test
	@DisplayName("수집 구간 — 두 경로가 같은 실제 구간을 보고한다 (FR-DATA-002)")
	void collectionWindowMatches() {
		assertThat(fetch(real).window().actualFrom()).isEqualTo(fetch(mock).window().actualFrom());
		assertThat(fetch(real).window().actualTo()).isEqualTo(fetch(mock).window().actualTo());
		assertThat(fetch(real).window().coveredMonths()).isEqualTo(fetch(mock).window().coveredMonths());
	}

	@Test
	@DisplayName("두 번 조회해도 건수·합계가 늘지 않는다 (FR-DATA-011) — 양쪽 모두")
	void repeatedFetchIsStable() {
		assertStable(mock);
		assertStable(real);
	}

	private void assertStable(FinancialAccountPort port) {
		TransactionSlice first = fetch(port);
		TransactionSlice second = fetch(port);

		assertThat(second.transactions()).hasSameSizeAs(first.transactions());
		assertThat(second.totalAmount()).isEqualTo(first.totalAmount());
		// 원본 식별자까지 같아야 한다 — 건수가 같아도 식별자가 흔들리면 적재 시 중복이 생긴다.
		assertThat(externalIds(second)).isEqualTo(externalIds(first));
	}

	@Test
	@DisplayName("원본 식별자는 경로마다 다르되 각 경로 안에서는 유일하다")
	void externalRecordIdsAreUniqueWithinPath() {
		assertThat(externalIds(fetch(mock))).doesNotHaveDuplicates();
		assertThat(externalIds(fetch(real))).doesNotHaveDuplicates();
	}

	@Test
	@DisplayName("계좌번호 원문이 정규화 결과 어디에도 남지 않는다 (NFR-006)")
	void noRawAccountNumberInResult() {
		String raw = seed.accountRef().accountNumber().reveal();

		String dump = fetch(real).transactions().toString()
				+ real.fetchAccounts(BUSINESS_ID, ProviderCredential.none());

		assertThat(dump).doesNotContain(raw);
	}

	@Test
	@DisplayName("Mock 은 자기가 Mock 임을 숨기지 않는다 — data_source.is_mock 의 근거다")
	void mockDeclaresItself() {
		assertThat(mock.real()).isFalse();
		assertThat(real.real()).isTrue();
	}

	// ────────────────────────────────────────────────────────────

	private TransactionSlice fetch(FinancialAccountPort port) {
		AccountRef account = port.fetchAccounts(BUSINESS_ID, ProviderCredential.none()).get(0).account();
		return port.fetchTransactions(BUSINESS_ID, ProviderCredential.none(), account,
				seed.firstDay(), seed.lastDay());
	}

	private static List<String> externalIds(TransactionSlice slice) {
		return slice.transactions().stream().map(NormalizedTransaction::externalRecordId).toList();
	}

	// ── Seed → SSAFY 응답 형태 ────────────────────────────────

	private String accountListJson() {
		NormalizedAccount account = seed.account();
		return """
				{
				  "Header": {"responseCode": "H0000", "responseMessage": "정상처리 되었습니다."},
				  "REC": [{
				    "bankCode": "%s", "bankName": "%s", "userName": "테스트",
				    "accountNo": "%s", "accountName": "시연 수시입출금",
				    "accountTypeCode": "1", "accountTypeName": "수시입출금",
				    "accountCreatedDate": "%s", "accountExpiryDate": "99991231",
				    "dailyTransferLimit": "500000000", "oneTimeTransferLimit": "100000000",
				    "accountBalance": "%d", "lastTransactionDate": "%s", "currency": "%s"
				  }]
				}"""
				.formatted(account.bankCode(), account.bankName(),
						seed.accountRef().accountNumber().reveal(),
						account.openedAt().format(YYYYMMDD),
						account.currentBalance(),
						account.lastTransactionAt().format(YYYYMMDD),
						account.currency());
	}

	private String transactionHistoryJson() {
		List<NormalizedTransaction> transactions = seed.transactions(seed.firstDay(), seed.lastDay());
		String list = transactions.stream()
				.map(this::transactionJson)
				.collect(Collectors.joining(",\n"));
		return """
				{
				  "Header": {"responseCode": "H0000", "responseMessage": "정상처리 되었습니다."},
				  "REC": {"totalCount": "%d", "list": [%s]}
				}""".formatted(transactions.size(), list);
	}

	private String transactionJson(NormalizedTransaction tx) {
		LocalDate day = tx.occurredAt().atZoneSameInstant(KST).toLocalDate();
		String typeCode = switch (tx.direction()) {
			case IN -> "1";
			case OUT -> "2";
		};
		return """
				{
				  "transactionUniqueNo": "%s", "transactionDate": "%s", "transactionTime": "%s",
				  "transactionType": "%s", "transactionTypeName": "%s", "transactionAccountNo": "",
				  "transactionBalance": "%d", "transactionAfterBalance": "%d",
				  "transactionSummary": "%s", "transactionMemo": ""
				}"""
				.formatted(
						// 채번은 제공자 몫이다. 여기서는 seed 식별자의 해시로 안정적인 값을 만든다.
						Math.abs(tx.externalRecordId().hashCode()),
						day.format(YYYYMMDD),
						tx.occurredAt().atZoneSameInstant(KST).toLocalTime().format(HHMMSS),
						typeCode,
						tx.direction() == com.ssafy.apseogage.financial.integration.domain.Direction.IN
								? "입금" : "출금",
						tx.amount(), tx.balanceAfter(), tx.description());
	}
}
