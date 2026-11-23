package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.twin.application.TwinSnapshotService;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.presentation.TwinSnapshotResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * FIN-I01 응답 조립 (BE-018).
 *
 * <p>가장 중요한 단언은 {@code expectedFlows} 가 <b>실제로 {@code flow_status = 'EXPECTED'}
 * 를 읽는다</b>는 것이다. 지금은 그 이벤트를 만드는 코드(BE-015)가 Develop 에 없어 항상
 * 빈 배열인데, 빈 배열을 상수로 돌려줘도 겉보기가 같다. BE-015 가 머지되면 채워지는지
 * 확인할 방법이 필요해서 여기서 이벤트를 직접 넣어 조회가 집어오는 것을 고정한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TwinSnapshotServiceTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS = 9910L;
	private static final long OTHER_BUSINESS = 9911L;

	@Autowired
	private TwinSnapshotService service;

	@Autowired
	private TwinVersionWriter writer;

	@Autowired
	private Clock clock;

	@Autowired
	private JdbcTemplate jdbc;

	private long dataSourceId;

	@BeforeEach
	void setUp() {
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			for (String table : new String[] {"diagnostic_snapshot", "financial_twin_baseline"}) {
				jdbc.update("DELETE FROM financial." + table + " WHERE twin_version_id IN"
						+ " (SELECT v.twin_version_id FROM financial.financial_twin_version v"
						+ " JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?)", business);
			}
			jdbc.update("DELETE FROM financial.financial_twin_pattern WHERE twin_version_id IN"
					+ " (SELECT v.twin_version_id FROM financial.financial_twin_version v"
					+ "  JOIN financial.financial_twin t ON t.financial_twin_id = v.financial_twin_id"
					+ "  WHERE t.business_id = ?)", business);
			jdbc.update("DELETE FROM financial.financial_twin_cash_flow WHERE twin_version_id IN"
					+ " (SELECT v.twin_version_id FROM financial.financial_twin_version v"
					+ "  JOIN financial.financial_twin t ON t.financial_twin_id = v.financial_twin_id"
					+ "  WHERE t.business_id = ?)", business);
			jdbc.update("DELETE FROM financial.financial_twin_version WHERE financial_twin_id IN"
					+ " (SELECT financial_twin_id FROM financial.financial_twin WHERE business_id = ?)", business);
			jdbc.update("DELETE FROM financial.financial_twin WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.recurring_pattern WHERE business_id = ?", business);
			// settlement_expectation 이 cash_flow_event 를 참조한다 (S15P21A308-492 채널 동결 테스트가 넣는다).
			jdbc.update("DELETE FROM financial.settlement_expectation WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.financial_account WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", business);
		}
		dataSourceId = insertDataSource(BUSINESS);
	}

	@Test
	@DisplayName("expectedFlows 는 flow_status = EXPECTED 를 읽는다 — BE-015 머지 후 자동으로 채워진다")
	void expectedFlowsReadsExpectedStatus() {
		insertAccount(1_000_000L);
		insertEvent(300_000L, "EXPECTED", "SETTLEMENT", null, LocalDate.of(2026, 9, 25));
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.expectedFlows())
				.as("빈 배열을 상수로 돌려주는 것이 아니라 조회가 집어온다").hasSize(1);
		assertThat(snapshot.expectedFlows().get(0).amount()).isEqualTo(300_000L);
	}

	@Test
	@DisplayName("EXPECTED 가 없으면 빈 배열이고 limitations 가 사유를 말한다")
	void emptyExpectedFlowsCarriesReason() {
		insertAccount(1_000_000L);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.expectedFlows()).isEmpty();
		assertThat(snapshot.limitations())
				.as("빈 배열이 '예정이 없다' 로 읽히면 안 된다")
				.anyMatch(l -> l.contains("BE-015"));
	}

	@Test
	@DisplayName("부채 미제공과 미대사 0 의 뜻을 limitations 가 구분해 준다")
	void limitationsExplainNullDebtAndZeroUnmatched() {
		insertAccount(1_000_000L);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtBalance()).isNull();
		assertThat(snapshot.unmatchedSettlementCount()).isZero();
		assertThat(snapshot.limitations())
				.anyMatch(l -> l.contains("부채"))
				.anyMatch(l -> l.contains("미대사"))
				.as("월별 전망을 내지 않는 사유도 있어야 한다")
				.anyMatch(l -> l.contains("월별 기본 예상"));
	}

	@Test
	@DisplayName("monthToDate 는 당월 확정 실적만 센다 — 시작 잔액은 현재에서 되돌린다")
	void monthToDateCountsThisMonthObservedOnly() {
		insertAccount(1_000_000L);
		LocalDate today = LocalDate.now(clock.withZone(KST));
		insertEvent(200_000L, "OBSERVED", null, today.withDayOfMonth(1), null);
		insertEvent(50_000L, "OBSERVED", null, today.withDayOfMonth(1), null, "OUT");
		// 지난달 거래는 세지 않는다.
		insertEvent(900_000L, "OBSERVED", null, today.minusMonths(1).withDayOfMonth(1), null);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.monthToDate().actualCashIn()).isEqualTo(200_000L);
		assertThat(snapshot.monthToDate().actualCashOut()).isEqualTo(50_000L);
		assertThat(snapshot.monthToDate().monthStartBalance())
				.as("현재 1,000,000 − 유입 200,000 + 유출 50,000").isEqualTo(850_000L);
	}

	@Test
	@DisplayName("POS 매출은 monthToDate 에 들지 않는다 (BR-001)")
	void posSalesAreNotCash() {
		insertAccount(1_000_000L);
		LocalDate today = LocalDate.now(clock.withZone(KST));
		jdbc.update("INSERT INTO financial.cash_flow_event"
				+ " (business_id, event_type, direction, amount, flow_status, occurred_at,"
				+ "  source_type, affects_cash_balance, is_excluded, is_one_time, created_at, updated_at,"
				+ "  classification_source, user_confirmed, review_status, store_id, public_id)"
				+ " VALUES (?, 'POS_SALE', 'IN', 500000, 'OBSERVED', ?, 'POS', false, false, false,"
				+ "         now(), now(), 'UNCLASSIFIED', false, 'NEEDS_REVIEW', NULL, ?)",
				BUSINESS, today.withDayOfMonth(1).atStartOfDay(KST).toOffsetDateTime(),
				PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value());

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.monthToDate().actualCashIn())
				.as("매출은 현금 유입이 아니다 — affects_cash_balance 가 false 다").isZero();
	}

	@Test
	@DisplayName("확인된 반복 패턴만 낸다 — DETECTED·EXCLUDED 는 제외 (FR-NORM-006)")
	void onlyConfirmedRecurringPatterns() {
		insertAccount(1_000_000L);
		insertPattern("CONFIRMED", 2_200_000L, 25);
		insertPattern("DETECTED", 999_000L, 10);
		insertPattern("EXCLUDED", 888_000L, 11);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.recurringFlows()).hasSize(1);
		assertThat(snapshot.recurringFlows().get(0).amount()).isEqualTo(2_200_000L);
	}

	@Test
	@DisplayName("버전 번호와 내부 PK 를 둘 다 낸다 (OQ-014)")
	void returnsBothVersionIdAndNumber() {
		insertAccount(1_000_000L);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.twinVersionId()).isEqualTo(created.twinVersionId());
		assertThat(snapshot.versionNo()).isEqualTo(created.versionNo());
	}

	@Test
	@DisplayName("타 사업장의 버전 번호로 물으면 비어 있다 — 상위가 404 로 낸다 (NFR-007)")
	void otherBusinessVersionIsNotVisible() {
		insertAccount(1_000_000L);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		assertThat(service.find(OTHER_BUSINESS, null, created.versionNo()))
				.as("403 은 그 버전이 존재한다는 사실을 알려준다").isEmpty();
	}

	@Test
	@DisplayName("없는 버전 번호는 비어 있다")
	void unknownVersionIsEmpty() {
		insertAccount(1_000_000L);
		writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		assertThat(service.find(BUSINESS, null, 9999L)).isEmpty();
	}

	@Test
	void laterApprovalDoesNotRewriteEarlierVersion() {
		insertPattern("DETECTED", 1_000_000L, 25);
		var first = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		jdbc.update("UPDATE financial.recurring_pattern SET pattern_status = 'CONFIRMED' WHERE business_id = ?", BUSINESS);
		var second = writer.create(TwinScope.shared(BUSINESS), "USER_CORRECTION");
		assertThat(service.find(BUSINESS, null, first.versionNo()).orElseThrow().recurringFlows()).isEmpty();
		assertThat(service.find(BUSINESS, null, second.versionNo()).orElseThrow().recurringFlows()).hasSize(1);
	}

	@Test
	void confirmedValuesAndEndDateAreFrozen() {
		insertPattern("MODIFIED", 1_000_000L, 25);
		LocalDate end = LocalDate.now(clock.withZone(KST)).plusMonths(2).withDayOfMonth(28);
		jdbc.update("UPDATE financial.recurring_pattern SET confirmed_amount = 800000,"
				+ " confirmed_category = 'SUPPLY', ends_at = ? WHERE business_id = ?", end, BUSINESS);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		// 저장소 불변성 검증: 원본이 바뀌어도 이미 발급된 버전은 바뀌지 않는다.
		jdbc.update("UPDATE financial.recurring_pattern SET confirmed_amount = 700000,"
				+ " confirmed_category = 'UTILITY', ends_at = NULL WHERE business_id = ?", BUSINESS);
		var response = TwinSnapshotResponse.from(BUSINESS,
				service.find(BUSINESS, null, created.versionNo()).orElseThrow());
		assertThat(response.recurringFlows()).hasSize(1);
		assertThat(response.recurringFlows().getFirst().amount()).isEqualTo(800_000L);
		assertThat(response.recurringFlows().getFirst().category()).isEqualTo("SUPPLY");
		assertThat(response.recurringFlows().getFirst().effectiveTo()).isEqualTo(end.toString());
	}

	@Test
	void weeklyCannotMasqueradeAsMonthlyFlow() {
		insertPattern("CONFIRMED", 100_000L, 25);
		jdbc.update("UPDATE financial.recurring_pattern SET frequency = 'WEEKLY', expected_day = NULL WHERE business_id = ?", BUSINESS);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		assertThatThrownBy(() -> service.find(BUSINESS, null, created.versionNo()))
				.isInstanceOfSatisfying(BusinessException.class,
						error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.TWIN_NOT_READY));
	}

	@Test
	void storeSnapshotIncludesSharedFlowsAndPatternsButNotAnotherStore() {
		long store = 9912L;
		insertAccount(1_000_000L);
		LocalDate today = LocalDate.now(clock.withZone(KST));
		insertEvent(200_000L, "OBSERVED", null, today.withDayOfMonth(1), null);
		insertEvent(50_000L, "OBSERVED", null, today.withDayOfMonth(1), null, "OUT");
		insertEvent(900_000L, "OBSERVED", null, today.withDayOfMonth(1), null);
		jdbc.update("UPDATE financial.cash_flow_event SET store_id = 9913 WHERE business_id = ? AND amount = 900000", BUSINESS);
		insertPattern("CONFIRMED", 100_000L, 25);
		var created = writer.create(new TwinScope(BUSINESS, store), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, store, created.versionNo()).orElseThrow();
		assertThat(snapshot.currentCashBalance()).isEqualTo(1_000_000L);
		assertThat(snapshot.monthToDate().actualCashIn()).isEqualTo(200_000L);
		assertThat(snapshot.monthToDate().actualCashOut()).isEqualTo(50_000L);
		assertThat(snapshot.monthToDate().monthStartBalance()).isEqualTo(850_000L);
		assertThat(snapshot.unclassifiedTransactionCount()).isEqualTo(2);
		assertThat(snapshot.recurringFlows()).hasSize(1);
	}

	@Test
	void businessSnapshotIncludesStoreFlows() {
		insertEvent(300_000L, "OBSERVED", null, LocalDate.now(clock.withZone(KST)).withDayOfMonth(1), null);
		jdbc.update("UPDATE financial.cash_flow_event SET store_id = 9912 WHERE business_id = ?", BUSINESS);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();
		assertThat(snapshot.monthToDate().actualCashIn()).isEqualTo(300_000L);
		assertThat(snapshot.unclassifiedTransactionCount()).isEqualTo(1);
	}

	@Test
	void legacyVersionWithoutFrozenPatternsRequiresNewVersion() {
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		jdbc.update("UPDATE financial.financial_twin_version SET recurring_snapshot_complete = false WHERE twin_version_id = ?",
				created.twinVersionId());
		assertThatThrownBy(() -> service.find(BUSINESS, null, created.versionNo()))
				.isInstanceOfSatisfying(BusinessException.class,
						error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.TWIN_NOT_READY));
	}

	@Test
	void changingSourceTypeCannotRewriteHistoricalExpectedFlow() {
		insertEvent(90_000L, "EXPECTED", "SETTLEMENT", null, LocalDate.of(2026, 10, 1));
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		jdbc.update("UPDATE financial.cash_flow_event SET source_type = 'POS' WHERE business_id = ?", BUSINESS);
		var frozen = service.find(BUSINESS, null, created.versionNo()).orElseThrow().expectedFlows().getFirst();
		assertThat(frozen.sourceType()).isEqualTo("BANK");
		// S15P21A308-492: settlement_expectation 이 없는 EXPECTED 행의 결제 채널은 null 이다. 지어내지 않는다.
		assertThat(frozen.paymentChannel()).isNull();
	}

	/** S15P21A308-492 — 정산 예정의 결제 채널은 생성 때 동결되고, 그 뒤 원본이 바뀌어도 버전 값은 그대로다. */
	@Test
	void freezesSettlementPaymentChannelAtCapture() {
		insertEvent(90_000L, "EXPECTED", "SETTLEMENT", null, LocalDate.of(2026, 10, 1));
		long eventId = jdbc.queryForObject(
				"SELECT cash_flow_event_id FROM financial.cash_flow_event WHERE business_id = ? AND flow_status = 'EXPECTED'",
				Long.class, BUSINESS);
		jdbc.update("INSERT INTO financial.settlement_expectation"
				+ " (business_id, cash_flow_event_id, payment_channel, gross_amount, deduction_amount, expected_net_amount,"
				+ "  expected_settlement_at, settlement_status, created_at, updated_at, store_id, public_id)"
				+ " VALUES (?, ?, 'DELIVERY', 100000, 10000, 90000, ?, 'PENDING', now(), now(), NULL, ?)",
				BUSINESS, eventId, LocalDate.of(2026, 10, 1).atStartOfDay(KST).toOffsetDateTime(),
				PublicId.generate(PublicId.Prefix.SCHEDULE).value());
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		jdbc.update("UPDATE financial.settlement_expectation SET payment_channel = 'CARD' WHERE business_id = ?", BUSINESS);
		var frozen = service.find(BUSINESS, null, created.versionNo()).orElseThrow().expectedFlows().getFirst();
		assertThat(frozen.paymentChannel()).isEqualTo("DELIVERY");
	}

	// ── fixtures ────────────────────────────────────────────────

	private long insertDataSource(long businessId) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("INSERT INTO financial.data_source"
				+ " (business_id, source_type, connection_status, is_mock, public_id,"
				+ "  provides_item_level_sales, provider, store_id, created_at, updated_at)"
				+ " VALUES (?, 'BANK_ACCOUNT', 'DISCONNECTED', true, ?, false, 'SSAFY_FINANCE', NULL, now(), now())",
				businessId, publicId);
		return jdbc.queryForObject("SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	private void insertAccount(long balance) {
		jdbc.update("INSERT INTO financial.financial_account"
				+ " (business_id, data_source_id, external_account_id, current_balance, is_primary,"
				+ "  created_at, updated_at, store_id, verification_status)"
				+ " VALUES (?, ?, ?, ?, false, now(), now(), NULL, 'VERIFIED')",
				BUSINESS, dataSourceId, "acct-" + UUID.randomUUID(), balance);
	}

	private void insertEvent(long amount, String flowStatus, String category,
			LocalDate occurredOn, LocalDate expectedOn) {
		insertEvent(amount, flowStatus, category, occurredOn, expectedOn, "IN");
	}

	private void insertEvent(long amount, String flowStatus, String category,
			LocalDate occurredOn, LocalDate expectedOn, String direction) {
		jdbc.update("INSERT INTO financial.cash_flow_event"
				+ " (business_id, event_type, direction, amount, flow_status, occurred_at, expected_at,"
				+ "  category, source_type, affects_cash_balance, is_excluded, is_one_time,"
				+ "  created_at, updated_at, classification_source, user_confirmed, review_status,"
				+ "  store_id, public_id)"
				+ " VALUES (?, 'BANK_TRANSACTION', ?, ?, ?, ?, ?, ?, 'BANK', true, false, false,"
				+ "         now(), now(), 'UNCLASSIFIED', false, 'NEEDS_REVIEW', NULL, ?)",
				BUSINESS, direction, amount, flowStatus,
				occurredOn == null ? null : occurredOn.atStartOfDay(KST).toOffsetDateTime(),
				expectedOn == null ? null : expectedOn.atStartOfDay(KST).toOffsetDateTime(),
				category, PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value());
	}

	private void insertPattern(String status, long amount, int day) {
		jdbc.update("INSERT INTO financial.recurring_pattern"
				+ " (business_id, suggested_category, category_source, needs_review, occurrence_count,"
				+ "  direction, frequency, interval_value, average_amount, expected_day,"
				+ "  pattern_status, created_at, updated_at, store_id, public_id)"
				+ " VALUES (?, 'RENT', 'MERCHANT_RULE', false, 4, 'OUT', 'MONTHLY', 1, ?, ?, ?,"
				+ "         now(), now(), NULL, ?)",
				BUSINESS, amount, day, status,
				PublicId.generate(PublicId.Prefix.RECURRING_PATTERN).value());
	}
}
