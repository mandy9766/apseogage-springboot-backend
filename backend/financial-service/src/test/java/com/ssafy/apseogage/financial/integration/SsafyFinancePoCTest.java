package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerificationResult;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyMemberClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyUserKeyProvider;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * INF-001 · SSAFY 금융망 API 실호출 PoC.
 *
 * <p>문서만으로는 알 수 없는 다섯 가지를 <b>실제 호출로</b> 확인하고, 결과를
 * {@code docs/integration/capability-matrix.md} §2.5 에 반영한다.
 * <ol>
 *   <li>{@code accountCreatedDate} 이전을 {@code startDate} 로 넣었을 때 실제 반환되는 최소 날짜</li>
 *   <li>같은 구간 2회 조회 시 {@code transactionUniqueNo} 동일 여부 / 전역 vs 계좌 단위 채번</li>
 *   <li>12개월 한 번에 조회 시 응답 크기·소요 시간·실패 여부</li>
 *   <li>1원 인증 시도 제한·만료</li>
 *   <li>{@code transactionAfterBalance} 누적과 {@code accountBalance} 일치 여부</li>
 * </ol>
 * 여기에 {@code H1007}(기관거래고유번호 중복) 거절과 제공자 응답의 반복 조회 안정성을 더한다.
 * 뒤엣것은 FR-DATA-011 의 <b>저장</b> 멱등성이 아니다 — DB 를 거치지 않으므로 중복 적재가
 * 막히는지는 BE-005 등 저장 경로의 통합 테스트로 확인한다.
 *
 * <h2>실행 조건 — 기본으로 돌지 않는다</h2>
 * 이 테스트는 <b>교육용 금융망에 실제로 계좌와 거래를 만든다.</b> 그래서 일반
 * {@code :financial-service:test} 에서는 실행되지 않는다. 방어선이 두 겹이다.
 * <ol>
 *   <li>Gradle 이 모든 {@code Test} 태스크에서 {@code external-write} 태그를 제외한다</li>
 *   <li>태그 필터를 우회하더라도 {@code ssafy.poc.enabled=true} 가 없으면 건너뛴다</li>
 * </ol>
 *
 * <p><b>자격증명이 있다는 것을 실행 의사로 보지 않는다.</b> 키는 앱을 연동하려고 넣는
 * 것이지 이 테스트를 돌리려고 넣는 것이 아니다 (판정은 {@link PoCExecutionPolicy}).
 *
 * <p>돌리려면 저장소 루트 {@code .env} 에 {@code SSAFY_FINANCE_API_KEY} 와,
 * {@code SSAFY_FINANCE_USER_ID}(이메일) 또는 {@code SSAFY_FINANCE_USER_KEY} 중 하나를
 * 두고 아래를 실행한다. 자격증명이 없으면 실패가 아니라 <b>건너뛴다</b>.
 *
 * <p>{@code userKey} 는 따로 발급받는 값이 아니다. {@code apiKey} + {@code userId} 로
 * 계정 API(§2.2)에서 얻는다 — {@link SsafyUserKeyProvider} 가
 * "설정에 있으면 쓰고, 없으면 조회·생성해 얻는" 부트스트랩을 담당한다.
 *
 * <pre>
 *   ./gradlew :financial-service:ssafyPoc
 * </pre>
 *
 * <h2>부작용</h2>
 * 테스트 계좌가 없으면 <b>수시입출금 상품과 계좌를 만들고 입출금 거래를 생성한다.</b>
 * FR-DATA-017 이 허용하는 "테스트 거래 생성 범위" 다. 이 코드는 테스트 소스에만 있고
 * {@code FinancialAccountPort} 에는 자금 이동 메서드가 없다 — 운영 경로로 새지 않는다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Tag(PoCExecutionPolicy.EXTERNAL_WRITE_TAG)
class SsafyFinancePoCTest {

	private static final Long BUSINESS_ID = 1L;
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final String AUTH_TEXT = "APSEOGAGE";
	private static final int TARGET_MONTHS = 12;

