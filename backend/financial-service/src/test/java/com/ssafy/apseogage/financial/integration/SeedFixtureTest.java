package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedLoanAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import com.ssafy.apseogage.financial.integration.domain.NormalizedSettlementExpectation;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDataset;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixture;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 12개월 비식별 Seed 픽스처 (INF-003).
 *
 * <p>Spec: {@code docs/specs/2026-09-09-golden-seed-fixture.md}
 * <br>근거: FR-DATA-021, FR-DATA-022, FR-BT-001, NFR-001, NFR-003, NFR-006
 *
 * <h2>손검산 앵커</h2>
 * 금액 리터럴이 몇 개 박혀 있다. 기대값을 전부 JSON 에서 읽으면 생성기 규칙을 잘못 바꿔
 * 재생성했을 때 데이터와 기대값이 함께 움직여 테스트가 통과한다.
 * 리터럴의 유도는 {@code infra/seed/hand-check/1.0.0.md} 에 손으로 적혀 있다 (FR-BT-003).
 */
class SeedFixtureTest {

	private static final Long BUSINESS_ID = 7L;
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final SeedDatasets datasets = SeedDatasets.fromClasspath();
	private final SeedDataset seed = datasets.forBusiness(BUSINESS_ID);
	private final SeedFixture fixture = datasets.fixture();

	// ────────────────────────────────────────────────────────────
	// 손검산 앵커 (hand-check.md §1~§2)

	@Test
	@DisplayName("손검산 앵커 — 2026-03-06 카드 총매출 400,200원 (hand-check.md §1)")
	void anchorCardSalesOnSampleDay() {
		// 350,000 x 118(금) x 95(3월) x 102(ripple) // 1,000,000 = 400,197 -> round100
		NormalizedPosDailySales row = seed.dailySales(LocalDate.of(2026, 3, 6), LocalDate.of(2026, 3, 6))
				.stream()
				.filter(sales -> sales.paymentMethod().name().equals("CARD"))
				.findFirst()
				.orElseThrow();

		assertThat(row.grossSalesAmount()).isEqualTo(400_200L);
	}

	@Test
	@DisplayName("손검산 앵커 — 첫 달 대출 이자 114,800원 · 원금 1,035,200원 (hand-check.md §2)")
	void anchorFirstLoanRepaymentSplit() {
		// round100(28,400,000 x 485 // 120,000) = round100(114,783) = 114,800
		assertThat(amountOf("tx-loan-interest-2025-09")).isEqualTo(114_800L);
		assertThat(amountOf("tx-loan-principal-2025-09")).isEqualTo(1_035_200L);
		assertThat(114_800L + 1_035_200L).isEqualTo(1_150_000L);
	}

	private long amountOf(String sourceRecordId) {
		return fixture.bankTransactions().stream()
				.filter(tx -> tx.sourceRecordId().equals(sourceRecordId))
				.mapToLong(SeedFixture.BankTransaction::amount)
				.findFirst()
				.orElseThrow(() -> new AssertionError("원본이 없다: " + sourceRecordId));
	}

	// ────────────────────────────────────────────────────────────
	// 버전 · 해시 · 기간

	@Test
	@DisplayName("manifest 의 버전과 입력 Schema 버전을 읽는다")
	void readsVersionAndSchemaFromManifest() {
		assertThat(fixture.seedVersion()).isEqualTo("1.0.0");
		assertThat(fixture.inputSchemaVersion())
				.isEqualTo(SeedFixtureLoader.SUPPORTED_INPUT_SCHEMA_VERSION);
	}

	@Test
	@DisplayName("디렉터리에서 읽은 결과가 classpath 에서 읽은 것과 같다 — 두 경로 모두 해시 검증을 통과한다")
	void directorySourceMatchesClasspathSource(@TempDir Path tmp) throws IOException {
		copyFixtureTo(tmp);

		SeedDataset fromDirectory = new SeedDatasets(SeedFixtureLoader.fromDirectory(tmp, "1.0.0"))
				.forBusiness(BUSINESS_ID);

		assertThat(fromDirectory.transactions(seed.firstDay(), seed.lastDay()))
				.isEqualTo(seed.transactions(seed.firstDay(), seed.lastDay()));
		assertThat(fromDirectory.accounts()).isEqualTo(seed.accounts());
	}

