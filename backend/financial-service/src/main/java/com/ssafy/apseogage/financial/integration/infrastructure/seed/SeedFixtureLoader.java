package com.ssafy.apseogage.financial.integration.infrastructure.seed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Seed 픽스처를 읽고 <b>해시를 검증한다</b> (FR-DATA-022, NFR-004).
 *
 * <p>읽는 곳은 두 가지다. 기본은 classpath({@code seed/{version}/}) 이고,
 * {@code apseogage.integration.seed-directory} 로 디렉터리를 지정하면 그쪽을 읽는다.
 * <b>어느 쪽이든 manifest 의 SHA-256 검증을 통과해야 한다</b> — 한 파일이라도 어긋나면
 * 부분 적재 없이 전부 거부한다. 골든 정답과 짝이 맞지 않는 입력으로 계산하면
 * 틀린 결과가 "검증된 결과" 로 보이기 때문이다.
 *
 * <p>Spring 에 의존하지 않는다. 컨테이너 없이 테스트에서 바로 부를 수 있어야 한다.
 */
public final class SeedFixtureLoader {

	/** 이 코드가 읽을 수 있는 입력 Schema 버전. 다르면 적재를 거부한다. */
	public static final int SUPPORTED_INPUT_SCHEMA_VERSION = 1;

	/** classpath 상의 픽스처 루트. 빌드가 {@code infra/seed/} 를 여기로 복사한다. */
	public static final String CLASSPATH_ROOT = "seed";

	public static final String DEFAULT_SEED_VERSION = "1.0.0";

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private SeedFixtureLoader() {
	}

	public static SeedFixture fromClasspath() {
		return fromClasspath(DEFAULT_SEED_VERSION);
	}

	public static SeedFixture fromClasspath(String seedVersion) {
		return load(new ClasspathSource(CLASSPATH_ROOT + "/" + seedVersion), seedVersion);
	}

	/** {@code directory} 는 {@code manifest.json} 을 직접 담고 있는 버전 디렉터리다. */
	public static SeedFixture fromDirectory(Path directory, String seedVersion) {
		return load(new DirectorySource(directory), seedVersion);
	}

	// ────────────────────────────────────────────────────────────

	private static SeedFixture load(Source source, String expectedVersion) {
		JsonNode manifest = readJson(source, "manifest.json");

		String seedVersion = manifest.path("seedVersion").asText();
		if (!expectedVersion.equals(seedVersion)) {
			throw new IllegalStateException(
					"Seed 버전이 다르다: 기대 " + expectedVersion + ", manifest " + seedVersion);
		}
		int schemaVersion = manifest.path("inputSchemaVersion").asInt(-1);
		if (schemaVersion != 1 && schemaVersion != 2) {
			throw new IllegalStateException(
					"지원하지 않는 inputSchemaVersion 이다: " + schemaVersion
							+ " (지원 버전: 1, 2)");
		}

		verifyHashes(source, manifest);

		JsonNode calendar = readJson(source, "calendar.json");
		JsonNode accounts = readJson(source, "raw/accounts.json");
		JsonNode pos = readJson(source, "raw/pos-sales.json");
		JsonNode settlements = readJson(source, "raw/settlements.json");
		JsonNode transactions = readJson(source, "raw/bank-transactions.json");
		JsonNode planned = readJson(source, "raw/planned-expenses.json");

		return new SeedFixture(
				seedVersion,
				schemaVersion,
				manifest.path("storeCode").asText(),
				date(manifest.path("period").path("start")),
				date(manifest.path("period").path("end")),
				manifest.path("baseMonth").asText(),
				readCalendar(calendar),
				readCashAccounts(accounts),
				readLoanAccounts(accounts),
				readPosRows(pos),
				readSettlements(settlements),
				readTransactions(transactions),
				readPlannedExpenses(planned),
				schemaVersion == 2 ? readHeldCards(source) : new SeedHeldCardData(
						sha256(source.read("manifest.json")), List.of(), List.of(), List.of()),
				readBusinessEvidence(source,manifest));
	}

