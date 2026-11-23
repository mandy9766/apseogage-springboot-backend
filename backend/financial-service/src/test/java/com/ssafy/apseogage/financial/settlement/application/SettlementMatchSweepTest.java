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
 * 대사 스윕 (BE-016 · FR-REC-003·005·006·007).
 *
 * <h2>왜 실제 DB 인가</h2>
 * 이 작업이 만드는 것 셋이 전부 DB 에 있다 — V21 유니크, {@code settlement_status} 전이,
 * {@code affects_cash_balance} 를 내리는 UPDATE 다. 유니크가 제 축으로 서 있지 않으면 두
 * 번째 INSERT 가 {@code ON CONFLICT DO NOTHING} 에 조용히 먹히고, 단위 테스트로는 그
 * 침묵을 볼 수 없다. BE-015 의 스윕 테스트와 같은 이유다.
 *
 * <h2>픽스처를 직접 심는다</h2>
 * POS 파일 → 매출 이벤트 → 정산 예정까지 태우지 않는다. BE-015 의 날짜 게이트
 * ({@code sales_date > today}) 때문에 Seed 로는 정산 예정이 한 건도 안 생기고, 그 경로는
 * {@code SettlementExpectationSweepTest} 가 이미 본다. 이 테스트가 보는 것은 "예정과 입금이
 * 있을 때 무엇이 일어나는가" 다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SettlementMatchSweepTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS = 9830L;
	private static final long STORE = 9831L;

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

	// ── 연결 ────────────────────────────────────────────────────

	@Test
	@DisplayName("금액과 날짜가 맞으면 연결한다 (FR-REC-003)")
	void linksMatchingDeposit() {
		long expectationId = expectation(97_500L, 100_000L);
		long depositId = deposit(expectedOn, 97_500L);

		sweep.sweep(500);

		assertThat(matchCount()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT actual_cash_flow_event_id FROM financial.settlement_match"
				+ " WHERE settlement_expectation_id = ?", Long.class, expectationId)).isEqualTo(depositId);
		assertThat(jdbc.queryForObject("SELECT match_status FROM financial.settlement_match"
				+ " WHERE settlement_expectation_id = ?", String.class, expectationId)).isEqualTo("MATCHED");
		assertThat(jdbc.queryForObject("SELECT match_method FROM financial.settlement_match"
				+ " WHERE settlement_expectation_id = ?", String.class, expectationId))
				.as("BE-016 은 자동 매칭만 한다. MANUAL 은 BE-017 몫이다").isEqualTo("AUTO");
	}

	@Test
	@DisplayName("공개 식별자가 rcn_ 로 나간다 — 내부 PK 를 응답에 내지 않는다")
	void assignsReconciliationPublicId() {
		expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);

		sweep.sweep(500);

		assertThat(jdbc.queryForObject("SELECT public_id FROM financial.settlement_match"
				+ " WHERE business_id = ?", String.class, BUSINESS)).startsWith("rcn_");
	}

	@Test
	@DisplayName("저장한 시차는 매출일 기준이다 — 판정에 쓴 예정일 기준과 다르다 (V1 컬럼 주석)")
	void storesLagFromSalesDate() {
		expectation(97_500L, 100_000L);
		deposit(expectedOn.plusDays(1), 97_500L);

		sweep.sweep(500);

		assertThat(jdbc.queryForObject("SELECT settlement_lag_days FROM financial.settlement_match"
				+ " WHERE business_id = ?", Integer.class, BUSINESS))
				.as("매출일 3/2 → 입금 3/5 이면 3 이다. 예정일 기준이면 1 이 된다").isEqualTo(3);
	}

	// ── 상태 전이 ───────────────────────────────────────────────

	@Test
	@DisplayName("PENDING 이 MATCHED 로 간다 — BE-016 이 이 컬럼의 첫 갱신자다")
	void movesExpectationStatusToMatched() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);

		assertThat(status(expectationId)).isEqualTo("PENDING");
		sweep.sweep(500);
		assertThat(status(expectationId)).isEqualTo("MATCHED");
	}

	@Test
	@DisplayName("후보가 없으면 UNMATCHED 로 둔다 — 자동으로 일치 처리하지 않는다 (FR-REC-005)")
	void leavesUnmatchedWhenNoCandidate() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn, 50_000L);

		sweep.sweep(500);

		assertThat(status(expectationId)).isEqualTo("UNMATCHED");
		assertThat(matchCount())
				.as("미대사는 settlement_match 로 표현할 수 없다 — FK 둘이 NOT NULL 이다 (OI-067)")
				.isZero();
	}

	@Test
	@DisplayName("UNMATCHED 는 종착이 아니다 — 나중에 입금이 들어오면 다시 본다")
	void unmatchedIsRetriedWhenADepositArrives() {
		long expectationId = expectation(97_500L, 100_000L);
		sweep.sweep(500);
		assertThat(status(expectationId)).isEqualTo("UNMATCHED");

		deposit(expectedOn, 97_500L);

		sweep.sweep(500);
		assertThat(status(expectationId)).isEqualTo("MATCHED");
	}

	@Test
	@DisplayName("이미 연결된 예정은 다시 보지 않는다 — 사용자가 본 연결이 바뀌면 안 된다")
	void settledExpectationIsNotReconsidered() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn.plusDays(2), 97_500L);
		sweep.sweep(500);
		assertThat(status(expectationId)).isEqualTo("DELAYED");

		// 더 좋은 후보가 나중에 들어와도 기존 연결을 갈아 끼우지 않는다.
		deposit(expectedOn, 97_500L);

		sweep.sweep(500);
		assertThat(status(expectationId)).isEqualTo("DELAYED");
		assertThat(matchCount()).isEqualTo(1);
	}

	// ── 자동 확정하지 않는 것 ───────────────────────────────────

	@Test
	@DisplayName("허용 오차 안의 차이는 AMOUNT_MISMATCH 로 남기고 확정하지 않는다")
	void amountWithinToleranceIsNotConfirmed() {
		long expectationId = expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_400L);

		sweep.sweep(500);

		assertThat(status(expectationId)).isEqualTo("AMOUNT_MISMATCH");
		assertThat(jdbc.queryForObject("SELECT amount_difference FROM financial.settlement_match"
				+ " WHERE business_id = ?", Long.class, BUSINESS)).isEqualTo(100L);
	}

	@Test
	@DisplayName("같은 순회에서 한 입금을 두 예정이 고르면 둘 다 잇지 않는다")
	void contestedDepositLinksNeither() {
		long first = expectation(97_500L, 100_000L);
		long second = expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);

		sweep.sweep(500);

		assertThat(status(first)).isEqualTo("UNMATCHED");
		assertThat(status(second)).isEqualTo("UNMATCHED");
		assertThat(matchCount()).isZero();
	}

	@Test
	@DisplayName("이전 순회에서 붙은 입금은 후보가 아니다 — 한 입금이 두 예정에 붙지 않는다")
	void depositAlreadyLinkedIsNotACandidate() {
		long first = expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);
		sweep.sweep(500);
		assertThat(status(first)).isEqualTo("MATCHED");

		long second = expectation(97_500L, 100_000L);

		sweep.sweep(500);
		assertThat(status(second)).isEqualTo("UNMATCHED");
	}

	// ── 멱등 ────────────────────────────────────────────────────

	@Test
	@DisplayName("두 번 돌아도 연결이 늘지 않는다 — 멱등은 DB 가 막는다 (V21 유니크)")
	void sweepIsIdempotent() {
		expectation(97_500L, 100_000L);
		deposit(expectedOn, 97_500L);

		sweep.sweep(500);
		sweep.sweep(500);

		assertThat(matchCount()).isEqualTo(1);
	}


	/**
	 * 이 사업장의 연결 수.
	 *
	 * <p>사업장으로 좁힌다. 스윕은 사업장 전체를 돌고 다른 테스트 클래스가 남긴 행이
	 * 같은 테이블에 있다 — 이 코드베이스의 테스트는 {@code setUp} 에서 앞을 지우고 뒤를
	 * 치우지 않는다. 전체 개수를 세면 단독 실행에서만 통과한다.
	 */
	private int matchCount() {
		return jdbc.queryForObject("SELECT count(*) FROM financial.settlement_match"
				+ " WHERE business_id = ?", Integer.class, BUSINESS);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private String status(long expectationId) {
		return jdbc.queryForObject("SELECT settlement_status FROM financial.settlement_expectation"
				+ " WHERE settlement_expectation_id = ?", String.class, expectationId);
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

	/** 정산 예정 1건 + 그 예정 이벤트. BE-015 가 만들었을 모양 그대로다. */
	private long expectation(long expectedNet, long gross) {
		long recordId = sourceRecord(posSourceId, "POS_SALE", STORE);
		long eventId = event(recordId, "SETTLEMENT", "EXPECTED", "POS", expectedNet,
				expectedOn, STORE, true);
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

	/** 실제 계좌 입금. BE-013 이 만들었을 모양 그대로다. */
	private long deposit(LocalDate on, long amount) {
		long recordId = sourceRecord(bankSourceId, "BANK_TRANSACTION", STORE);
		return event(recordId, "SETTLEMENT", "OBSERVED", "BANK", amount, on, STORE, true);
	}

	private long sourceRecord(long dataSourceId, String recordType, Long storeId) {
		String external = "ext-" + java.util.UUID.randomUUID();
		jdbc.update("INSERT INTO financial.source_record"
				+ " (data_source_id, business_id, store_id, external_record_id, record_type,"
				+ "  received_at, record_status, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, ?, now(), 'NORMALIZED', now(), now())",
				dataSourceId, BUSINESS, storeId, external, recordType);
		return jdbc.queryForObject("SELECT source_record_id FROM financial.source_record"
				+ " WHERE external_record_id = ?", Long.class, external);
	}

	private long event(long recordId, String eventType, String flowStatus, String sourceType,
			long amount, LocalDate on, Long storeId, boolean affectsCash) {
		String publicId = PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
		var at = on.atStartOfDay(KST).toOffsetDateTime();
		jdbc.update("INSERT INTO financial.cash_flow_event"
				+ " (business_id, store_id, source_record_id, event_type, direction, amount,"
				+ "  flow_status, occurred_at, expected_at, category, source_type,"
				+ "  affects_cash_balance, is_excluded, is_one_time, classification_source,"
				+ "  classification_version, user_confirmed, review_status, created_at, updated_at,"
				+ "  public_id)"
				+ " VALUES (?, ?, ?, ?, 'IN', ?, ?, ?, ?, 'UNKNOWN', ?, ?, false, false,"
				+ "  'UNCLASSIFIED', 1, false, 'NEEDS_REVIEW', now(), now(), ?)",
				BUSINESS, storeId, recordId, eventType, amount, flowStatus,
				"OBSERVED".equals(flowStatus) ? at : null,
				"EXPECTED".equals(flowStatus) ? at : null,
				sourceType, affectsCash, publicId);
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Long.class, publicId);
	}
}