	private static final String PATH_PRODUCT_LIST = "/edu/demandDeposit/inquireDemandDepositList";
	private static final String PATH_PRODUCT_CREATE = "/edu/demandDeposit/createDemandDeposit";
	private static final String PATH_ACCOUNT_CREATE = "/edu/demandDeposit/createDemandDepositAccount";
	private static final String PATH_ACCOUNT_LIST = "/edu/demandDeposit/inquireDemandDepositAccountList";
	private static final String PATH_TRANSACTIONS = "/edu/demandDeposit/inquireTransactionHistoryList";
	private static final String PATH_DEPOSIT = "/edu/demandDeposit/updateDemandDepositAccountDeposit";
	private static final String PATH_WITHDRAWAL = "/edu/demandDeposit/updateDemandDepositAccountWithdrawal";

	/** 결과를 모아 마지막에 파일로 남긴다. capability-matrix §2.5 를 이 표로 채운다. */
	private final Map<String, String> findings = new LinkedHashMap<>();

	private DotEnv env;
	private PoCDumpWriter dumps;
	private SsafyFinanceClient client;
	private SsafyHeaderFactory headerFactory;
	private SsafyFinancialAccountAdapter adapter;
	private SsafyUserKeyProvider userKeyProvider;
	private SecretText resolvedUserKey;
	private ProviderCredential credential;

	private AccountRef primary;
	private AccountRef secondary;

	@BeforeAll
	void setUp() {
		env = DotEnv.load();

		// 자격증명 존재를 실행 의사로 해석하지 않는다 — 키는 앱을 연동하려고 넣는 것이지
		// 이 테스트를 돌리려고 넣는 것이 아니다. 진리표는 PoCExecutionPolicyTest 가 고정한다.
		//
		// userKey 는 발급받아 보관하는 값이 아니라 apiKey + userId 로 얻는 값이다 (§2.2).
		// 그래서 USER_KEY 와 USER_ID 는 둘 중 하나만 있으면 된다.
		boolean hasCredentials = env.has("SSAFY_FINANCE_API_KEY")
				&& (env.has("SSAFY_FINANCE_USER_KEY") || env.has("SSAFY_FINANCE_USER_ID"));
		String optIn = System.getProperty(PoCExecutionPolicy.OPT_IN_PROPERTY);
		assumeTrue(PoCExecutionPolicy.enabled(optIn, hasCredentials),
				PoCExecutionPolicy.skipReason(optIn, hasCredentials));

		Clock clock = Clock.system(KST);
		IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
				env.getOrDefault("SSAFY_FINANCE_BASE_URL", "https://finopenapi.ssafy.io/ssafy/api/v1"),
				env.get("SSAFY_FINANCE_API_KEY"),
				env.getOrDefault("SSAFY_FINANCE_USER_KEY", ""),
				env.getOrDefault("SSAFY_FINANCE_USER_ID", ""),
				// 1원 인증 표시명. PoC 는 계좌 B 에만 쓴다 (§2.9.1, 20자 이하).
				env.getOrDefault("SSAFY_FINANCE_AUTH_TEXT", AUTH_TEXT),
				env.getOrDefault("SSAFY_FINANCE_INSTITUTION_CODE", "00100"),
				env.getOrDefault("SSAFY_FINANCE_FINTECH_APP_NO", "001"),
				Duration.ofSeconds(Long.parseLong(env.getOrDefault("SSAFY_FINANCE_CONNECT_TIMEOUT_SECONDS", "5"))),
				Duration.ofSeconds(Long.parseLong(env.getOrDefault("SSAFY_FINANCE_READ_TIMEOUT_SECONDS", "60"))));

		ObjectMapper objectMapper = new ObjectMapper();
		// 부트스트랩: member/search -> 없으면 member 로 생성 -> 얻은 userKey 를 이후 호출에 쓴다.
		userKeyProvider = new SsafyUserKeyProvider(config, new SsafyMemberClient(config, objectMapper));
		resolvedUserKey = userKeyProvider.userKey();

		headerFactory = new SsafyHeaderFactory(config, new InstitutionTransactionUniqueNoGenerator(clock), clock,
				userKeyProvider);
		client = new SsafyFinanceClient(config, headerFactory, objectMapper);
		adapter = new SsafyFinancialAccountAdapter(client,
				new AccountTokens(env.getOrDefault("ACCOUNT_TOKEN_SECRET", "poc-local-token-secret")));
		credential = ProviderCredential.none();
		dumps = new PoCDumpWriter();

