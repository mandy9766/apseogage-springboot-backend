package com.ssafy.apseogage.financial.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementMatchRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 예정과 실제가 동시에 잔액에 들지 않는다 (BE-016 · FR-REC-006 · BR-003).
 *
 * <h2>여기만 보는 것</h2>
 * 이 티켓이 {@code cash_flow_event.affects_cash_balance} 를 <b>갱신하는 첫 경로</b>를
 * 만든다. 그 컬럼은 V1 이후 INSERT 때만 정해졌고 UPDATE 하는 코드가 0건이었다.
 * V1 컬럼 주석이 "BR-003 실제 입금이 잔액 기준" 이라고 적는데 그것을 실행하는 코드가
 * 없었다.
 *
 * <p>잔액을 바꾸는 경로라 되돌림까지 같이 본다 — 내리는 것만 맞고 되돌리는 것이 틀리면
 * <b>근거 없이 현금이 비는 구간</b>이 남는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SettlementMatchBalanceTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS = 9832L;
	private static final long STORE = 9833L;

	@Autowired
	private SettlementMatchSweep sweep;

	@Autowired
	private SettlementMatchRepository matches;

	@Autowired
	private Clock clock;

	@Autowired
	private JdbcTemplate jdbc;

	private long posSourceId;
	private long bankSourceId;
	private LocalDate salesDate;
	private LocalDate expectedOn;

	@BeforeEach
	void setUp() {
		jdbc.update("""
				DELETE FROM financial.settlement_match m
				 USING financial.settlement_expectation e
				 WHERE m.settlement_expectation_id = e.settlement_expectation_id
				   AND e.business_id = ?
				""", BUSINESS);
		jdbc.update("DELETE FROM financial.settlement_expectation WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", BUSINESS);

		posSourceId = dataSource("POS", "POS_STANDARD_FILE");
		bankSourceId = dataSource("BANK_ACCOUNT", "SSAFY_FINANCE");
		salesDate = LocalDate.of(2026, 3, 2);
		expectedOn = salesDate.plusDays(2);
	}

	@Test
	@DisplayName("대사 전에는 같은 돈이 두 번 잔액에 든다 — 이 티켓이 없으면 그대로다")
	void bothCountTowardCashBeforeMatching() {
		expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);

		assertThat(cashTotal())
				.as("예정 97,500 + 실제 97,500 = 195,000. 실제로 들어온 돈은 97,500 이다")
				.isEqualTo(195_000L);
	}

	@Test
	@DisplayName("확정되면 예정만 잔액에서 빠지고 실제 입금이 기준이 된다 (FR-REC-006 · BR-003)")
	void confirmedMatchLeavesOnlyTheDeposit() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);

		sweep.sweep(500);

		assertThat(cashTotal()).as("실제 입금 하나만 남는다").isEqualTo(97_500L);
		assertThat(affectsCash(expectationEventId(expectationId))).isFalse();
	}

	@Test
	@DisplayName("자동 확정이 아니면 잔액을 건드리지 않는다 — 확정 안 된 판정으로 현금을 줄이지 않는다")
	void unconfirmedMatchDoesNotTouchCash() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn.plusDays(3), 97_500L);

		sweep.sweep(500);

		assertThat(jdbc.queryForObject("SELECT match_status FROM financial.settlement_match"
				+ " WHERE business_id = ?", String.class, BUSINESS)).isEqualTo("DELAYED");
		assertThat(affectsCash(expectationEventId(expectationId)))
				.as("사람이 확인해야 하는 연결이라 잔액은 그대로다").isTrue();
		assertThat(cashTotal()).isEqualTo(195_000L);
	}

	@Test
	@DisplayName("실제 입금은 절대 내리지 않는다 — EXPECTED 만 건드린다")
	void observedDepositIsNeverSuppressed() {
		expectation(97_500L, 100_000L);
		long depositId = deposit(expectedOn, 97_500L);

		sweep.sweep(500);

		assertThat(affectsCash(depositId)).isTrue();
		assertThat(matches.suppressCashBalance(BUSINESS, depositId, clock.instant()))
				.as("OBSERVED 를 직접 넘겨도 갱신 0 이다 — WHERE 의 flow_status 가 막는다").isZero();
	}

	// ── 되돌림 (BE-017 SET-04 가 쓴다) ──────────────────────────

	@Test
	@DisplayName("연결을 지우면 되돌아온다 — 매칭 해제만 보면 되고 별도 표시가 필요 없다")
	void restoringAfterUnlinkBringsCashBack() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);
		sweep.sweep(500);
		assertThat(cashTotal()).isEqualTo(97_500L);

		// SET-04 가 할 일 — 연결을 지우고 되돌린다.
		jdbc.update("DELETE FROM financial.settlement_match m"
				+ " USING financial.settlement_expectation e"
				+ " WHERE m.settlement_expectation_id = e.settlement_expectation_id"
				+ " AND e.settlement_expectation_id = ?", expectationId);
		assertThat(matches.restoreCashBalance(BUSINESS, expectationEventId(expectationId),
				clock.instant())).isEqualTo(1);

		assertThat(cashTotal()).as("예정이 다시 잔액에 든다").isEqualTo(195_000L);
	}

	@Test
	@DisplayName("연결이 남아 있으면 되돌리지 않는다 — 잔액이 비는 구간을 만들지 않는다")
	void restoreIsRefusedWhileALinkRemains() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);
		sweep.sweep(500);

		assertThat(matches.restoreCashBalance(BUSINESS, expectationEventId(expectationId),
				clock.instant()))
				.as("연결을 안 지우고 되돌리면 같은 돈이 다시 두 번 세어진다").isZero();
		assertThat(cashTotal()).isEqualTo(97_500L);
	}

	@Test
	@DisplayName("타 사업장은 내리지도 되돌리지도 못한다 — UPDATE 의 WHERE 에 businessId 가 있다 (NFR-007)")
	void otherBusinessCannotTouchCashBalance() {
		long expectationId = expectation(97_500L, 100_000L);
		long eventId = expectationEventId(expectationId);

		assertThat(matches.suppressCashBalance(BUSINESS + 1, eventId, clock.instant())).isZero();
		assertThat(affectsCash(eventId)).isTrue();

		matches.suppressCashBalance(BUSINESS, eventId, clock.instant());
		assertThat(matches.restoreCashBalance(BUSINESS + 1, eventId, clock.instant())).isZero();
		assertThat(affectsCash(eventId)).isFalse();
	}

	// ── 보조 ────────────────────────────────────────────────────

	private long cashTotal() {
		return jdbc.queryForObject("SELECT coalesce(sum(amount), 0) FROM financial.cash_flow_event"
				+ " WHERE business_id = ? AND affects_cash_balance", Long.class, BUSINESS);
	}

	private boolean affectsCash(long eventId) {
		return Boolean.TRUE.equals(jdbc.queryForObject("SELECT affects_cash_balance FROM"
				+ " financial.cash_flow_event WHERE cash_flow_event_id = ?", Boolean.class, eventId));
	}

	private long expectationEventId(long expectationId) {
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.settlement_expectation"
				+ " WHERE settlement_expectation_id = ?", Long.class, expectationId);
	}

	private long dataSource(String sourceType, String provider) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("INSERT INTO financial.data_source"
				+ " (business_id, source_type, connection_status, is_mock, public_id,"
				+ "  provides_item_level_sales, provider, store_id, created_at, updated_at)"
				+ " VALUES (?, ?, 'CONNECTED', true, ?, false, ?, ?, now(), now())",
				BUSINESS, sourceType, publicId, provider, STORE);
		return jdbc.queryForObject("SELECT data_source_id FROM financial.data_source"
				+ " WHERE public_id = ?", Long.class, publicId);
	}

	private long expectation(long expectedNet, long gross) {
		long recordId = sourceRecord(posSourceId, "POS_SALE");
		long eventId = event(recordId, "SETTLEMENT", "EXPECTED", "POS", expectedNet, expectedOn);
		String publicId = PublicId.generate(PublicId.Prefix.SCHEDULE).value();
		jdbc.update("INSERT INTO financial.settlement_expectation"
				+ " (business_id, source_record_id, cash_flow_event_id, payment_channel, sales_date,"
				+ "  gross_amount, deduction_amount, expected_net_amount, expected_settlement_at,"
				+ "  settlement_status, created_at, updated_at, store_id, public_id)"
				+ " VALUES (?, ?, ?, 'CARD', ?, ?, ?, ?, ?, 'PENDING', now(), now(), ?, ?)",
				BUSINESS, recordId, eventId, salesDate, gross, gross - expectedNet, expectedNet,
				expectedOn.atStartOfDay(KST).toOffsetDateTime(), STORE, publicId);
		return jdbc.queryForObject("SELECT settlement_expectation_id FROM"
				+ " financial.settlement_expectation WHERE public_id = ?", Long.class, publicId);
	}

	private long deposit(LocalDate on, long amount) {
		return event(sourceRecord(bankSourceId, "BANK_TRANSACTION"),
				"SETTLEMENT", "OBSERVED", "BANK", amount, on);
	}

	private long sourceRecord(long dataSourceId, String recordType) {
		String external = "ext-" + java.util.UUID.randomUUID();
		jdbc.update("INSERT INTO financial.source_record"
				+ " (data_source_id, business_id, store_id, external_record_id, record_type,"
				+ "  received_at, record_status, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, ?, now(), 'NORMALIZED', now(), now())",
				dataSourceId, BUSINESS, STORE, external, recordType);
		return jdbc.queryForObject("SELECT source_record_id FROM financial.source_record"
				+ " WHERE external_record_id = ?", Long.class, external);
	}

	private long event(long recordId, String eventType, String flowStatus, String sourceType,
			long amount, LocalDate on) {
		String publicId = PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
		var at = on.atStartOfDay(KST).toOffsetDateTime();
		jdbc.update("INSERT INTO financial.cash_flow_event"
				+ " (business_id, store_id, source_record_id, event_type, direction, amount,"
				+ "  flow_status, occurred_at, expected_at, category, source_type,"
				+ "  affects_cash_balance, is_excluded, is_one_time, classification_source,"
				+ "  classification_version, user_confirmed, review_status, created_at, updated_at,"
				+ "  public_id)"
				+ " VALUES (?, ?, ?, ?, 'IN', ?, ?, ?, ?, 'UNKNOWN', ?, true, false, false,"
				+ "  'UNCLASSIFIED', 1, false, 'NEEDS_REVIEW', now(), now(), ?)",
				BUSINESS, STORE, recordId, eventType, amount, flowStatus,
				"OBSERVED".equals(flowStatus) ? at : null,
				"EXPECTED".equals(flowStatus) ? at : null,
				sourceType, publicId);
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Long.class, publicId);
	}
}
