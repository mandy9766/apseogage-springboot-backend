package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import tools.jackson.databind.JsonNode;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.AccountType;
import com.ssafy.apseogage.financial.integration.domain.CollectionWindow;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.MaskingRules;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedLoanAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerification;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerificationResult;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.integration.domain.Won;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SSAFY 교육용 금융망 API → 정규화 DTO (real Adapter).
 *
 * <p>매핑 근거는 {@code docs/integration/field-mapping.md} §2·§3·§5 이고,
 * 제공 필드 근거는 {@code docs/integration/capability-matrix.md} §2.3 이다.
 *
 * <p>이 클래스는 <b>정규화까지만</b> 한다. DB 적재는 BE-004·BE-005 가 한다.
 *
 * <p>자금을 움직이는 API(이체·입금·출금)는 여기에 없다 (FR-DATA-017).
 * 테스트 거래 생성은 PoC 테스트 코드에만 있고 운영 경로에 노출하지 않는다.
 */
public class SsafyFinancialAccountAdapter implements FinancialAccountPort {

	private static final Logger log = LoggerFactory.getLogger(SsafyFinancialAccountAdapter.class);

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.ofPattern("yyyyMMdd");
	private static final DateTimeFormatter HHMMSS = DateTimeFormatter.ofPattern("HHmmss");

	private static final String PATH_ACCOUNT_LIST = "/edu/demandDeposit/inquireDemandDepositAccountList";
	private static final String PATH_TRANSACTIONS = "/edu/demandDeposit/inquireTransactionHistoryList";
	private static final String PATH_LOAN_LIST = "/edu/loan/inquireLoanAccountList";
	private static final String PATH_LOAN_REPAYMENTS = "/edu/loan/inquireRepaymentRecords";
	private static final String PATH_MINUS_LIST = "/edu/loan/inquireMinusAccountList";
	private static final String PATH_OPEN_AUTH = "/edu/accountAuth/openAccountAuth";
	private static final String PATH_CHECK_AUTH = "/edu/accountAuth/checkAuthCode";

	/** 계좌 목록의 상품구분코드 (§2.4.4). 1 수시입출금 / 2 정기예금 / 3 정기적금 / 4 대출. */
	private static final String TYPE_CHECKING = "1";

	private final SsafyFinanceClient client;
	private final AccountTokens accountTokens;

	public SsafyFinancialAccountAdapter(SsafyFinanceClient client, AccountTokens accountTokens) {
		this.client = client;
		this.accountTokens = accountTokens;
	}

	@Override
	public ProviderCode provider() {
		return ProviderCode.SSAFY_FINANCE;
	}

	@Override
	public boolean real() {
		return true;
	}

	// ────────────────────────────────────────────────────────────
	// 계좌 (CASH)

	@Override
	public List<NormalizedAccount> fetchAccounts(Long businessId, ProviderCredential credential) {
		requireBusinessId(businessId);
		JsonNode root = client.call(PATH_ACCOUNT_LIST, "inquireDemandDepositAccountList", null, credential);

		List<NormalizedAccount> accounts = new ArrayList<>();
		for (JsonNode node : recArray(root)) {
			// 수시입출금만 현금성 계좌다. 대출(4)은 loan_account 로 따로 간다 (FR-DATA-020).
			// 정기예금(2)·정기적금(3)은 MVP 수집 범위 밖이다 (open-issues OI-009).
			if (!TYPE_CHECKING.equals(text(node, "accountTypeCode"))) {
				continue;
			}
			accounts.add(toAccount(businessId, node));
		}
		return accounts;
	}

	private NormalizedAccount toAccount(Long businessId, JsonNode node) {
		SecretText accountNo = SecretText.of(text(node, "accountNo"));
		AccountRef ref = accountRef(accountNo);
		return new NormalizedAccount(
				businessId,
				ProviderCode.SSAFY_FINANCE,
				ref,
				text(node, "bankCode"),
				text(node, "bankName"),
				AccountType.CHECKING,
				longOf(node, "accountBalance"),
				date(text(node, "accountCreatedDate")),
				date(text(node, "lastTransactionDate")),
				text(node, "currency"));
	}

	/** 계좌번호 원문은 저장하지 않는다. 토큰과 마스킹 값만 밖으로 내보낸다 (NFR-006). */
	public AccountRef accountRef(SecretText accountNumber) {
		return new AccountRef(
				accountTokens.tokenOf(ProviderCode.SSAFY_FINANCE, accountNumber),
				MaskingRules.accountNumber(accountNumber.reveal()),
				accountNumber);
	}

	// ────────────────────────────────────────────────────────────
	// 거래