		record("0. userKey 획득 경로",
				("userKey 는 별도 발급받는 값이 아니다 — apiKey + userId 로 계정 API 에서 얻는다 (§2.2.1 생성 / §2.2.2 조회). "
						+ "이번 실행은 %s. 부트스트랩 순서는 member/search 조회 → E4003(계정 없음)이면 member 생성 → 얻은 userKey 로 이후 호출. "
						+ "즉 사전 프로비저닝이 필요한 비밀은 **apiKey 하나**다.")
						.formatted(userKeyProvider.preconfigured()
								? "SSAFY_FINANCE_USER_KEY 설정값을 사용했다 (계정 API 호출 없음)"
								: "SSAFY_FINANCE_USER_ID 로 계정 API 를 호출해 userKey 를 확보했다"));

		record("0-1. 명세와 실제 응답이 다른 곳 (실호출로 확인)",
				"updateDemandDepositAccountDeposit / updateDemandDepositAccountWithdrawal 의 transactionBalance 는 "
						+ "명세 요청 메시지 명세표가 TYPE=Long 이라고 적지만 **JSON 숫자로 보내면 Q1001(요청 본문 형식 오류)로 거절된다**. "
						+ "같은 절의 예시 JSON 처럼 문자열(\"500000\")로 보내야 H0000 이 온다. 2026-09-09 실호출 2회로 확인했다 "
						+ "(숫자 → Q1001, 문자열 → H0000 + REC.transactionUniqueNo). 명세표가 틀렸고 예시가 맞다. "
						+ "우리 조회 API 는 전부 문자열 파라미터라 영향이 없지만, 자금 이동 API 를 쓰는 코드가 생기면 이 규칙을 따라야 한다.");

