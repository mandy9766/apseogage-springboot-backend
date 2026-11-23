package com.ssafy.apseogage.financial.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.settlement.application.SettlementMatchSweep;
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
 * 대사 스윕의 범위 격리 (BE-016 · NFR-007).
 *
 * <h2>왜 따로 두는가 — 이 티켓에는 진입점이 없다</h2>
 * {@code SET-01}~{@code SET-04} 는 BE-017 몫이라 컨트롤러가 없다. 형제 계약이 진입점에서
 * 하는 {@code requireStore} 검증이 붙을 자리가 없고, <b>범위 조건이 전부 조회와 UPDATE 의
 * WHERE 에만 있다.</b> 그 조건이 빠져도 컴파일은 되고 다른 테스트는 통과한다 — 여기가
 * 그것을 잡는 유일한 자리다.
 *
 * <p>BE-014 에서 경로의 {@code storeId} 를 받아놓고 안 쓴 것이 리뷰에서 걸렸다. 그때는
 * 진입점이 있었는데도 비어 있었고, 여기는 진입점 자체가 없다.
 *
 * <h2>매장 축은 정확히 일치다</h2>
 * 이벤트 <b>가시성</b>은 {@code OR IS NULL} 이 관례지만 이 자리는 가시성이 아니라
 * "같은 매장 것인가" 판정이다. {@code OR IS NULL} 을 쓰면 사업자 공용 입금이 모든 매장의
 * 예정에 붙는다. 아래 넷 중 뒤 둘이 그것을 고정한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SettlementMatchIsolationTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS = 9834L;
	private static final long OTHER_BUSINESS = 9835L;
	private static final long STORE = 9836L;
	private static final long OTHER_STORE = 9837L;

	@Autowired
	private SettlementMatchSweep sweep;

	@Autowired
	private JdbcTemplate jdbc;

	private LocalDate salesDate;
	private LocalDate expectedOn;

	@BeforeEach
	void setUp() {
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			jdbc.update("""
					DELETE FROM financial.settlement_match m
					 USING financial.settlement_expectation e
					 WHERE m.settlement_expectation_id = e.settlement_expectation_id
					   AND e.business_id = ?
					""", business);
			jdbc.update("DELETE FROM financial.settlement_expectation WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", business);
		}
		salesDate = LocalDate.of(2026, 3, 2);
		expectedOn = salesDate.plusDays(2);
	}

	@Test
	@DisplayName("타 사업장의 입금은 후보가 아니다 (NFR-007)")
	void otherBusinessDepositIsNotACandidate() {
		long expectationId = expectation(BUSINESS, STORE);
		// 매장을 같은 값으로 둔다. 다르게 두면 매장 조건이 먼저 걸러서 이 테스트가
		// business_id 조건을 붙잡지 못한다 — 조건 하나를 지워도 통과하는 테스트가 된다.
		deposit(OTHER_BUSINESS, STORE);

		sweep.sweep(500);
		assertThat(status(expectationId)).isEqualTo("UNMATCHED");
	}

	@Test
	@DisplayName("같은 사업장 다른 매장의 입금은 후보가 아니다 (NFR-007)")
	void otherStoreDepositIsNotACandidate() {
		long expectationId = expectation(BUSINESS, STORE);
		deposit(BUSINESS, OTHER_STORE);

		sweep.sweep(500);
		assertThat(status(expectationId)).isEqualTo("UNMATCHED");
	}

	@Test
	@DisplayName("사업자 공용 예정은 공용 입금과만 붙는다 — OR IS NULL 이면 매장 입금이 섞인다")
	void businessWideExpectationOnlyMatchesBusinessWideDeposit() {
		long shared = expectation(BUSINESS, null);
		deposit(BUSINESS, STORE);

		sweep.sweep(500);
		assertThat(status(shared)).as("매장 입금은 공용 예정의 후보가 아니다").isEqualTo("UNMATCHED");

		deposit(BUSINESS, null);

		sweep.sweep(500);
		assertThat(status(shared)).isEqualTo("MATCHED");
	}

	@Test
	@DisplayName("매장 예정은 사업자 공용 입금과 붙지 않는다 — 같은 규칙의 반대 방향이다")
	void storeExpectationDoesNotMatchBusinessWideDeposit() {
		long storeExpectation = expectation(BUSINESS, STORE);
		deposit(BUSINESS, null);

		sweep.sweep(500);
		assertThat(status(storeExpectation)).isEqualTo("UNMATCHED");
	}

	// ── 보조 ────────────────────────────────────────────────────

	private String status(long expectationId) {
		return jdbc.queryForObject("SELECT settlement_status FROM financial.settlement_expectation"
				+ " WHERE settlement_expectation_id = ?", String.class, expectationId);
	}

	private long dataSource(long businessId, Long storeId, String sourceType) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("INSERT INTO financial.data_source"
				+ " (business_id, source_type, connection_status, is_mock, public_id,"
				+ "  provides_item_level_sales, provider, store_id, created_at, updated_at)"
				+ " VALUES (?, ?, 'CONNECTED', true, ?, false, 'SSAFY_FINANCE', ?, now(), now())",
				businessId, sourceType, publicId, storeId);
		return jdbc.queryForObject("SELECT data_source_id FROM financial.data_source"
				+ " WHERE public_id = ?", Long.class, publicId);
	}

	private long expectation(long businessId, Long storeId) {
		long sourceId = dataSource(businessId, storeId, "POS");
		long recordId = sourceRecord(businessId, storeId, sourceId, "POS_SALE");
		long eventId = event(businessId, storeId, recordId, "EXPECTED", "POS", 97_500L, expectedOn);
		String publicId = PublicId.generate(PublicId.Prefix.SCHEDULE).value();
		jdbc.update("INSERT INTO financial.settlement_expectation"
				+ " (business_id, source_record_id, cash_flow_event_id, payment_channel, sales_date,"
				+ "  gross_amount, deduction_amount, expected_net_amount, expected_settlement_at,"
				+ "  settlement_status, created_at, updated_at, store_id, public_id)"
				+ " VALUES (?, ?, ?, 'CARD', ?, 100000, 2500, 97500, ?, 'PENDING', now(), now(), ?, ?)",
				businessId, recordId, eventId, salesDate,
				expectedOn.atStartOfDay(KST).toOffsetDateTime(), storeId, publicId);
		return jdbc.queryForObject("SELECT settlement_expectation_id FROM"
				+ " financial.settlement_expectation WHERE public_id = ?", Long.class, publicId);
	}

	private void deposit(long businessId, Long storeId) {
		long sourceId = dataSource(businessId, storeId, "BANK_ACCOUNT");
		long recordId = sourceRecord(businessId, storeId, sourceId, "BANK_TRANSACTION");
		event(businessId, storeId, recordId, "OBSERVED", "BANK", 97_500L, expectedOn);
	}

	private long sourceRecord(long businessId, Long storeId, long dataSourceId, String recordType) {
		String external = "ext-" + java.util.UUID.randomUUID();
		jdbc.update("INSERT INTO financial.source_record"
				+ " (data_source_id, business_id, store_id, external_record_id, record_type,"
				+ "  received_at, record_status, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, ?, now(), 'NORMALIZED', now(), now())",
				dataSourceId, businessId, storeId, external, recordType);
		return jdbc.queryForObject("SELECT source_record_id FROM financial.source_record"
				+ " WHERE external_record_id = ?", Long.class, external);
	}

	private long event(long businessId, Long storeId, long recordId, String flowStatus,
			String sourceType, long amount, LocalDate on) {
		String publicId = PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
		var at = on.atStartOfDay(KST).toOffsetDateTime();
		jdbc.update("INSERT INTO financial.cash_flow_event"
				+ " (business_id, store_id, source_record_id, event_type, direction, amount,"
				+ "  flow_status, occurred_at, expected_at, category, source_type,"
				+ "  affects_cash_balance, is_excluded, is_one_time, classification_source,"
				+ "  classification_version, user_confirmed, review_status, created_at, updated_at,"
				+ "  public_id)"
				+ " VALUES (?, ?, ?, 'SETTLEMENT', 'IN', ?, ?, ?, ?, 'UNKNOWN', ?, true, false, false,"
				+ "  'UNCLASSIFIED', 1, false, 'NEEDS_REVIEW', now(), now(), ?)",
				businessId, storeId, recordId, amount, flowStatus,
				"OBSERVED".equals(flowStatus) ? at : null,
				"EXPECTED".equals(flowStatus) ? at : null,
				sourceType, publicId);
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Long.class, publicId);
	}
}