	@Override
	public TransactionSlice fetchTransactions(Long businessId, ProviderCredential credential, AccountRef account,
			LocalDate from, LocalDate to) {
		requireBusinessId(businessId);
		Objects.requireNonNull(account, "account");

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("accountNo", account.accountNumber().reveal());
		body.put("startDate", from.format(YYYYMMDD));
		body.put("endDate", to.format(YYYYMMDD));
		body.put("transactionType", "A");
		// 오름차순으로 고정한다. 잔액 누적 검증(PoC 5번)이 시간 순서를 전제한다.
		body.put("orderByType", "ASC");

		JsonNode root = client.call(PATH_TRANSACTIONS, "inquireTransactionHistoryList", body, credential);
		JsonNode rec = root.path("REC");
		JsonNode list = rec.path("list");

		// 명세상 list 는 필수가 아니다(N) — 없으면 거래가 없는 것이다.
		// 그러나 있는데 배열이 아니면 응답 계약 위반이라 빈 목록으로 삼키지 않는다.
		if (!list.isMissingNode() && !list.isNull() && !list.isArray()) {
			throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"REC.list 가 배열이 아니다 — 응답 계약 위반이다. nodeType=" + list.getNodeType());
		}

		List<NormalizedTransaction> transactions = new ArrayList<>();
		LocalDate actualFrom = null;
		LocalDate actualTo = null;

		if (list.isArray()) {
			for (JsonNode node : list) {
				NormalizedTransaction tx = toTransaction(businessId, account, node);
				transactions.add(tx);
				LocalDate day = tx.occurredAt().atZoneSameInstant(KST).toLocalDate();
				if (actualFrom == null || day.isBefore(actualFrom)) {
					actualFrom = day;
				}
				if (actualTo == null || day.isAfter(actualTo)) {
					actualTo = day;
				}
			}
		}

		CollectionWindow window = new CollectionWindow(from, to, actualFrom, actualTo, transactions.size());