	private static SeedBusinessEvidence readBusinessEvidence(Source source,JsonNode manifest) {
		boolean present=false;
		for(var entry:manifest.path("files"))if("raw/business-evidence.json".equals(entry.path("path").asText())) {
			if(!"INPUT".equals(entry.path("scope").asText()))throw new IllegalStateException("Business evidence must be hashed INPUT");
			present=true;
		}
		if(!present)return null;
		var evidence=readJson(source,"raw/business-evidence.json");
		if(!"SOURCE_DOCUMENTED".equals(evidence.path("basis").asText())
			|| !"TEST_FIXTURE".equals(evidence.path("provenance").asText())
			|| !manifest.path("storeCode").asText().equals(evidence.path("storeCode").asText())
			|| !manifest.path("period").equals(evidence.path("observationPeriod"))
			|| !manifest.path("period").path("end").asText().equals(evidence.path("observationCutoff").asText()))
			throw new IllegalStateException("Business evidence source/period mismatch");
		for(var field:List.of("approvedByUserId","confirmedAt","userConfirmed","estimatedBaseline","readiness"))
			if(evidence.findValue(field)!=null)throw new IllegalStateException("Source evidence cannot contain approval or calculation output");
		if(!evidence.path("accountScope").isObject() || !evidence.path("taxNotices").isArray()
			|| !evidence.path("cardBillingRules").isArray() || !evidence.path("settlementRules").isArray()
			|| !evidence.path("futureLoanSchedule").path("installments").isArray())throw new IllegalStateException("Source evidence is incomplete");
		// Retain raw source linkage for later comparison with actually imported records.
		// This is a declaration, not proof of collection; consumers must match scoped DB rows.
		// No account number, credential, or GOLDEN result is copied into the document.
		var ledger=((com.fasterxml.jackson.databind.node.ObjectNode)evidence).putObject("sourceLedger");
		var accounts=ledger.putArray("accounts");
		for(var account:readJson(source,"raw/accounts.json").path("cashAccounts")) {
			var safe=accounts.addObject();
			for(String field:List.of("externalAccountId","bankCode","currency"))safe.set(field,account.path(field));
		}
		ledger.set("pos",readJson(source,"raw/pos-sales.json").path("rows"));
		ledger.set("bank",readJson(source,"raw/bank-transactions.json").path("transactions"));
		ledger.set("cardTransactions",readJson(source,"raw/held-card-transactions.json").path("transactions"));
		ledger.set("cardBills",readJson(source,"raw/held-card-bills.json").path("bills"));
		ledger.set("settlements",readJson(source,"raw/settlements.json").path("rows"));
		ledger.set("plannedExpenses",readJson(source,"raw/planned-expenses.json").path("rows"));
		return new SeedBusinessEvidence(sha256(source.read("manifest.json")),evidence.toString());
	}

	/**
	 * 런타임 입력({@code scope=INPUT})의 해시를 검증한다 (FR-DATA-022, NFR-004).
	 *
	 * <p>manifest 는 자기 자신을 해시하지 않는다 — 자기 참조라 계산할 수 없다.
	 *
	 * <p>기대 결과({@code scope=GOLDEN})는 검증하지 않는다. 서비스가 읽지 않을뿐더러,
	 * 검증 대상에 넣으면 <b>골든 정답을 고칠 때마다 이 서비스를 재배포해야 한다.</b>
	 * 골든 대조는 테스트가 한다.
	 *
	 * <p>해시 목록만 보면 "manifest 에 적힌 것" 만 검사하므로, 항목을 지운 manifest 는
	 * 검증 없이 통과한다. 그래서 {@code requiredInputs} 가 전부 있는지 먼저 본다.
	 */
	private static void verifyHashes(Source source, JsonNode manifest) {
		Map<String, String> inputs = new LinkedHashMap<>();
		for (JsonNode entry : manifest.path("files")) {
			String scope = entry.path("scope").asText("INPUT");
			if ("INPUT".equals(scope)) {
				inputs.put(entry.path("path").asText(), entry.path("sha256").asText());
			}
		}

		List<String> missing = new ArrayList<>();
		// Require the files that the runtime actually consumes, not only self-declared requirements.
		List<String> requiredPaths = new ArrayList<>(List.of("calendar.json", "raw/accounts.json",
				"raw/pos-sales.json", "raw/settlements.json", "raw/bank-transactions.json", "raw/planned-expenses.json"));
		if (manifest.path("inputSchemaVersion").asInt() == 2) {
			requiredPaths.addAll(List.of("raw/held-cards.json", "raw/held-card-transactions.json", "raw/held-card-bills.json"));
		}
		if("2.1.0".equals(manifest.path("seedVersion").asText()))requiredPaths.add("raw/business-evidence.json");
		for (String path : requiredPaths) {
			if (!inputs.containsKey(path)) missing.add(path);
		}
		for (JsonNode required : manifest.path("requiredInputs")) {
			if (!inputs.containsKey(required.asText())) {
				missing.add(required.asText());
			}
		}
		if (manifest.path("requiredInputs").isEmpty()) {
			throw new IllegalStateException("manifest 에 requiredInputs 가 없다 — 무엇을 검증해야 하는지 알 수 없다");
		}
		if (!missing.isEmpty()) {
			throw new IllegalStateException(
					"manifest 의 files 에 필수 입력이 빠졌다. 검증되지 않은 파일을 적재하지 않는다: " + missing);
		}

		List<String> mismatched = new ArrayList<>();
		inputs.forEach((path, expected) -> {
			if (!expected.equals(sha256(source.read(path)))) {
				mismatched.add(path);
			}
		});
		if (!mismatched.isEmpty()) {
			throw new IllegalStateException(
					"Seed 파일 해시가 manifest 와 다르다. 부분 적재 없이 전부 거부한다: " + mismatched);
		}
	}

