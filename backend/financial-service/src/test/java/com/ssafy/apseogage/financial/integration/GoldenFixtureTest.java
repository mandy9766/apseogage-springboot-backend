package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixture;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 골든 파일끼리의 정합과 Raw 데이터 불변식 (INF-003).
 *
 * <p>Engine 을 돌리지 않고 <b>데이터가 지켜야 하는 약속</b>만 본다. Engine 대조는
 * simulation-service 의 {@code GoldenBaselineTest} 가 한다 — 엔진이 그 모듈에 있기 때문이다.
 *
 * <p>Spec: {@code docs/specs/2026-09-09-golden-seed-fixture.md}
 * <br>근거: FR-BT-001, FR-BT-002, FR-BT-003, BR-001, BR-002, BR-003, NFR-002
 */
class GoldenFixtureTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final SeedFixture fixture = SeedDatasets.fromClasspath().fixture();

	/** FR-BT-002 가 이름으로 요구하는 사례. 하나라도 빠지면 골든 데이터셋이 아니다. */
	private static final List<String> REQUIRED_CASES = List.of(
			"CASE-01-HIRING",
			"CASE-02-EQUIPMENT-LUMPSUM",
			"CASE-03-EQUIPMENT-INSTALLMENT",
			"CASE-04-MATERIAL-PRICE",
			"CASE-05-COST-SUBSTITUTION",
			"CASE-06-NO-DOUBLE-FEE",
			"CASE-07-POS-CANCEL-REFUND",
			"CASE-08-SETTLEMENT-DELAY",
			"CASE-09-MIDMONTH-CASHGAP",
			"CASE-10-RESERVE-BREACH",
			"CASE-11-DUPLICATE-CARD-ENTRY",
			"CASE-12-LOAN-PRINCIPAL-INTEREST",
			"CASE-13A-RECOVERED",
			"CASE-13B-NOT-RECOVERED");

	// ────────────────────────────────────────────────────────────
	// BR-001 — POS 매출은 현금 유입이 아니다

	@Test
	@DisplayName("BR-001 — 계좌 유입은 정산 실입금·현금 주간입금·예금이자뿐이다. POS 총매출이 직접 들어오지 않는다")
	void cashInflowNeverContainsPosSalesDirectly() {
		long settlementNet = fixture.settlements().stream()
				.filter(row -> paidWithinPeriod(row))
				.mapToLong(SeedFixture.Settlement::expectedNetAmount)
				.sum();
		long cashDeposits = sumOfCategory("현금입금");
		long interest = sumOfCategory("예금이자");
		long totalInflow = fixture.bankTransactions().stream()
				.filter(tx -> "IN".equals(tx.direction()))
				.mapToLong(SeedFixture.BankTransaction::amount)
				.sum();

		assertThat(totalInflow).isEqualTo(settlementNet + cashDeposits + interest);

		// POS 총매출은 계좌 유입 어디에도 없다. 있으면 매출이 두 번 세어진다.
		long posGross = fixture.posRows().stream()
				.mapToLong(SeedFixture.PosRow::grossSalesAmount).sum();
		assertThat(totalInflow).isLessThan(posGross);
	}

	@Test
	@DisplayName("BR-001·BR-002 — 정산 입금 거래 금액이 실정산액과 일치한다. 총액으로 들어온 건이 없다")
	void settlementDepositsCarryNetNotGross() {
		Map<String, SeedFixture.Settlement> byId = new HashMap<>();
		fixture.settlements().forEach(row -> byId.put(row.sourceRecordId(), row));

		List<SeedFixture.BankTransaction> deposits = fixture.bankTransactions().stream()
				.filter(tx -> "정산입금".equals(tx.category()))
				.toList();

		assertThat(deposits).isNotEmpty();
		for (SeedFixture.BankTransaction deposit : deposits) {
			SeedFixture.Settlement row = byId.get(deposit.sourceRecordId().substring("tx-".length()));
			assertThat(row).as("입금 %s 에 대응하는 정산", deposit.sourceRecordId()).isNotNull();
			assertThat(deposit.amount()).as("%s 실정산액", row.sourceRecordId())
					.isEqualTo(row.expectedNetAmount());
			assertThat(deposit.amount()).as("%s 총액으로 들어오지 않는다", row.sourceRecordId())
					.isNotEqualTo(row.grossAmount());
			assertThat(deposit.occurredDate()).isEqualTo(row.expectedSettlementDate());
		}
	}

	@Test
	@DisplayName("BR-001 — 현금 입금은 직전 주(월~일) 현금 순매출 합과 같다")
	void cashDepositsMatchWeeklyCashNetSales() {
		Map<LocalDate, Long> cashByWeek = new HashMap<>();
		for (SeedFixture.PosRow row : fixture.posRows()) {
			if (!"CASH".equals(row.paymentMethod())) {
				continue;
			}
			LocalDate weekStart = row.salesDate().with(DayOfWeek.MONDAY);
			cashByWeek.merge(weekStart, row.netSalesAmount(), Long::sum);
		}

		List<SeedFixture.BankTransaction> deposits = fixture.bankTransactions().stream()
				.filter(tx -> "현금입금".equals(tx.category()))
				.toList();

		assertThat(deposits).isNotEmpty();
		for (SeedFixture.BankTransaction deposit : deposits) {
			LocalDate week = LocalDate.parse(deposit.sourceRecordId().substring("tx-cash-".length()));
			assertThat(deposit.amount()).as("%s 주 현금 순매출", week)
					.isEqualTo(cashByWeek.getOrDefault(week, 0L));
			assertThat(deposit.occurredDate()).isEqualTo(week.plusDays(8));
		}
	}

	// ────────────────────────────────────────────────────────────
	// 정규화 기대 결과 ↔ Raw

	@Test
	@DisplayName("정규화 OBSERVED 사건이 Raw 계좌 거래와 원 단위로 1:1 일치한다")
	void observedEventsMatchRawTransactionsExactly() {
		List<String> expected = fixture.bankTransactions().stream()
				.map(tx -> "%s|%d|%s".formatted(
						tx.occurredDate(),
						"IN".equals(tx.direction()) ? tx.amount() : -tx.amount(),
						tx.sourceRecordId()))
				.sorted()
				.toList();

		List<String> actual = events("OBSERVED").stream()
				.map(e -> "%s|%d|%s".formatted(
						e.path("date").asText(), e.path("amount").asLong(),
						e.path("sourceRecordId").asText()))
				.sorted()
				.toList();

		assertThat(actual).isEqualTo(expected);
	}

	@Test
	@DisplayName("정규화 EXPECTED 사건은 아직 입금되지 않은 정산뿐이다 (BR-002)")
	void expectedEventsAreUnpaidSettlementsOnly() {
		List<String> expected = fixture.settlements().stream()
				.filter(row -> !paidWithinPeriod(row))
				.map(row -> "%s|%d|%s".formatted(
						row.expectedSettlementDate(), row.expectedNetAmount(), row.sourceRecordId()))
				.sorted()
				.toList();

		List<String> actual = events("EXPECTED").stream()
				.map(e -> "%s|%d|%s".formatted(
						e.path("date").asText(), e.path("amount").asLong(),
						e.path("sourceRecordId").asText()))
				.sorted()
				.toList();

		assertThat(expected).isNotEmpty();
		assertThat(actual).isEqualTo(expected);
	}

	@Test
	@DisplayName("정규화 PLANNED 사건은 예정 지출뿐이고 raw 와 같은 원본 ID 를 쓴다 (BR-002)")
	void plannedEventsAreTheRegisteredPlannedExpenses() {
		List<String> expected = fixture.plannedExpenses().stream()
				.map(expense -> "%s|%d|%s".formatted(
						expense.dueDate(), -expense.amount(), expense.sourceRecordId()))
				.sorted()
				.toList();

		List<String> actual = events("PLANNED").stream()
				.map(e -> "%s|%d|%s".formatted(
						e.path("date").asText(), e.path("amount").asLong(),
						e.path("sourceRecordId").asText()))
				.sorted()
				.toList();

		assertThat(actual).isEqualTo(expected);
	}

	@Test
	@DisplayName("EXPECTED 와 OBSERVED 가 같은 원본을 두 번 세지 않는다 (BR-002, BR-003)")
	void expectedAndObservedNeverShareASourceRecord() {
		Set<String> observed = ids(events("OBSERVED"));
		Set<String> expected = ids(events("EXPECTED"));

		assertThat(observed).isNotEmpty();
		assertThat(expected).isNotEmpty();
		assertThat(observed).doesNotContainAnyElementsOf(expected);
	}

	// ────────────────────────────────────────────────────────────
	// 사례 ID 정합

	@Test
	@DisplayName("모든 골든 사례 ID 가 입력·결과·근거 세 파일에 함께 있다")
	void everyCaseIdExistsInInputsResultsAndNotes() {
		Set<String> inputs = caseIds("golden/scenario-inputs.json");
		Set<String> results = caseIds("golden/scenario-results.json");
		String notes = text("golden/calculation-notes.md");

		assertThat(inputs).isEqualTo(results);
		assertThat(inputs).allSatisfy(caseId -> assertThat(notes).contains(caseId));
	}

	@Test
	@DisplayName("FR-BT-002 가 요구하는 사례가 하나도 빠지지 않았다")
	void coversEveryRequiredCase() {
		assertThat(caseIds("golden/scenario-inputs.json"))
				.containsExactlyInAnyOrderElementsOf(REQUIRED_CASES);
	}

	@Test
	@DisplayName("덮지 못한 요구사항을 숨기지 않는다 — 기준월 중복은 미충족으로 선언돼 있다")
	void declaresUnmetRequirements() {
		JsonNode unmet = read("golden/scenario-inputs.json").path("unmetRequirements");

		assertThat(unmet.isArray()).isTrue();
		assertThat(unmet).isNotEmpty();
		assertThat(unmet).anySatisfy(entry -> {
			assertThat(entry.path("requirement").asText()).isEqualTo("FR-BT-002");
			assertThat(entry.path("case").asText()).contains("기준월 중복");
			assertThat(entry.path("reason").asText()).isNotBlank();
			assertThat(entry.path("openQuestion").asText()).startsWith("OQ-");
		});
		// 손검산 문서에도 같은 사실이 적혀 있어야 한다.
		assertThat(text("golden/hand-check.md")).contains("기준월 중복");
	}

	@Test
	@DisplayName("SCENARIO 사례는 두 축의 판정을, INVARIANT 사례는 데이터 단언을 갖는다")
	void eachCaseKindCarriesItsOwnAnswer() {
		for (JsonNode result : read("golden/scenario-results.json").path("cases")) {
			String caseId = result.path("caseId").asText();
			if ("SCENARIO".equals(result.path("kind").asText())) {
				for (String axis : List.of("daily", "monthly")) {
					assertThat(result.path(axis).path("lowestPoint").path("closingBalance").isNumber())
							.as("%s %s 최저 잔액", caseId, axis).isTrue();
					assertThat(result.path(axis).has("safetyMargin"))
							.as("%s %s safetyMargin", caseId, axis).isTrue();
				}
			} else {
				assertThat(result.path("assertions").isObject())
						.as("%s assertions", caseId).isTrue();
				assertThat(result.path("assertions").isEmpty())
						.as("%s assertions 가 비어 있다", caseId).isFalse();
			}
		}
	}

	// ────────────────────────────────────────────────────────────
	// 불변식 사례가 실제 데이터와 맞는가

	@Test
	@DisplayName("CASE-06 — 정산 공제 합계가 실제 레코드와 같고 같은 금액이 출금으로 또 나가지 않는다")
	void feeIsDeductedExactlyOnce() {
		JsonNode assertions = invariant("CASE-06-NO-DOUBLE-FEE");

		long gross = fixture.settlements().stream()
				.mapToLong(SeedFixture.Settlement::grossAmount).sum();
		long deduction = fixture.settlements().stream()
				.mapToLong(SeedFixture.Settlement::deductionAmount).sum();
		long net = fixture.settlements().stream()
				.mapToLong(SeedFixture.Settlement::expectedNetAmount).sum();

		assertThat(assertions.path("settlementGrossTotal").asLong()).isEqualTo(gross);
		assertThat(assertions.path("settlementDeductionTotal").asLong()).isEqualTo(deduction);
		assertThat(assertions.path("settlementNetTotal").asLong()).isEqualTo(net);
		assertThat(gross - deduction).isEqualTo(net);

		// 공제는 정산 레코드 안에만 있다. 정산에서 파생된 거래는 실입금 1건뿐이어야 하고,
		// 수수료 출금이 따로 있으면 두 번 빠진다.
		//
		// 금액이 우연히 같은 거래를 세면 안 된다 — 실제로 대출이자 76,500원이 어떤 정산의
		// 공제액과 같다. 그래서 금액이 아니라 <b>원본 참조</b>로 판정한다.
		List<SeedFixture.BankTransaction> fromSettlement = fixture.bankTransactions().stream()
				.filter(tx -> tx.sourceRecordId().startsWith("tx-stl-"))
				.toList();
		long paidSettlements = fixture.settlements().stream().filter(this::paidWithinPeriod).count();

		assertThat(fromSettlement).hasSize((int) paidSettlements);
		assertThat(fromSettlement).allSatisfy(tx -> assertThat(tx.direction()).isEqualTo("IN"));
		assertThat(assertions.path("feeWithdrawalTransactionCount").asInt())
				.isEqualTo((int) fromSettlement.stream().filter(tx -> "OUT".equals(tx.direction())).count());
	}

	@Test
	@DisplayName("CASE-07 — 취소·환불 합계가 POS 원본에서 다시 계산한 값과 같다")
	void cancelAndRefundTotalsMatchRawRows() {
		JsonNode assertions = invariant("CASE-07-POS-CANCEL-REFUND");

		long cancel = fixture.posRows().stream().mapToLong(SeedFixture.PosRow::cancelAmount).sum();
		long refund = fixture.posRows().stream().mapToLong(SeedFixture.PosRow::refundAmount).sum();
		long withCancel = fixture.posRows().stream().filter(r -> r.cancelAmount() > 0).count();
		long withRefund = fixture.posRows().stream().filter(r -> r.refundAmount() > 0).count();

		assertThat(assertions.path("cancelTotal").asLong()).isEqualTo(cancel);
		assertThat(assertions.path("refundTotal").asLong()).isEqualTo(refund);
		assertThat(assertions.path("rowsWithCancel").asLong()).isEqualTo(withCancel);
		assertThat(assertions.path("rowsWithRefund").asLong()).isEqualTo(withRefund);
		assertThat(cancel).isPositive();
		assertThat(refund).isPositive();
	}

	@Test
	@DisplayName("CASE-08 — 지연 정산의 골든 단언이 실제 레코드와 같다")
	void delayedSettlementAssertionsMatchRawRow() {
		JsonNode assertions = invariant("CASE-08-SETTLEMENT-DELAY");
		SeedFixture.Settlement delayed = fixture.settlements().stream()
				.filter(SeedFixture.Settlement::delayed)
				.findFirst()
				.orElseThrow();

		assertThat(assertions.path("delayedSourceRecordId").asText())
				.isEqualTo(delayed.sourceRecordId());
		assertThat(assertions.path("salesPeriodStart").asText())
				.isEqualTo(delayed.salesPeriodStart().toString());
		assertThat(assertions.path("salesPeriodEnd").asText())
				.isEqualTo(delayed.salesPeriodEnd().toString());
		assertThat(assertions.path("actualSettlementDate").asText())
				.isEqualTo(delayed.expectedSettlementDate().toString());
		assertThat(assertions.path("normalSettlementDate").asText())
				.isEqualTo(delayed.salesPeriodStart().plusDays(9).toString());
		assertThat(assertions.path("expectedNetAmount").asLong())
				.isEqualTo(delayed.expectedNetAmount());
		assertThat(assertions.path("delayedSettlementCount").asInt()).isEqualTo(1);
	}

	@Test
	@DisplayName("CASE-12 — 원금과 이자의 합이 매월 상환액과 같다")
	void loanRepaymentSplitsIntoPrincipalAndInterest() {
		JsonNode assertions = invariant("CASE-12-LOAN-PRINCIPAL-INTEREST");

		long interest = sumOfCategory("대출이자");
		long principal = sumOfCategory("대출원금");
		int months = (int) fixture.bankTransactions().stream()
				.filter(tx -> "대출원금".equals(tx.category())).count();

		assertThat(assertions.path("interestTotal").asLong()).isEqualTo(interest);
		assertThat(assertions.path("principalTotal").asLong()).isEqualTo(principal);
		assertThat(assertions.path("repaymentCount").asInt()).isEqualTo(months);
		assertThat(interest + principal)
				.isEqualTo(months * assertions.path("monthlyRepaymentAmount").asLong());

		// 원리금균등 — 잔액이 줄어 이자가 매월 작아진다
		assertThat(assertions.path("lastMonthInterest").asLong())
				.isLessThan(assertions.path("firstMonthInterest").asLong());
	}

	@Test
	@DisplayName("CASE-11 — 같은 sourceRecordId 는 중복 지정돼도 한 번만 반영된다")
	void duplicateCardEntryIsDeduplicated() {
		JsonNode assertions = invariant("CASE-11-DUPLICATE-CARD-ENTRY");

		Set<String> declared = new LinkedHashSet<>();
		for (JsonNode entry : assertions.path("declaredEntries")) {
			declared.add(entry.path("sourceRecordId").asText());
		}

		assertThat(assertions.path("declaredEntries")).hasSize(2);
		assertThat(declared).hasSize(1);
		assertThat(assertions.path("expectedDedupedEntries")).hasSize(1);
		assertThat(assertions.path("dedupeKey").asText()).isEqualTo("sourceRecordId");
	}

	// ────────────────────────────────────────────────────────────

	private boolean paidWithinPeriod(SeedFixture.Settlement row) {
		return !row.expectedSettlementDate().isAfter(fixture.periodEnd());
	}

	private long sumOfCategory(String category) {
		return fixture.bankTransactions().stream()
				.filter(tx -> category.equals(tx.category()))
				.mapToLong(SeedFixture.BankTransaction::amount)
				.sum();
	}

	private JsonNode invariant(String caseId) {
		for (JsonNode result : read("golden/scenario-results.json").path("cases")) {
			if (caseId.equals(result.path("caseId").asText())) {
				return result.path("assertions");
			}
		}
		throw new AssertionError("골든 결과에 사례가 없다: " + caseId);
	}

	private List<JsonNode> events(String status) {
		List<JsonNode> matched = new ArrayList<>();
		for (JsonNode event : read("normalized/cash-flow-events.json").path("events")) {
			if (status.equals(event.path("status").asText())) {
				matched.add(event);
			}
		}
		return matched;
	}

	private static Set<String> ids(List<JsonNode> events) {
		Set<String> ids = new LinkedHashSet<>();
		events.forEach(event -> ids.add(event.path("sourceRecordId").asText()));
		return ids;
	}

	private Set<String> caseIds(String path) {
		Set<String> ids = new LinkedHashSet<>();
		for (JsonNode node : read(path).path("cases")) {
			ids.add(node.path("caseId").asText());
		}
		return ids;
	}

	private static JsonNode read(String relativePath) {
		try {
			return MAPPER.readTree(bytes(relativePath));
		} catch (IOException e) {
			throw new UncheckedIOException(relativePath, e);
		}
	}

	private static String text(String relativePath) {
		return new String(bytes(relativePath), StandardCharsets.UTF_8);
	}

	private static byte[] bytes(String relativePath) {
		String location = "seed/1.0.0/" + relativePath;
		try (InputStream in = GoldenFixtureTest.class.getClassLoader().getResourceAsStream(location)) {
			if (in == null) {
				throw new AssertionError("classpath 에 픽스처가 없다: " + location);
			}
			return in.readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException(location, e);
		}
	}
}