		// totalCount 와 실제 목록 길이가 다르면 잘려서 왔다는 뜻일 수 있다 —
		// 페이징 파라미터가 없는 API 다 (capability-matrix §2.4).
		// 그 사실을 로그가 아니라 반환값에 담는다. 로그는 호출자가 읽지 않는다.
		Integer declared = declaredCount(rec);
		if (declared == null || declared == transactions.size()) {
			return TransactionSlice.complete(transactions, window);
		}
		log.warn("SSAFY 거래내역 totalCount({}) 와 목록 길이({}) 가 다르다 — 불완전한 슬라이스로 반환한다",
				declared, transactions.size());
		return TransactionSlice.partial(transactions, window, declared);
	}

	/**
	 * {@code REC.totalCount} 를 읽는다. 명세상 필수가 아니라 없을 수 있다(N).
	 *
	 * @return 선언 건수. 필드가 없으면 {@code null} — 비교할 대상이 없다는 뜻이다
	 * @throws IntegrationException 값이 있는데 정수가 아닐 때. 조용히 0 으로 읽지 않는다
	 */
	private static Integer declaredCount(JsonNode rec) {
		String raw = text(rec, "totalCount");
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return Integer.valueOf(raw.trim());
		}
		catch (NumberFormatException e) {
			throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"REC.totalCount 가 정수가 아니다 — 응답 계약 위반이다");
		}
	}

	private NormalizedTransaction toTransaction(Long businessId, AccountRef account, JsonNode node) {
		String uniqueNo = text(node, "transactionUniqueNo");
		OffsetDateTime occurredAt = dateTime(text(node, "transactionDate"), text(node, "transactionTime"));

		// 코드(1/2)로 판정한다. transactionTypeName 은 "입금"/"출금"/"입금(이체)"/"출금(이체)"
		// 4종이라 문자열 파싱이 깨지기 쉽다 (field-mapping §3.2).
		String typeCode = text(node, "transactionType");
		Direction direction = switch (typeCode) {
			case "1" -> Direction.IN;
			case "2" -> Direction.OUT;
			default -> throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"알 수 없는 transactionType: " + typeCode);
		};

		Map<String, Object> metadata = new LinkedHashMap<>();
		Long balanceAfter = optionalLong(node, "transactionAfterBalance");
		if (balanceAfter != null) {
			metadata.put("balanceAfter", balanceAfter);
		}
		String typeName = text(node, "transactionTypeName");
		if (typeName != null) {
			metadata.put("providerTypeName", typeName);
		}
		String counterAccount = text(node, "transactionAccountNo");
		if (counterAccount != null && !counterAccount.isBlank()) {
			// 상대 계좌번호도 계좌번호다. 원문을 넣지 않는다 (NFR-006).
			metadata.put("counterpartyAccountMasked", MaskingRules.accountNumber(counterAccount));
		}
		String memo = text(node, "transactionMemo");
		if (memo != null && !memo.isBlank()) {
			metadata.put("memo", memo);
		}

		return new NormalizedTransaction(
				businessId,
				ProviderCode.SSAFY_FINANCE,
				account.externalAccountId(),
				externalRecordId(account, uniqueNo),
				occurredAt,
				direction,
				Math.abs(longValue(node, "transactionBalance")),
				balanceAfter,
				text(node, "transactionSummary"),
				// 상대방 이름을 요약 문자열에서 추측하지 않는다. 못 뽑으면 null 이다 (FR-DATA-006).
				null,
				metadata);
	}

	/**
	 * {@code source_record.external_record_id} 구성 (field-mapping §1.1).
	 *
	 * <p>DB 제약이 {@code UNIQUE(data_source_id, external_record_id)} 인데 하나의
	 * DataSource 아래 계좌가 여러 개 붙을 수 있다. {@code transactionUniqueNo} 의 채번 범위가
	 * 전역인지 계좌 단위인지 확정되기 전까지 <b>계좌 토큰을 앞에 붙인다.</b>
	 *
	 * <p>전역인데 붙이면 유일성이 더 강해질 뿐이지만, 계좌 단위인데 안 붙이면 다른 계좌의
	 * 거래가 서로를 덮는다. 손해가 비대칭이라 안전한 쪽을 기본값으로 둔다.
	 */
	static String externalRecordId(AccountRef account, String transactionUniqueNo) {
		return account.externalAccountId() + ':' + transactionUniqueNo;
	}

	// ────────────────────────────────────────────────────────────
	// 부채 (DEBT) — 대출 + 마이너스통장

	@Override
	public List<NormalizedLoanAccount> fetchLoanAccounts(Long businessId, ProviderCredential credential) {
		requireBusinessId(businessId);
		List<NormalizedLoanAccount> loans = new ArrayList<>();

		JsonNode loanRoot = client.call(PATH_LOAN_LIST, "inquireLoanAccountList", null, credential);
		for (JsonNode node : recArray(loanRoot)) {
			loans.add(toLoan(businessId, credential, node));
		}

		// 마이너스통장은 별도 API 군이다 (§2.17). 잔액이 있는 현금 계좌처럼 보이지만
		// 한도 대출이므로 DEBT 로 적재한다 (FR-DATA-020).
		JsonNode minusRoot = client.call(PATH_MINUS_LIST, "inquireMinusAccountList", null, credential);
		for (JsonNode node : minusRoot.path("REC").path("accounts")) {
			loans.add(toMinusAccount(businessId, node));
		}

		return loans;
	}

	private NormalizedLoanAccount toLoan(Long businessId, ProviderCredential credential, JsonNode node) {
		SecretText loanAccountNo = SecretText.of(text(node, "accountNo"));
		String externalLoanId = accountTokens.tokenOf(ProviderCode.SSAFY_FINANCE, loanAccountNo);

		long outstanding = longOf(node, "loanBalance");
		Integer repaymentDay = null;
		Long repaymentAmount = null;

		// 상환 내역은 별도 호출이다 (§2.7.9). 여기서 remainingLoanBalance(Double)를 받는다.
		JsonNode records = client.call(PATH_LOAN_REPAYMENTS, "inquireRepaymentRecords",
				Map.of("accountNo", loanAccountNo.reveal()), credential).path("REC");
		if (records.hasNonNull("remainingLoanBalance")) {
			outstanding = Won.fromDouble(records.get("remainingLoanBalance").asDouble(),
					() -> log.warn("대출 잔액에 소수부가 있다 — HALF_UP 으로 원 단위 변환한다 (field-mapping §5.3)"));
		}
		JsonNode last = lastRepayment(records.path("repaymentRecords"));
		if (last != null) {
			repaymentAmount = optionalLong(last, "paymentBalance");
			LocalDate attempted = date(text(last, "repaymentAttemptDate"));
			repaymentDay = attempted == null ? null : attempted.getDayOfMonth();
		}

		return new NormalizedLoanAccount(
				businessId,
				ProviderCode.SSAFY_FINANCE,
				externalLoanId,
				text(node, "accountName"),
				outstanding,
				rate(node, "interestRate"),
				date(text(node, "maturityDate")),
				repaymentDay,
				repaymentAmount,
				// 상환일 규칙(개설일 다음날부터 매일 08:30 자동상환, §2.7.9)은 BE-006 이 계산한다.
				null,
				null);
	}

	private NormalizedLoanAccount toMinusAccount(Long businessId, JsonNode node) {
		SecretText loanAccountNo = SecretText.of(text(node, "loanAccountNo"));
		LocalDate nextInterest = date(text(node, "nextInterestDate"));
		String interestDay = text(node, "interestPaymentDay");

		return new NormalizedLoanAccount(
				businessId,
				ProviderCode.SSAFY_FINANCE,
				accountTokens.tokenOf(ProviderCode.SSAFY_FINANCE, loanAccountNo),
				text(node, "productName"),
				// 한도(creditLimit)가 아니라 사용액이 부채다 (field-mapping §5.2).
				// §2.17 응답은 금액이 전부 String 이다.
				Won.fromText(text(node, "usedAmount")),
				rate(node, "interestRate"),
				date(text(node, "maturityDate")),
				interestDay == null || interestDay.isBlank() ? null : Integer.valueOf(interestDay),
				null,
				nextInterest,
				text(node, "repaymentType"));
	}

	private JsonNode lastRepayment(JsonNode records) {
		if (!records.isArray() || records.isEmpty()) {
			return null;
		}
		return records.get(records.size() - 1);
	}

	// ────────────────────────────────────────────────────────────
	// 1원 인증 (FR-DATA-024)

	@Override
	public OwnershipVerification startOwnershipVerification(Long businessId, ProviderCredential credential,
			AccountRef account, String authText) {
		requireBusinessId(businessId);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("accountNo", account.accountNumber().reveal());
		body.put("authText", authText);

		JsonNode rec = client.call(PATH_OPEN_AUTH, "openAccountAuth", body, credential).path("REC");
		return new OwnershipVerification(text(rec, "transactionUniqueNo"), account.accountNumberMasked(), authText);
	}

	@Override
	public OwnershipVerificationResult confirmOwnershipVerification(Long businessId, ProviderCredential credential,
			AccountRef account, String authText, String authCode) {
		requireBusinessId(businessId);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("accountNo", account.accountNumber().reveal());
		body.put("authText", authText);
		body.put("authCode", authCode);

		// 만료(A1087)·불일치(A1088/A1090)·기록없음(A1086)은 client 가 IntegrationException 으로
		// 구분해 던진다. 여기서 boolean 하나로 뭉개면 화면이 안내 문구를 고를 수 없다.
		JsonNode rec = client.call(PATH_CHECK_AUTH, "checkAuthCode", body, credential).path("REC");
		return new OwnershipVerificationResult(
				"SUCCESS".equals(text(rec, "status")),
				text(rec, "transactionUniqueNo"),
				account.accountNumberMasked());
	}

	// ────────────────────────────────────────────────────────────
	// JSON 도우미
	//
	// 명세의 TYPE 이 Long 이어도 실제 응답이 문자열로 오는 필드가 있다 (§2.4.12 예시의
	// transactionBalance). asLong() 은 문자열 노드에 0 을 돌려주므로 쓰지 않는다.

	private static List<JsonNode> recArray(JsonNode root) {
		JsonNode rec = root.path("REC");
		if (rec.isMissingNode() || rec.isNull()) {
			// "생성된 계좌가 없는 경우 응답 JSON에 존재하지 않음" (§2.4.4)
			return List.of();
		}
		List<JsonNode> nodes = new ArrayList<>();
		if (rec.isArray()) {
			rec.forEach(nodes::add);
		}
		else {
			nodes.add(rec);
		}
		return nodes;
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
	}

	private static long longValue(JsonNode node, String field) {
		String raw = text(node, field);
		if (raw == null || raw.isBlank()) {
			throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"필수 금액 필드가 비어 있다: " + field);
		}
		return Won.fromText(raw);
	}

	private static long longOf(JsonNode node, String field) {
		Long value = optionalLong(node, field);
		return value == null ? 0L : value;
	}

	private static Long optionalLong(JsonNode node, String field) {
		String raw = text(node, field);
		return raw == null || raw.isBlank() ? null : Won.fromText(raw);
	}

	private static BigDecimal rate(JsonNode node, String field) {
		String raw = text(node, field);
		// Double 을 그대로 BigDecimal.valueOf 에 넣지 않는다 — 문자열 경유가 이진 오차를 막는다.
		return raw == null || raw.isBlank() ? null : new BigDecimal(raw.trim());
	}

	private static LocalDate date(String yyyymmdd) {
		if (yyyymmdd == null || yyyymmdd.isBlank()) {
			return null;
		}
		return LocalDate.parse(yyyymmdd.trim(), YYYYMMDD);
	}

	private static OffsetDateTime dateTime(String yyyymmdd, String hhmmss) {
		LocalDate day = date(yyyymmdd);
		if (day == null) {
			return null;
		}
		LocalTime time = hhmmss == null || hhmmss.isBlank()
				? LocalTime.MIDNIGHT
				: LocalTime.parse(hhmmss.trim(), HHMMSS);
		return LocalDateTime.of(day, time).atZone(KST).toOffsetDateTime();
	}

	private static void requireBusinessId(Long businessId) {
		if (businessId == null) {
			throw new IllegalArgumentException("businessId 는 필수다 — 데이터 격리는 조회 시점에 강제한다");
		}
	}
}