	@Test
	@DisplayName("파일이 한 글자라도 바뀌면 부분 적재 없이 전부 거부한다")
	void rejectsTamperedFixture(@TempDir Path tmp) throws IOException {
		copyFixtureTo(tmp);
		// JSON 으로는 여전히 유효하지만 바이트가 달라진다 — 해시 검증이 아니면 지나친다.
		Path tampered = tmp.resolve("raw/planned-expenses.json");
		Files.writeString(tampered, Files.readString(tampered) + " ");

		assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(tmp, "1.0.0"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("해시")
				.hasMessageContaining("planned-expenses.json");
	}

	@Test
	@DisplayName("manifest 에서 필수 입력 항목을 지우면 거부한다 — 검증되지 않은 파일을 적재하지 않는다")
	void rejectsManifestMissingRequiredInput(@TempDir Path tmp) throws IOException {
		copyFixtureTo(tmp);
		ObjectNode manifest = (ObjectNode) MAPPER.readTree(tmp.resolve("manifest.json").toFile());
		ArrayNode kept = MAPPER.createArrayNode();
		manifest.withArray("files").forEach(entry -> {
			if (!"raw/accounts.json".equals(entry.path("path").asText())) {
				kept.add(entry);
			}
		});
		manifest.set("files", kept);
		Files.writeString(tmp.resolve("manifest.json"), manifest.toString());

		assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(tmp, "1.0.0"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("필수 입력")
				.hasMessageContaining("raw/accounts.json");
	}

	@Test
	@DisplayName("지원하지 않는 inputSchemaVersion 은 적재를 거부한다")
	void rejectsUnsupportedInputSchemaVersion(@TempDir Path tmp) throws IOException {
		copyFixtureTo(tmp);
		ObjectNode manifest = (ObjectNode) MAPPER.readTree(tmp.resolve("manifest.json").toFile());
		manifest.put("inputSchemaVersion", 99);
		Files.writeString(tmp.resolve("manifest.json"), manifest.toString());

		assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(tmp, "1.0.0"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("inputSchemaVersion");
	}

	@Test
	@DisplayName("기대한 seedVersion 과 다르면 적재를 거부한다 — seed-v1 DataSource 로 1.0.0 을 읽지 못한다")
	void rejectsSeedVersionMismatch(@TempDir Path tmp) throws IOException {
		copyFixtureTo(tmp);

		assertThatThrownBy(() -> SeedFixtureLoader.fromDirectory(tmp, "seed-v1"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("Seed 버전이 다르다");
	}

	@Test
	@DisplayName("기간이 파일에 고정돼 있다 — 실행 날짜가 바뀌어도 12개월 창이 밀리지 않는다 (NFR-001)")
	void periodIsFixedInTheFixture() {
		assertThat(fixture.periodStart()).isEqualTo(LocalDate.of(2025, 9, 1));
		assertThat(fixture.periodEnd()).isEqualTo(LocalDate.of(2026, 8, 31));
		assertThat(fixture.baseMonth()).isEqualTo("2026-09");
		assertThat(ChronoUnit.MONTHS.between(fixture.periodStart(), fixture.periodEnd().plusDays(1)))
				.isEqualTo(12);
	}

	@Test
	@DisplayName("다시 읽어도 같은 값이다 (NFR-001)")
	void deterministicAcrossLoads() {
		SeedDataset again = SeedDatasets.fromClasspath().forBusiness(BUSINESS_ID);

		assertThat(again.transactions(seed.firstDay(), seed.lastDay()))
				.isEqualTo(seed.transactions(seed.firstDay(), seed.lastDay()));
		assertThat(again.dailySales(seed.firstDay(), seed.lastDay()))
				.isEqualTo(seed.dailySales(seed.firstDay(), seed.lastDay()));
		assertThat(again.accounts()).isEqualTo(seed.accounts());
	}

	// ────────────────────────────────────────────────────────────
	// 사업장 바인딩 — Spec §Fixture 바인딩

	@Test
	@DisplayName("사업장이 달라도 금액·건수는 같다 — 골든 정답이 사업장마다 달라지면 안 된다 (FR-BT-003)")
	void contentIsIdenticalAcrossBusinesses() {
		SeedDataset other = datasets.forBusiness(8L);

		assertThat(amountsOf(other.transactions(other.firstDay(), other.lastDay())))
				.isEqualTo(amountsOf(seed.transactions(seed.firstDay(), seed.lastDay())));
		assertThat(other.dailySales(other.firstDay(), other.lastDay())
				.stream().map(NormalizedPosDailySales::netSalesAmount).toList())
				.isEqualTo(seed.dailySales(seed.firstDay(), seed.lastDay())
						.stream().map(NormalizedPosDailySales::netSalesAmount).toList());
		assertThat(other.account().currentBalance()).isEqualTo(seed.account().currentBalance());
	}

	@Test
	@DisplayName("사업장 격리는 값이 아니라 businessId 스탬프로 성립한다 (NFR-007)")
	void everyRecordCarriesItsOwnBusinessId() {
		SeedDataset other = datasets.forBusiness(8L);

		assertThat(seed.transactions(seed.firstDay(), seed.lastDay()))
				.allSatisfy(tx -> assertThat(tx.businessId()).isEqualTo(BUSINESS_ID));
		assertThat(other.transactions(other.firstDay(), other.lastDay()))
				.allSatisfy(tx -> assertThat(tx.businessId()).isEqualTo(8L));
		assertThat(seed.accounts()).allSatisfy(a -> assertThat(a.businessId()).isEqualTo(BUSINESS_ID));
		assertThat(seed.dailySales(seed.firstDay(), seed.lastDay()))
				.allSatisfy(s -> assertThat(s.businessId()).isEqualTo(BUSINESS_ID));
	}

	@Test
	@DisplayName("businessId 없이는 조회할 수 없다 — 데이터 격리는 조회 시점에 강제한다 (NFR-007)")
	void refusesQueryWithoutBusinessId() {
		assertThatThrownBy(() -> datasets.forBusiness(null))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("businessId");
	}

	// ────────────────────────────────────────────────────────────
	// 구성 — FR-BT-001 · FR-DATA-022

	@Test
	@DisplayName("현금성 계좌 2개와 부채 계좌 1개를 갖는다 (FR-BT-001)")
	void hasTwoCashAccountsAndOneLoan() {
		List<NormalizedAccount> accounts = seed.accounts();
		assertThat(accounts).hasSize(2);
		assertThat(accounts).extracting(account -> account.account().externalAccountId())
				.doesNotHaveDuplicates();

		List<NormalizedLoanAccount> loans = seed.loanAccounts();
		assertThat(loans).hasSize(1);
		assertThat(loans.get(0).outstandingBalance()).isPositive();
	}

	@Test
	@DisplayName("FR-DATA-022 가 요구하는 매출·정산·계좌 입출금·반복비·일회성·예정 지출이 모두 있다")
	void containsEverythingRequired() {
		List<NormalizedTransaction> transactions = seed.transactions(seed.firstDay(), seed.lastDay());
		Set<String> categories = transactions.stream()
				.map(tx -> String.valueOf(tx.metadata().get("seedCategory")))
				.collect(Collectors.toSet());

		assertThat(seed.dailySales(seed.firstDay(), seed.lastDay())).isNotEmpty();
		assertThat(seed.settlements(PaymentChannel.CARD)).isNotEmpty();
		assertThat(seed.settlements(PaymentChannel.DELIVERY)).isNotEmpty();
		assertThat(transactions).anyMatch(tx -> tx.direction() == Direction.IN);
		assertThat(transactions).anyMatch(tx -> tx.direction() == Direction.OUT);
		assertThat(categories).contains("임대료", "인건비", "공과금", "식자재");
		assertThat(categories).contains("설비");
		assertThat(categories).contains("대출원금", "대출이자");
		assertThat(seed.plannedExpenses()).isNotEmpty();
	}

	@Test
	@DisplayName("예정 지출은 PLANNED 상태이며 금융 Adapter 응답에 섞이지 않는다 (FR-DATA-022)")
	void plannedExpensesAreSeparateAndPlanned() {
		assertThat(seed.plannedExpenses())
				.isNotEmpty()
				.allSatisfy(expense -> {
					assertThat(expense.status()).isEqualTo("PLANNED");
					assertThat(expense.amount()).isPositive();
					assertThat(expense.dueDate()).isAfter(fixture.periodEnd());
				});

		// Adapter 가 실제로 주는 것에도 섞이지 않아야 한다. 기간 밖이라는 사실만으로는 부족하다.
		MockFinancialAccountAdapter adapter = new MockFinancialAccountAdapter(datasets);
		for (NormalizedAccount account : adapter.fetchAccounts(BUSINESS_ID, ProviderCredential.none())) {
			assertThat(adapter.fetchTransactions(BUSINESS_ID, ProviderCredential.none(),
							account.account(), seed.firstDay(), seed.lastDay()).transactions())
					.noneMatch(tx -> tx.externalRecordId().contains("planned"));
		}
	}

	// ────────────────────────────────────────────────────────────
	// 금액 규칙

	@Test
	@DisplayName("모든 금액이 원 단위 양의 정수이고 순매출 = 총매출 - 취소 - 환불 이다 (FR-NORM-003)")
	void amountsAreWholeWonAndNetIsConsistent() {
		assertThat(seed.transactions(seed.firstDay(), seed.lastDay()))
				.allSatisfy(tx -> assertThat(tx.amount()).isPositive());
		assertThat(seed.dailySales(seed.firstDay(), seed.lastDay()))
				.allSatisfy(sales -> {
					assertThat(sales.grossSalesAmount()).isNotNegative();
					assertThat(sales.cancelAmount()).isNotNegative();
					assertThat(sales.refundAmount()).isNotNegative();
					assertThat(sales.netSalesAmount()).isEqualTo(
							sales.grossSalesAmount() - sales.cancelAmount() - sales.refundAmount());
				});
	}

	@Test
	@DisplayName("정산은 총액 - 공제 = 실정산액 이고 공제 성분 합이 공제와 같다 (FR-DATA-008, FR-DATA-009)")
	void settlementAmountsAreConsistent() {
		for (PaymentChannel channel : List.of(PaymentChannel.CARD, PaymentChannel.DELIVERY)) {
			assertThat(seed.settlements(channel))
					.isNotEmpty()
					.allSatisfy(row -> {
						assertThat(row.amountsConsistent()).isTrue();
						assertThat(row.deductionBreakdown().values().stream()
								.mapToLong(Long::longValue).sum())
								.isEqualTo(row.deductionAmount());
					});
		}
	}

	@Test
	@DisplayName("배달 정산은 공제 성분을 원본 이름 그대로 보존한다 — 합계로 뭉개면 근거를 볼 수 없다")
	void keepsDeductionBreakdown() {
		NormalizedSettlementExpectation row = seed.settlements(PaymentChannel.DELIVERY).get(0);
		assertThat(row.deductionBreakdown()).containsKeys("중개이용료", "결제정산이용료", "배달비");
	}

	@Test
	@DisplayName("계좌별 거래 후 잔액 누적이 계좌 잔액과 일치하고 어느 시점에도 음수가 아니다")
	void runningBalanceMatchesEachAccountAndNeverGoesNegative() {
		for (NormalizedAccount account : seed.accounts()) {
			String id = account.account().externalAccountId();
			List<NormalizedTransaction> transactions =
					seed.transactions(id, seed.firstDay(), seed.lastDay());
			assertThat(transactions).isNotEmpty();

			long last = transactions.get(transactions.size() - 1).balanceAfter();
			assertThat(last).isEqualTo(account.currentBalance());

			// 마이너스 통장 계약이 이 Fixture 에 없다. OBSERVED 원장의 음수 잔액은 있을 수 없는 값이다.
			assertThat(transactions).allSatisfy(tx -> assertThat(tx.balanceAfter()).isNotNegative());

			long running = last;
			for (int i = transactions.size() - 1; i > 0; i--) {
				NormalizedTransaction tx = transactions.get(i);
				running -= tx.direction() == Direction.IN ? tx.amount() : -tx.amount();
				assertThat(transactions.get(i - 1).balanceAfter()).isEqualTo(running);
			}
		}
	}

	// ────────────────────────────────────────────────────────────
	// 달력 · 멱등 키 · 마스킹

	@Test
	@DisplayName("영업일 판정이 calendar.json 만 본다 — 시스템 달력이나 외부 API 를 쓰지 않는다")
	void businessDayComesOnlyFromTheFixtureCalendar() {
		SeedFixture.Calendar calendar = fixture.calendar();
		assertThat(calendar.timeZone()).isEqualTo("Asia/Seoul");
		assertThat(calendar.closedDates()).isNotEmpty();

		assertThat(seed.dailySales(seed.firstDay(), seed.lastDay()))
				.allSatisfy(sales -> {
					boolean open = calendar.isBusinessDay(sales.salesDate());
					assertThat(sales.businessDay()).isEqualTo(open);
					if (!open) {
						assertThat(sales.grossSalesAmount()).isZero();
					}
				});
	}

	@Test
	@DisplayName("멱등 키가 결정론적이고 원본 안에서 유일하다 (NFR-003)")
	void idempotencyKeysAreDeterministicAndUnique() {
		List<String> ids = seed.transactions(seed.firstDay(), seed.lastDay())
				.stream().map(NormalizedTransaction::externalRecordId).toList();

		assertThat(ids).doesNotHaveDuplicates();
		assertThat(ids).allSatisfy(id -> assertThat(id).startsWith("1.0.0:BANK_TRANSACTION:"));

		List<String> settlementIds = List.of(PaymentChannel.CARD, PaymentChannel.DELIVERY).stream()
				.flatMap(channel -> seed.settlements(channel).stream())
				.map(NormalizedSettlementExpectation::externalRecordId)
				.toList();
		assertThat(settlementIds).doesNotHaveDuplicates();
		assertThat(settlementIds).allSatisfy(id -> assertThat(id).startsWith("1.0.0:SETTLEMENT:"));

		// 다시 읽어도 같은 키다 — 재적재해도 새 원본이 생기지 않는 근거다 (FR-DATA-011)
		assertThat(SeedDatasets.fromClasspath().forBusiness(BUSINESS_ID)
				.transactions(seed.firstDay(), seed.lastDay())
				.stream().map(NormalizedTransaction::externalRecordId).toList())
				.isEqualTo(ids);
	}

	@Test
	@DisplayName("POS 일별 매출이 (매장, 일자, 결제수단) 으로 유일하다 — 적재 시 UNIQUE 위반이 나지 않는다")
	void posDailySalesHaveNoDuplicateKey() {
		List<String> keys = seed.dailySales(seed.firstDay(), seed.lastDay()).stream()
				.map(row -> row.storeCode() + "|" + row.salesDate() + "|" + row.paymentMethod())
				.toList();

		assertThat(keys).doesNotHaveDuplicates();
	}

	@Test
	@DisplayName("계좌번호 원문이 정규화 결과에도 픽스처 toString 에도 남지 않는다 (NFR-006)")
	void noRawAccountNumberLeaks() {
		String dump = seed.accounts()
				+ seed.transactions(seed.firstDay(), seed.lastDay()).toString()
				+ seed.accountRef()
				+ fixture
				+ fixture.cashAccounts();

		for (SeedFixture.CashAccount account : fixture.cashAccounts()) {
			assertThat(dump).doesNotContain(account.accountNumber().reveal());
		}
	}

	@Test
	@DisplayName("정산 지연 사례가 정확히 1건 있고 매출 기간과 예정 금액은 그대로다 (FR-BT-002)")
	void hasExactlyOneDelayedSettlement() {
		List<SeedFixture.Settlement> delayed = fixture.settlements().stream()
				.filter(SeedFixture.Settlement::delayed)
				.toList();

		assertThat(delayed).hasSize(1);
		SeedFixture.Settlement row = delayed.get(0);
		assertThat(row.delayDays()).isPositive();
		assertThat(row.expectedSettlementDate())
				.isEqualTo(row.salesPeriodStart().plusDays(9L + row.delayDays()));
		assertThat(row.grossAmount() - row.deductionAmount()).isEqualTo(row.expectedNetAmount());
	}

	@Test
	@DisplayName("Raw 정산의 매출 기간이 전부 수집 기간 안에서 끝난다 — 미래 매출이 섞이지 않는다")
	void rawSettlementsNeverCoverFutureSales() {
		assertThat(fixture.settlements())
				.isNotEmpty()
				.allSatisfy(row -> assertThat(row.salesPeriodEnd()).isBeforeOrEqualTo(fixture.periodEnd()));
	}

	// ────────────────────────────────────────────────────────────

	private static List<Long> amountsOf(List<NormalizedTransaction> transactions) {
		return transactions.stream().map(NormalizedTransaction::amount).toList();
	}

	/** manifest 가 말하는 파일을 그대로 복사한다. 목록을 손으로 적으면 파일이 늘 때 어긋난다. */
	private static void copyFixtureTo(Path target) throws IOException {
		JsonNode manifest = MAPPER.readTree(bytes("manifest.json"));
		Files.createDirectories(target);
		Files.write(target.resolve("manifest.json"), bytes("manifest.json"));

		for (JsonNode entry : manifest.path("files")) {
			String relative = entry.path("path").asText();
			Path destination = target.resolve(relative);
			Files.createDirectories(destination.getParent());
			Files.write(destination, bytes(relative));
		}
	}

	private static byte[] bytes(String relativePath) {
		String location = "seed/1.0.0/" + relativePath;
		try (InputStream in = SeedFixtureTest.class.getClassLoader().getResourceAsStream(location)) {
			if (in == null) {
				throw new AssertionError("classpath 에 픽스처가 없다: " + location);
			}
			return in.readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException(location, e);
		}
	}
}