	private static SeedFixture.Calendar readCalendar(JsonNode node) {
		Map<String, String> closed = new LinkedHashMap<>();
		for (JsonNode entry : node.path("closedDates")) {
			closed.put(entry.path("date").asText(), entry.path("reason").asText());
		}
		return new SeedFixture.Calendar(
				node.path("timeZone").asText(), node.path("weeklyClosedDay").asText(), closed);
	}

	private static List<SeedFixture.CashAccount> readCashAccounts(JsonNode node) {
		List<SeedFixture.CashAccount> rows = new ArrayList<>();
		for (JsonNode a : node.path("cashAccounts")) {
			rows.add(new SeedFixture.CashAccount(
					a.path("externalAccountId").asText(),
					SecretText.of(a.path("accountNumber").asText()),
					a.path("bankCode").asText(),
					a.path("bankName").asText(),
					a.path("accountType").asText(),
					a.path("label").asText(),
					a.path("openingBalance").asLong(),
					date(a.path("openedAt")),
					a.path("currency").asText()));
		}
		return rows;
	}

	private static List<SeedFixture.LoanAccount> readLoanAccounts(JsonNode node) {
		List<SeedFixture.LoanAccount> rows = new ArrayList<>();
		for (JsonNode a : node.path("loanAccounts")) {
			rows.add(new SeedFixture.LoanAccount(
					a.path("externalLoanId").asText(),
					a.path("productName").asText(),
					a.path("openingOutstanding").asLong(),
					new BigDecimal(a.path("interestRate").asText()),
					date(a.path("maturityAt")),
					a.path("repaymentDay").asInt(),
					a.path("repaymentAmount").asLong(),
					a.path("repaymentType").asText(),
					a.hasNonNull("nextRepaymentAt") ? date(a.path("nextRepaymentAt")) : null));
		}
		return rows;
	}

	private static List<SeedFixture.PosRow> readPosRows(JsonNode node) {
		List<SeedFixture.PosRow> rows = new ArrayList<>();
		for (JsonNode r : node.path("rows")) {
			rows.add(new SeedFixture.PosRow(
					r.path("sourceRecordId").asText(),
					date(r.path("salesDate")),
					r.path("paymentMethod").asText(),
					r.path("grossSalesAmount").asLong(),
					r.path("cancelAmount").asLong(),
					r.path("refundAmount").asLong(),
					r.path("netSalesAmount").asLong(),
					r.path("orderCount").asInt(),
					r.path("businessDay").asBoolean()));
		}
		return rows;
	}

	private static List<SeedFixture.Settlement> readSettlements(JsonNode node) {
		List<SeedFixture.Settlement> rows = new ArrayList<>();
		for (JsonNode r : node.path("rows")) {
			Map<String, Long> breakdown = new LinkedHashMap<>();
			JsonNode raw = r.path("deductionBreakdown");
			raw.fieldNames().forEachRemaining(name -> breakdown.put(name, raw.path(name).asLong()));
			rows.add(new SeedFixture.Settlement(
					r.path("sourceRecordId").asText(),
					r.path("paymentChannel").asText(),
					date(r.path("salesPeriodStart")),
					date(r.path("salesPeriodEnd")),
					r.path("grossAmount").asLong(),
					r.path("deductionAmount").asLong(),
					r.path("expectedNetAmount").asLong(),
					date(r.path("expectedSettlementDate")),
					breakdown,
					r.path("delayed").asBoolean(),
					r.path("delayDays").asInt()));
		}
		return rows;
	}

	private static List<SeedFixture.BankTransaction> readTransactions(JsonNode node) {
		List<SeedFixture.BankTransaction> rows = new ArrayList<>();
		for (JsonNode t : node.path("transactions")) {
			JsonNode counterparty = t.path("counterpartyName");
			rows.add(new SeedFixture.BankTransaction(
					t.path("sourceRecordId").asText(),
					t.path("externalAccountId").asText(),
					date(t.path("occurredDate")),
					t.path("direction").asText(),
					t.path("amount").asLong(),
					t.path("balanceAfter").asLong(),
					t.path("description").asText(),
					t.path("category").asText(),
					counterparty.isNull() || counterparty.isMissingNode() ? null : counterparty.asText()));
		}
		return rows;
	}

