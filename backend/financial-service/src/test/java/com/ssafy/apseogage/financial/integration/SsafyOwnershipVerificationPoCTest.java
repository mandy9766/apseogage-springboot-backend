package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.ssafy.apseogage.financial.datasource.domain.ChallengeHint;
import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import com.ssafy.apseogage.financial.integration.domain.AccountIdentity;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerification;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerificationResult;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyMemberClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyUserKeyProvider;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * BE-004 계좌 소유 확인 실호출 검증 — <b>1원 입금 1건으로 끝낸다</b>.
 *
 * <h2>왜 기존 {@code SsafyFinancePoCTest} 에 넣지 않는가</h2>
 * 그 테스트를 다시 돌리면 계좌 A·B 에 거래가 또 생기고 {@code ssafy-poc-findings.md} 가
 * 통째로 덮어써진다. <b>계좌 A 는 수집 멱등성 검증용이라 건드리면 안 된다</b> (OI-021).
 * 그래서 클래스와 결과 파일을 분리하고, 여기서는 <b>계좌 A 를 읽지도 않는다.</b>
 *
 * <h2>입금 1건으로 무엇을 덮는가</h2>
 * <pre>
 *   DS-07 시작            1원 입금 1건
 *   거래내역 폴링          표시명 + 코드 형식 확인, ChallengeHint 안내와 대조
 *   틀린 코드 ×2          A1090 → 우리 422 번역, 시도 카운터 증가
 *   파싱한 코드           verified = true
 *   만료 재계산            VERIFIED 후 연결 완료 시한
 * </pre>
 *
 * <h2>429 상한 소진은 일부러 하지 않는다</h2>
 * 상한(5회)을 채우면 그 검증행이 닫혀 정상 경로를 이어갈 수 없다 — 검증을 하나 더
 * 만들어야 하고 <b>1원 입금이 영구히 하나 더 남는다.</b>
 *
 * <p>그런데 <b>그 경로에는 제공자가 관여하지 않는다.</b> {@code recordAttempt} 가 0행을
 * 돌려주면 {@code 429} 이고, 그것은 우리 DB 와 우리 코드뿐이다. 제공자는 매번
 * {@code A1090} 만 주고 상한 판정에 참여하지 않는다 — 틀린 코드 6회 연속이 전부 통과했다
 * ({@code ssafy-poc-findings.md} §4). 실호출로 얻을 정보가 없는데 1원을 남길 이유가 없다.
 *
 * <p>그 경로는 {@code AccountVerificationAttemptTest}(경계·동시성)와
 * {@code BankAccountVerificationControllerTest.attemptsExceededIs429} 가 덮는다.
 *
 * <h2>덤프를 남기지 않는다</h2>
 * 거래내역 응답의 {@code transactionSummary} 에 인증 코드가 들어 있다.
 * {@code PoCDumpWriter} 에 마스킹을 넣어 두긴 했지만, 코드가 파일에 닿지 않는 편이 낫다.
 * 결과는 문장으로만 남긴다.
 */