		prepareAccounts();
	}

	// ────────────────────────────────────────────────────────────
	// 준비 — 테스트 계좌와 거래 (FR-DATA-017 "테스트 거래 생성 범위")

	private void prepareAccounts() {
		List<NormalizedAccount> accounts = adapter.fetchAccounts(BUSINESS_ID, credential);
		dumps.write("ssafy-01-account-list", client.call(PATH_ACCOUNT_LIST,
				"inquireDemandDepositAccountList", null, credential));

		while (accounts.size() < 2) {
			createAccount();
			accounts = adapter.fetchAccounts(BUSINESS_ID, credential);
		}

		primary = accounts.get(0).account();
		secondary = accounts.get(1).account();

		boolean primaryEmpty = adapter.fetchTransactions(BUSINESS_ID, credential, primary,
				twelveMonthsAgo(), today()).transactions().isEmpty();
		boolean secondaryEmpty = adapter.fetchTransactions(BUSINESS_ID, credential, secondary,
				twelveMonthsAgo(), today()).transactions().isEmpty();
		if (primaryEmpty || secondaryEmpty) {
			generateCrossTransactions(6);
		}
	}

	/**
	 * 두 계좌에 <b>번갈아</b> 거래를 만든다.
	 *
	 * <p>한 계좌를 다 채우고 다음 계좌로 넘어가면, 전역 채번이든 계좌 단위 채번이든
	 * 두 계좌의 번호 집합이 겹치지 않아 구분되지 않는다. 교차로 넣어야
	 * "A-1, B-1, A-2, B-2 …" 순서에서 번호가 어떻게 붙는지 보인다.
	 */
	private void generateCrossTransactions(int rounds) {
		for (int i = 0; i < rounds; i++) {
			deposit(primary, 500_000L + (i * 10_000L), "PoC A입금 " + i);
			deposit(secondary, 300_000L + (i * 10_000L), "PoC B입금 " + i);
			if (i % 2 == 0) {
				withdraw(primary, 120_000L, "PoC A출금 " + i);
				withdraw(secondary, 90_000L, "PoC B출금 " + i);
			}
		}
	}

	private void createAccount() {
		String productNo = firstProductNo();
		client.call(PATH_ACCOUNT_CREATE, "createDemandDepositAccount",
				Map.of("accountTypeUniqueNo", productNo), credential);
	}

	/** 이미 등록한 상품이 있으면 재사용한다. 매 실행마다 상품을 늘리지 않는다. */
	private String firstProductNo() {
		JsonNode list = client.call(PATH_PRODUCT_LIST, "inquireDemandDepositList", null, credential);
		JsonNode rec = list.path("REC");
		if (rec.isArray() && !rec.isEmpty()) {
			return rec.get(0).path("accountTypeUniqueNo").asText();
		}
		// §2.4.1 은 Header 에서 userKey 를 제외한다 (관리자 API).
		JsonNode created = client.call(PATH_PRODUCT_CREATE, "createDemandDeposit",
				Map.of("bankCode", "001", "accountName", "앞서가게 PoC 수시입출금",
						"accountDescription", "INF-001 연동 검증용"),
				headerFactory.createWithoutUserKey("createDemandDeposit"));
		JsonNode createdRec = created.path("REC");
		return (createdRec.isArray() ? createdRec.get(0) : createdRec).path("accountTypeUniqueNo").asText();
	}

	/**
	 * {@code transactionBalance} 를 <b>문자열로</b> 보낸다.
	 *
	 * <p>명세 요청 메시지 명세표는 TYPE 을 {@code Long} 으로 적지만, 같은 절의 예시 JSON 은
	 * {@code "transactionBalance": "100000000"} 으로 문자열이다. 2026-09-09 실호출로 확인한
	 * 결과 <b>JSON 숫자로 보내면 {@code Q1001}(요청 본문 형식 오류)로 거절되고 문자열만
	 * 받는다.</b> 명세표가 틀렸다 — capability-matrix §2.5 의 6번 항목에 기록했다.
	 */
	private void deposit(AccountRef account, long amount, String summary) {
		client.call(PATH_DEPOSIT, "updateDemandDepositAccountDeposit",
				Map.of("accountNo", account.accountNumber().reveal(),
						"transactionBalance", String.valueOf(amount),
						"transactionSummary", summary),
				credential);
	}

	private void withdraw(AccountRef account, long amount, String summary) {
		client.call(PATH_WITHDRAWAL, "updateDemandDepositAccountWithdrawal",
				Map.of("accountNo", account.accountNumber().reveal(),
						"transactionBalance", String.valueOf(amount),
						"transactionSummary", summary),
				credential);
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@Order(1)
	@DisplayName("1. accountCreatedDate 이전을 startDate 로 넣으면 실제로 언제부터 돌려주는가")
	void historyLowerBound() {
		NormalizedAccount account = adapter.fetchAccounts(BUSINESS_ID, credential).get(0);
		LocalDate openedAt = account.openedAt();
		LocalDate farPast = openedAt.minusYears(2);

		TransactionSlice slice = adapter.fetchTransactions(BUSINESS_ID, credential, primary, farPast, today());

		// 요청 구간보다 좁게 오는 것이 정상이다. 실패하지 않고 실제 구간을 보고해야 한다.
		assertThat(slice.window().requestedFrom()).isEqualTo(farPast);
		if (slice.window().actualFrom() != null) {
			assertThat(slice.window().actualFrom()).isAfterOrEqualTo(openedAt);
		}

		record("1. 이력 하한",
				"계좌개설일 %s, 요청 시작일 %s → 실제 최소 거래일 %s (건수 %d). 개설일 이전 거래는 반환되지 않는다."
						.formatted(openedAt, farPast, slice.window().actualFrom(), slice.window().recordCount())
						+ " 소급 거래를 만들 수단이 명세에 없으므로(입금·출금·이체·일괄입금 어디에도 거래일자 지정 파라미터가 없다)"
						+ " 이 제공자로는 12개월 실이력을 만들 수 없다."
						+ " FR-DATA-002 의 '부족 기간·신뢰 수준' 은 data_source.collection_start_at/end_at 과"
						+ " CollectionWindow.shortfallMonths(12) 로 화면에 그대로 표시한다.");
	}

	@Test
	@Order(2)
	@DisplayName("2. transactionUniqueNo 는 전역 채번인가 계좌 단위 채번인가")
	void transactionUniqueNoScope() {
		List<String> first = rawUniqueNos(primary);
		List<String> repeated = rawUniqueNos(primary);
		List<String> other = rawUniqueNos(secondary);

		// 같은 구간을 두 번 조회하면 같은 번호가 나와야 한다. 아니면 증분 수집이 성립하지 않는다.
		assertThat(repeated).isEqualTo(first);

		Set<String> overlap = first.stream().filter(other::contains).collect(Collectors.toSet());
		boolean perAccount = !overlap.isEmpty();
		String scope = other.isEmpty()
				? "INCONCLUSIVE (두 번째 계좌에 거래가 없다)"
				: perAccount ? "계좌 단위 채번" : "전역 채번으로 보인다";

		record("2. 채번 범위",
				("같은 구간 2회 조회 시 transactionUniqueNo 동일 = %s. 계좌 A %d건(%s~%s), 계좌 B %d건(%s~%s), 교집합 %d건 → %s. "
						+ "external_record_id 는 %s")
						.formatted(repeated.equals(first),
								first.size(), min(first), max(first),
								other.size(), min(other), max(other),
								overlap.size(), scope,
								perAccount || other.isEmpty()
										? "{accountToken}:{transactionUniqueNo} 로 구성한다 (안전한 쪽)"
										: "transactionUniqueNo 만으로도 유일하지만, 손해가 비대칭이라 계좌 토큰을 계속 붙인다"));
	}

	@Test
	@Order(3)
	@DisplayName("3. 12개월을 한 번에 조회할 수 있는가 (페이징 파라미터가 없다)")
	void twelveMonthBulkQuery() {
		long startedAt = System.nanoTime();
		JsonNode raw = client.call(PATH_TRANSACTIONS, "inquireTransactionHistoryList",
				Map.of("accountNo", primary.accountNumber().reveal(),
						"startDate", twelveMonthsAgo().toString().replace("-", ""),
						"endDate", today().toString().replace("-", ""),
						"transactionType", "A", "orderByType", "ASC"),
				credential);
		Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

		int declared = raw.path("REC").path("totalCount").asInt();
		int actual = raw.path("REC").path("list").size();
		int bytes = raw.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;

		dumps.write("ssafy-02-transactions-12m", raw);

		// totalCount 와 목록 길이가 다르면 잘려서 온 것이다 — 기간 분할이 필요하다는 신호다.
		assertThat(actual).isEqualTo(declared);

		record("3. 12개월 일괄 조회",
				"성공. totalCount=%d, 목록 길이=%d, 응답 %,d bytes, 소요 %d ms. 잘림 없음 → 이 건수 수준에서는 기간 분할이 필요 없다. 다만 페이징 파라미터가 없으므로 건수가 커지면 read timeout 이 유일한 안전장치다 (현재 %s)."
						.formatted(declared, actual, bytes, elapsed.toMillis(),
								env.getOrDefault("SSAFY_FINANCE_READ_TIMEOUT_SECONDS", "60") + "s"));
	}

	@Test
	@Order(4)
	@DisplayName("4. 1원 인증 시도 제한·만료 (명세에 규정이 없다)")
	void oneWonAuthLimits() {
		adapter.startOwnershipVerification(BUSINESS_ID, credential, secondary, AUTH_TEXT);

		List<String> codes = new ArrayList<>();
		for (int attempt = 0; attempt < 6; attempt++) {
			IntegrationException failure = catchThrowableOfType(IntegrationException.class,
					() -> adapter.confirmOwnershipVerification(BUSINESS_ID, credential, secondary, AUTH_TEXT, "0000"));
			codes.add(failure == null ? "SUCCESS(0000 이 실제 코드였다)" : String.valueOf(failure.providerCode()));
		}

		String authCode = readAuthCodeFromHistory(secondary);
		String outcome;
		if (authCode == null) {
			outcome = "거래내역에서 인증코드를 찾지 못했다";
		}
		else {
			OwnershipVerificationResult result = adapter.confirmOwnershipVerification(
					BUSINESS_ID, credential, secondary, AUTH_TEXT, authCode);
			outcome = "정확한 코드 검증 결과 verified=" + result.verified();
		}

		boolean limitObserved = codes.stream().anyMatch(code -> !"A1088".equals(code) && !"A1090".equals(code));

		record("4. 1원 인증 제한·만료",
				("틀린 코드 6회 연속 시도 응답코드=%s → 시도 횟수 제한 %s. %s. "
						+ "만료는 명세에 에러코드(A1087)만 있고 시간 값이 없다 — 짧은 관측으로는 확정할 수 없어 UNKNOWN 으로 남긴다 (OI-017). "
						+ "우리 쪽 만료·시도 제한은 DS-07/DS-08 계약(410/429)대로 서비스가 직접 관리한다.")
						.formatted(codes, limitObserved ? "관측됨" : "6회까지는 관측되지 않음", outcome));
	}

	@Test
	@Order(5)
	@DisplayName("5. transactionAfterBalance 누적이 accountBalance 와 일치하는가")
	void balanceConsistency() {
		NormalizedAccount account = adapter.fetchAccounts(BUSINESS_ID, credential).stream()
				.filter(a -> a.account().externalAccountId().equals(primary.externalAccountId()))
				.findFirst()
				.orElseThrow();
		TransactionSlice slice = adapter.fetchTransactions(BUSINESS_ID, credential, primary,
				twelveMonthsAgo(), today());

		assumeTrue(!slice.transactions().isEmpty(), "거래가 없어 잔액 정합성을 확인할 수 없다");

		NormalizedTransaction last = slice.transactions().get(slice.transactions().size() - 1);
		long delta = account.currentBalance() - last.balanceAfter();

		// 마지막 거래 후 잔액이 곧 현재 잔액이어야 한다. 어긋나면 우리가 못 보는 거래가 있다는 뜻이다.
		assertThat(delta).isZero();

		record("5. 잔액 정합성",
				"마지막 거래의 transactionAfterBalance(%,d) == accountBalance(%,d). 차이 %,d원. → 계좌 잔액을 거래 누적으로 재구성할 수 있다 (FR-DATA-019 계좌별 원본·합계 구성 내역의 근거)."
						.formatted(last.balanceAfter(), account.currentBalance(), delta));
	}

	@Test
	@Order(6)
	@DisplayName("6. 기관거래고유번호를 재사용하면 H1007 로 거절된다")
	void duplicateTransactionNoRejected() {
		String reused = headerFactory.create("inquireDemandDepositAccountList", credential)
				.get("institutionTransactionUniqueNo");

		Map<String, String> header = headerFactory.create("inquireDemandDepositAccountList", credential, reused);
		client.call(PATH_ACCOUNT_LIST, "inquireDemandDepositAccountList", null, header);

		Map<String, String> sameHeader = headerFactory.create("inquireDemandDepositAccountList", credential, reused);
		IntegrationException failure = catchThrowableOfType(IntegrationException.class,
				() -> client.call(PATH_ACCOUNT_LIST, "inquireDemandDepositAccountList", null, sameHeader));

		assertThat(failure).isNotNull();
		assertThat(failure.providerCode()).isEqualTo("H1007");
		assertThat(failure.type()).isEqualTo(IntegrationErrorType.DUPLICATE_TRANSACTION_NO);
		assertThat(failure.retryableWithNewTransactionNo()).isTrue();
		// 예외 메시지에 자격증명이 섞이면 그대로 로그와 data_source.last_error_message 로 간다.
		assertThat(failure.getMessage()).doesNotContain(env.get("SSAFY_FINANCE_API_KEY"));
		assertThat(failure.getMessage()).doesNotContain(resolvedUserKey.reveal());

		record("6. H1007 중복 거절",
				"같은 institutionTransactionUniqueNo 로 두 번 호출 → 두 번째가 H1007 로 거절된다. "
						+ "즉 재시도에 같은 번호를 재사용할 수 없다. 멱등성은 외부 요청 단위가 아니라 "
						+ "source_record.external_record_id / source_fingerprint 로 잡아야 한다 (BE-005).");
	}

	@Test
	@Order(7)
	@DisplayName("7. 같은 구간을 두 번 조회하면 응답이 같다 (저장 멱등성은 BE-005 에서 확인한다)")
	void repeatedCollectionIsStable() {
		TransactionSlice first = adapter.fetchTransactions(BUSINESS_ID, credential, primary,
				twelveMonthsAgo(), today());
		TransactionSlice second = adapter.fetchTransactions(BUSINESS_ID, credential, primary,
				twelveMonthsAgo(), today());

		assertThat(second.transactions()).hasSameSizeAs(first.transactions());
		assertThat(second.totalAmount()).isEqualTo(first.totalAmount());

		List<String> firstIds = first.transactions().stream().map(NormalizedTransaction::externalRecordId).toList();
		List<String> secondIds = second.transactions().stream().map(NormalizedTransaction::externalRecordId).toList();
		assertThat(secondIds).isEqualTo(firstIds);
		assertThat(secondIds).doesNotHaveDuplicates();

		record("7. 제공자 응답의 반복 조회 안정성",
				("같은 구간을 연속 2회 조회: 건수 %d → %d, 합계 %,d → %,d, external_record_id 목록 동일. "
						+ "이것은 제공자가 같은 요청에 같은 식별자를 돌려준다는 확인이고, "
						+ "FR-DATA-011 의 저장 멱등성을 확인한 것이 아니다 — DB 를 거치지 않았다. "
						+ "중복 적재가 실제로 막히는지는 UNIQUE(data_source_id, external_record_id) 와 정규화 규칙이 "
						+ "함께 만드는 성질이라 BE-005 등 저장 경로의 통합 테스트로 확인한다.")
						.formatted(first.transactions().size(), second.transactions().size(),
								first.totalAmount(), second.totalAmount()));
	}

	@Test
	@Order(8)
	@DisplayName("8. 덤프에 apiKey·userKey·계좌번호·userId 원문이 남지 않는다 (NFR-006)")
	void dumpsContainNoSecrets() {
		List<String> secrets = new ArrayList<>(List.of(
				env.get("SSAFY_FINANCE_API_KEY"),
				resolvedUserKey.reveal(),
				primary.accountNumber().reveal(),
				secondary.accountNumber().reveal(),
				// 자격증명은 아니지만 커밋되는 파일이다. 첫 실행에서 예금주명이 그대로 남았다.
				env.getOrDefault("SSAFY_FINANCE_USER_ID", "")));

		List<String> leaked = dumps.findLeaks(secrets);

		assertThat(leaked)
				.as("docs/integration/samples 안의 파일에 원문이 남아 있다")
				.isEmpty();
	}

	// ────────────────────────────────────────────────────────────

	@AfterAll
	void writeFindings() {
		if (findings.isEmpty()) {
			return;
		}
		StringBuilder report = new StringBuilder("""
				# SSAFY 금융망 API 실호출 PoC 결과

				> `SsafyFinancePoCTest` 가 생성한다. 손으로 고치지 말고 테스트를 다시 돌린다.
				> 이 문서의 내용은 **호출 검증** 근거다 (문서 근거와 구분해 capability-matrix §2.5 에 옮긴다).

				""");
		report.append("실행 시각: ").append(java.time.OffsetDateTime.now(KST)).append("\n\n");
		findings.forEach((key, value) -> report.append("## ").append(key).append("\n\n")
				.append(value).append("\n\n"));

		dumps.writeText("ssafy-poc-findings.md", report.toString());
	}

	private void record(String key, String value) {
		findings.put(key, value);
	}

	private List<String> rawUniqueNos(AccountRef account) {
		JsonNode raw = client.call(PATH_TRANSACTIONS, "inquireTransactionHistoryList",
				Map.of("accountNo", account.accountNumber().reveal(),
						"startDate", twelveMonthsAgo().toString().replace("-", ""),
						"endDate", today().toString().replace("-", ""),
						"transactionType", "A", "orderByType", "ASC"),
				credential);
		List<String> values = new ArrayList<>();
		raw.path("REC").path("list").forEach(node -> values.add(node.path("transactionUniqueNo").asText()));
		return values;
	}

	private String readAuthCodeFromHistory(AccountRef account) {
		JsonNode raw = client.call(PATH_TRANSACTIONS, "inquireTransactionHistoryList",
				Map.of("accountNo", account.accountNumber().reveal(),
						"startDate", today().minusDays(1).toString().replace("-", ""),
						"endDate", today().toString().replace("-", ""),
						"transactionType", "A", "orderByType", "DESC"),
				credential);
		for (JsonNode node : raw.path("REC").path("list")) {
			String summary = node.path("transactionSummary").asText("");
			if (summary.startsWith(AUTH_TEXT)) {
				String[] parts = summary.trim().split("\\s+");
				return parts[parts.length - 1];
			}
		}
		return null;
	}

	private static String min(List<String> values) {
		return values.isEmpty() ? "-" : values.get(0);
	}

	private static String max(List<String> values) {
		return values.isEmpty() ? "-" : values.get(values.size() - 1);
	}

	private static LocalDate today() {
		return LocalDate.now(KST);
	}

	private static LocalDate twelveMonthsAgo() {
		return today().minusMonths(TARGET_MONTHS);
	}
}