	private static List<SeedFixture.PlannedExpense> readPlannedExpenses(JsonNode node) {
		List<SeedFixture.PlannedExpense> rows = new ArrayList<>();
		for (JsonNode r : node.path("rows")) {
			rows.add(new SeedFixture.PlannedExpense(
					r.path("sourceRecordId").asText(),
					date(r.path("dueDate")),
					r.path("amount").asLong(),
					r.path("title").asText(),
					r.path("category").asText(),
					r.path("status").asText()));
		}
		return rows;
	}

	private static LocalDate date(JsonNode node) {
		return LocalDate.parse(node.asText());
	}

	private static SeedHeldCardData readHeldCards(Source source) {
		List<SeedHeldCardData.Card> cards = new ArrayList<>();
		for (JsonNode r : readJson(source, "raw/held-cards.json").path("cards")) {
			cards.add(new SeedHeldCardData.Card(r.path("cardRef").asText(), r.path("issuerCode").asText(),
					r.path("issuerName").asText(), r.path("name").asText(), r.path("numberMasked").asText(),
					r.path("productId").asText(), r.path("withdrawalAccountRef").asText(), r.path("withdrawalWeekday").asInt()));
		}
		List<SeedHeldCardData.Transaction> transactions = new ArrayList<>();
		for (JsonNode r : readJson(source, "raw/held-card-transactions.json").path("transactions")) {
			transactions.add(new SeedHeldCardData.Transaction(r.path("cardRef").asText(),
					new HeldCardPort.Transaction(r.path("providerTransactionId").asText(), r.path("categoryId").asText(),
						r.path("categoryName").asText(), r.path("merchantId").asText(), r.path("merchantName").asText(),
						date(r.path("date")), LocalTime.parse(r.path("time").asText()), r.path("amount").asLong(),
						r.path("status").asText(), r.path("billed").asBoolean(), r.path("paymentStatus").asText())));
		}
		List<SeedHeldCardData.Bill> bills = new ArrayList<>();
		for (JsonNode r : readJson(source, "raw/held-card-bills.json").path("bills")) {
			bills.add(new SeedHeldCardData.Bill(r.path("cardRef").asText(), YearMonth.parse(r.path("month").asText()),
					r.path("week").asInt(), date(r.path("billingDate")), r.path("totalAmount").asLong(), r.path("status").asText(),
					r.path("paymentDate").isNull() ? null : date(r.path("paymentDate")),
					r.path("paymentTime").isNull() ? null : LocalTime.parse(r.path("paymentTime").asText())));
		}
        var coverage = readJson(source, "raw/held-cards.json");
        LocalDate from = coverage.hasNonNull("periodStart") ? date(coverage.path("periodStart")) : null;
        LocalDate to = coverage.hasNonNull("periodEnd") ? date(coverage.path("periodEnd")) : null;
        return new SeedHeldCardData(sha256(source.read("manifest.json")), cards, transactions, bills, from, to);
	}

	private static JsonNode readJson(Source source, String path) {
		try {
			return MAPPER.readTree(source.read(path));
		} catch (IOException e) {
			throw new UncheckedIOException("Seed 파일을 읽지 못했다: " + path, e);
		}
	}

	private static String sha256(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 을 쓸 수 없다", e);
		}
	}

	// ────────────────────────────────────────────────────────────

	private interface Source {
		byte[] read(String relativePath);
	}

	private record ClasspathSource(String root) implements Source {

		@Override
		public byte[] read(String relativePath) {
			String location = root + "/" + relativePath;
			try (InputStream in = SeedFixtureLoader.class.getClassLoader().getResourceAsStream(location)) {
				if (in == null) {
					throw new IllegalStateException(
							"classpath 에 Seed 파일이 없다: " + location
									+ " — 빌드가 infra/seed 를 복사했는지 확인한다");
				}
				return in.readAllBytes();
			} catch (IOException e) {
				throw new UncheckedIOException("Seed 파일을 읽지 못했다: " + location, e);
			}
		}
	}

	private record DirectorySource(Path root) implements Source {

		@Override
		public byte[] read(String relativePath) {
			Path file = root.resolve(relativePath);
			try {
				return Files.readAllBytes(file);
			} catch (IOException e) {
				throw new UncheckedIOException("Seed 파일을 읽지 못했다: " + file, e);
			}
		}
	}
}