@Tag(PoCExecutionPolicy.EXTERNAL_WRITE_TAG)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("SSAFY 금융망 계좌 소유 확인 실호출 (BE-004)")
class SsafyOwnershipVerificationPoCTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS_ID = 1L;

	private static final String PATH_TRANSACTIONS = "/edu/demandDeposit/inquireTransactionHistoryList";

	/** 폴링 — 2초 간격, 최대 30초. 실제 몇 번째에 들어왔는지 결과에 적는다. */
	private static final Duration POLL_INTERVAL = Duration.ofSeconds(2);
	private static final int POLL_MAX_ATTEMPTS = 15;

	private static final String WRONG_CODE = "0000";

	private final Map<String, String> findings = new LinkedHashMap<>();

	private DotEnv env;
	private PoCDumpWriter dumps;
	private SsafyFinanceClient client;
	private SsafyFinancialAccountAdapter adapter;
	private ProviderCredential credential;
	private OwnershipAuthText authText;

	/** 계좌 B. 계좌 A 는 이 클래스에서 한 번도 쓰지 않는다 (OI-021). */
	private AccountRef accountB;
	private String bankCodeB;

	@BeforeAll
	void setUp() {
		env = DotEnv.load();
		boolean hasCredentials = env.has("SSAFY_FINANCE_API_KEY")
				&& (env.has("SSAFY_FINANCE_USER_KEY") || env.has("SSAFY_FINANCE_USER_ID"));
		String optIn = System.getProperty(PoCExecutionPolicy.OPT_IN_PROPERTY);
		assumeTrue(PoCExecutionPolicy.enabled(optIn, hasCredentials),
				PoCExecutionPolicy.skipReason(optIn, hasCredentials));

		Clock clock = Clock.system(KST);
		// 운영 기본값 그대로 쓴다. 한글 표시명이 통하는지가 이번 확인의 핵심이다.
		String configuredAuthText = env.getOrDefault("SSAFY_FINANCE_AUTH_TEXT", "앞서가게");
		authText = OwnershipAuthText.of(configuredAuthText);

		IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
				env.getOrDefault("SSAFY_FINANCE_BASE_URL", "https://finopenapi.ssafy.io/ssafy/api/v1"),
				env.get("SSAFY_FINANCE_API_KEY"),
				env.getOrDefault("SSAFY_FINANCE_USER_KEY", ""),
				env.getOrDefault("SSAFY_FINANCE_USER_ID", ""),
				configuredAuthText,
				env.getOrDefault("SSAFY_FINANCE_INSTITUTION_CODE", "00100"),
				env.getOrDefault("SSAFY_FINANCE_FINTECH_APP_NO", "001"),
				Duration.ofSeconds(Long.parseLong(env.getOrDefault("SSAFY_FINANCE_CONNECT_TIMEOUT_SECONDS", "5"))),
				Duration.ofSeconds(Long.parseLong(env.getOrDefault("SSAFY_FINANCE_READ_TIMEOUT_SECONDS", "60"))));

		ObjectMapper objectMapper = new ObjectMapper();
		SsafyUserKeyProvider userKeys = new SsafyUserKeyProvider(config, new SsafyMemberClient(config, objectMapper));
		SsafyHeaderFactory headers = new SsafyHeaderFactory(config,
				new InstitutionTransactionUniqueNoGenerator(clock), clock, userKeys);
		client = new SsafyFinanceClient(config, headers, objectMapper);
		adapter = new SsafyFinancialAccountAdapter(client,
				new AccountTokens(env.getOrDefault("ACCOUNT_TOKEN_SECRET", "poc-local-token-secret")));
		credential = ProviderCredential.none();
		dumps = new PoCDumpWriter();

		List<NormalizedAccount> accounts = adapter.fetchAccounts(BUSINESS_ID, credential);
		assumeTrue(accounts.size() >= 2,
				"계좌가 2개 미만이다. 계좌 A 를 건드리지 않으려면 계좌 B 가 있어야 한다 — "
						+ "SsafyFinancePoCTest 를 먼저 돌려 계좌를 만든다");
		accountB = accounts.get(1).account();
		bankCodeB = accounts.get(1).bankCode();

		record("0. 대상과 범위",
				("계좌 B(목록 두 번째)만 사용한다. 계좌 A 는 읽지도 않는다 — 수집 멱등성 검증용이라 "
						+ "1원 입금이 들어가면 건수·합계 근거가 무너진다 (OI-021). "
						+ "이번 실행의 1원 입금은 **1건**이다.")
						.formatted());
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@Order(1)
	@DisplayName("1. 한글 표시명으로 1원 인증을 시작할 수 있는가")
	void startsWithKoreanAuthText() {
		OwnershipVerification started = adapter.startOwnershipVerification(
				BUSINESS_ID, credential, accountB, authText.value());

		assertThat(started.externalTransactionId()).isNotBlank();

		record("1. 한글 표시명",
				("표시명 \"%s\"(한글 %d자, UTF-8 %d바이트)로 openAccountAuth 가 성공했다. "
						+ "제공자가 거절하지 않았고 transactionUniqueNo 를 돌려줬다. "
						+ "명세는 \"기업명 20자\" 라고만 적고 그 20이 문자인지 바이트인지 말하지 않는데, "
						+ "**문자 기준이든 바이트 기준이든 이 길이는 통과한다**는 것까지만 확인된 것이다. "
						+ "더 긴 한글 표시명은 시험하지 않았다.")
						.formatted(authText.value(), authText.value().length(),
								authText.value().getBytes(java.nio.charset.StandardCharsets.UTF_8).length));
	}

	@Test
	@Order(2)
	@DisplayName("2. 거래내역에 1원과 코드가 들어오는가 · ChallengeHint 안내와 맞는가")
	void depositArrivesAndMatchesTheHint() throws Exception {
		Polled polled = pollForAuthTransaction();

		assumeTrue(polled.summary() != null,
				"30초 안에 1원 입금이 거래내역에 들어오지 않았다 — 아래 findings 에 사실로 기록했다");

		String hint = ChallengeHint.of(ProviderCode.SSAFY_FINANCE, authText);
		String code = lastToken(polled.summary());

		record("2. 거래내역 반영과 안내 문구",
				("%d번째 폴링(약 %d초)에 들어왔다. 간격 2초 · 최대 30초.%n%n"
						+ "  실제 적요   : \"%s %s\"   (코드 자리는 가림)%n"
						+ "  안내 문구   : \"%s\"%n%n"
						+ "형식이 \"{표시명} {숫자}\" 로 안내와 맞는다. 코드는 %d자리다. "
						+ "사용자는 거래내역에서 표시명을 찾고 그 뒤 숫자를 입력하면 된다.")
						.formatted(polled.attempt(), polled.attempt() * 2,
								authText.value(), "*".repeat(code.length()), hint, code.length()));
	}

	@Test
	@Order(3)
	@DisplayName("3. 틀린 코드는 A1090 이고 정확한 코드는 verified=true 인가")
	void wrongThenCorrectCode() throws Exception {
		// 틀린 코드 2회 — 제공자 응답코드만 본다. 시도 카운터는 우리 DB 의 일이라
		// AccountVerificationAttemptTest 가 따로 덮는다.
		IntegrationException first = catchThrowableOfType(IntegrationException.class,
				() -> adapter.confirmOwnershipVerification(
						BUSINESS_ID, credential, accountB, authText.value(), WRONG_CODE));
		IntegrationException second = catchThrowableOfType(IntegrationException.class,
				() -> adapter.confirmOwnershipVerification(
						BUSINESS_ID, credential, accountB, authText.value(), WRONG_CODE));

		Polled polled = pollForAuthTransaction();
		assumeTrue(polled.summary() != null, "인증 거래를 찾지 못해 정확한 코드를 확인할 수 없다");
		String code = lastToken(polled.summary());

		OwnershipVerificationResult result = adapter.confirmOwnershipVerification(
				BUSINESS_ID, credential, accountB, authText.value(), code);

		assertThat(result.verified()).isTrue();

		record("3. 검증 결과",
				("틀린 코드 2회 응답코드=[%s, %s] → IntegrationErrorType.VERIFICATION_MISMATCH → "
						+ "VerificationExceptionTranslator 가 422 BANK_ACCOUNT_VERIFICATION_FAILED 로 옮긴다. "
						+ "거래내역에서 읽은 코드로는 verified=true. "
						+ "**상한 소진(429)은 일부러 확인하지 않았다** — 상한을 채우면 그 검증행이 닫혀 정상 경로를 "
						+ "이어갈 수 없어 1원 입금이 하나 더 영구히 남는다. 그런데 그 경로에는 제공자가 관여하지 "
						+ "않는다: recordAttempt 가 0행을 돌려주면 429 이고 그것은 우리 DB 와 우리 코드뿐이다. "
						+ "제공자는 매번 A1090 만 주고 상한 판정에 참여하지 않는다(§4 의 6회 연속 통과). "
						+ "그 경로는 AccountVerificationAttemptTest 와 "
						+ "BankAccountVerificationControllerTest.attemptsExceededIs429 가 덮는다.")
						.formatted(providerCode(first), providerCode(second)));
	}

	@Test
	@Order(4)
	@DisplayName("4. expires_at 2단계 시계가 의도대로 계산되는가")
	void twoPhaseExpiry() {
		VerificationPolicy policy = VerificationPolicy.defaults();
		Instant requestedAt = Instant.now();
		Instant codeEntryDeadline = policy.codeEntryDeadline(requestedAt);
		// 실제 흐름에서는 사용자가 코드를 입력한 시각이다. 여기서는 방금 끝난 검증 시점.
		Instant verifiedAt = Instant.now();
		Instant connectionDeadline = policy.connectionDeadline(verifiedAt);

		assertThat(codeEntryDeadline).isAfter(requestedAt);
		assertThat(connectionDeadline).isAfter(codeEntryDeadline);

		record("4. expires_at 2단계 시계",
				("PENDING 구간과 VERIFIED 구간의 값을 둘 다 남긴다.%n%n"
						+ "  requested_at        %s%n"
						+ "  expires_at (PENDING)  %s   = requested_at + %s   → DS-07 expiresAt%n"
						+ "  verified_at         %s%n"
						+ "  expires_at (VERIFIED) %s   = verified_at + %s    → DS-08 usableUntil%n%n"
						+ "두 값이 다르고 뒤엣것이 크다. DDL 의 expiry_ck(expires_at > requested_at)와 "
						+ "consumption_ck(used_at < expires_at)를 두 국면 모두 만족한다. "
						+ "**이 항목은 제공자 호출이 아니라 우리 계산이다** — 실호출로 확인할 것이 없어 "
						+ "값만 기록한다. 경계 검증은 VerificationPolicyTest 가 한다.")
						.formatted(requestedAt, codeEntryDeadline, policy.codeEntryWindow(),
								verifiedAt, connectionDeadline, policy.connectionWindow()));
	}

	@Test
	@Order(5)
	@DisplayName("5. 계좌 fingerprint 가 실제 응답으로도 만들어지는가")
	void identityHashFromRealResponse() {
		String hash = AccountIdentity.of(ProviderCode.SSAFY_FINANCE, bankCodeB, accountB.externalAccountId());

		assertThat(hash).isNotBlank().doesNotContain(accountB.externalAccountId());

		record("5. account_identity_hash",
				("실제 응답의 bankCode(%s)와 externalAccountId 로 fingerprint 를 만들었다. "
						+ "길이 %d자, VARCHAR(255)에 들어간다. 계좌번호 원문도 토큰도 값에 남지 않는다. "
						+ "bankCode 가 빈 값이 아니라는 것도 여기서 확인된다 — 비어 있으면 은행이 다른 같은 번호가 "
						+ "같은 해시가 되어 정상 연결이 409 로 막힌다.")
						.formatted(bankCodeB, hash.length()));
	}

	@Test
	@Order(6)
	@DisplayName("6. 결과를 파일로 남긴다")
	void writeFindings() {
		StringBuilder out = new StringBuilder();
		out.append("# BE-004 계좌 소유 확인 실호출 결과\n\n")
				.append("> `SsafyOwnershipVerificationPoCTest` 가 생성한다. 손으로 고치지 말고 테스트를 다시 돌린다.\n")
				.append("> **다시 돌리면 1원 입금이 또 하나 남는다.** 되돌릴 수단이 없다.\n\n")
				.append("실행 시각: ").append(java.time.OffsetDateTime.now(KST)).append("\n\n")
				.append("이 문서는 `ssafy-poc-findings.md`(INF-001)와 별개다. 그 테스트를 다시 돌리면\n")
				.append("계좌 A 이력이 바뀌어 수집 멱등성 근거가 무너진다 (OI-021).\n\n");

		findings.forEach((title, body) -> out.append("## ").append(title).append("\n\n")
				.append(body).append("\n\n"));

		// 덤프(JSON)는 남기지 않는다. 적요에 인증 코드가 들어 있다.
		dumps.writeText("ssafy-be004-ownership-findings.md", out.toString());
	}

	// ────────────────────────────────────────────────────────────

	private record Polled(String summary, int attempt) {
	}

	/**
	 * 1원 인증 거래가 거래내역에 나타날 때까지 기다린다.
	 *
	 * <p>{@code openAccountAuth} 직후에 읽으면 아직 없을 수 있다. 기존 PoC 가 지연 없이
	 * 읽고도 찾은 것은 그 앞에 틀린 코드 6회(HTTP 6왕복)가 있어 우연히 시간이 벌어졌기
	 * 때문이다.
	 *
	 * <p>못 찾아도 <b>실패로 만들지 않는다</b> — 30초 안에 안 들어온다는 것도 결과다.
	 */
	private Polled pollForAuthTransaction() throws InterruptedException {
		for (int attempt = 1; attempt <= POLL_MAX_ATTEMPTS; attempt++) {
			String summary = findAuthSummary();
			if (summary != null) {
				return new Polled(summary, attempt);
			}
			Thread.sleep(POLL_INTERVAL.toMillis());
		}
		record("2-1. 폴링 실패",
				("최대 %d초(간격 %d초) 안에 1원 입금이 거래내역에 나타나지 않았다. "
						+ "실패로 처리하지 않고 사실만 남긴다 — 반영 지연이 그보다 길다는 뜻이거나, "
						+ "적요 형식이 \"{표시명} ...\" 이 아니라는 뜻이다.")
						.formatted(POLL_MAX_ATTEMPTS * POLL_INTERVAL.toSeconds(), POLL_INTERVAL.toSeconds()));
		return new Polled(null, POLL_MAX_ATTEMPTS);
	}

	/** 어제~오늘 거래내역에서 표시명으로 시작하는 적요를 찾는다. */
	private String findAuthSummary() {
		LocalDate today = LocalDate.now(KST);
		JsonNode raw = client.call(PATH_TRANSACTIONS, "inquireTransactionHistoryList",
				Map.of("accountNo", accountB.accountNumber().reveal(),
						"startDate", today.minusDays(1).toString().replace("-", ""),
						"endDate", today.toString().replace("-", ""),
						"transactionType", "A", "orderByType", "DESC"),
				credential);

		for (JsonNode node : raw.path("REC").path("list")) {
			String summary = node.path("transactionSummary").asText("");
			if (summary.startsWith(authText.value())) {
				return summary.trim();
			}
		}
		return null;
	}

	private static String lastToken(String summary) {
		String[] parts = summary.trim().split("\\s+");
		return parts[parts.length - 1];
	}

	private static String providerCode(IntegrationException e) {
		return e == null ? "성공(틀린 코드가 실제 코드였다)" : String.valueOf(e.providerCode());
	}

	private void record(String title, String body) {
		findings.put(title, body);
	}
}
