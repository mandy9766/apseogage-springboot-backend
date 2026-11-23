package com.ssafy.apseogage.financial.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.settlement.application.ReconciliationCommandService;
import com.ssafy.apseogage.financial.settlement.application.SettlementQueryService;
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
 * 정산·대사 조회와 명령의 범위 격리 (BE-017 · NFR-007).
 *
 * <h2>진입점 검증은 컨트롤러 테스트가 본다</h2>
 * 여기는 서비스 아래 계층이다. {@code requireStore} 가 헤더와 경로를 맞추는 것은
 * {@code ReconciliationControllerTest} 가 보고, 이 테스트는 <b>경로 값이 실제로 조회
 * 조건까지 내려가는지</b>를 본다. 둘이 다르다 — BE-014 에서 진입점은 있는데 값이 안
 * 내려가 리뷰에 걸린 자리다.
 *
 * <h2>조건을 지워 검증했다</h2>
 * 테스트가 통과한다고 그 조건을 검증했다는 뜻이 아니다. 각 조건을 무력화해 실제로
 * 깨지는지 확인했고, 그 과정에서 픽스처가 두 조건을 한꺼번에 만족시키면 하나가
 * 가려진다는 것을 BE-016 에서 겪었다. 여기서는 사업장만 다른 픽스처와 매장만 다른
 * 픽스처를 따로 둔다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class ReconciliationIsolationTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS = 9842L;
	private static final long OTHER_BUSINESS = 9843L;
	private static final long STORE = 9844L;
	private static final long OTHER_STORE = 9845L;

	@Autowired
	private SettlementQueryService query;

	@Autowired
	private ReconciliationCommandService command;

	@Autowired
	private JdbcTemplate jdbc;

	private LocalDate salesDate;
	private LocalDate expectedOn;

	@BeforeEach
	void setUp() {
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			jdbc.update("DELETE FROM financial.settlement_match_change WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.settlement_match WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.settlement_expectation WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", business);
		}
		salesDate = LocalDate.of(2026, 3, 2);
		expectedOn = salesDate.plusDays(2);
	}

	// ── SET-01 조회 ─────────────────────────────────────────────

	@Test
	@DisplayName("타 사업장의 정산은 조회되지 않는다 (NFR-007)")
	void otherBusinessSettlementIsInvisible() {
		// 매장을 같은 값으로 둔다. 다르게 두면 매장 조건이 먼저 걸러서 이 테스트가
		// business_id 조건을 붙잡지 못한다 — 조건 하나를 지워도 통과하는 테스트가 된다.
		expectation(OTHER_BUSINESS, STORE);

		assertThat(query.settlements(BUSINESS, STORE, null, null, null).content()).isEmpty();
	}

	@Test
	@DisplayName("같은 사업장 다른 매장의 정산은 조회되지 않는다 (NFR-007)")
	void otherStoreSettlementIsInvisible() {
		expectation(BUSINESS, OTHER_STORE);

		assertThat(query.settlements(BUSINESS, STORE, null, null, null).content()).isEmpty();
	}

	@Test
	@DisplayName("사업자 공용 정산은 공용 경로에서만 보인다 — OR IS NULL 이면 매장 화면에 섞인다")
	void businessWideSettlementIsOnlyVisibleOnTheSharedPath() {
		expectation(BUSINESS, null);

		assertThat(query.settlements(BUSINESS, STORE, null, null, null).content())
				.as("매장 경로에 공용이 섞이면 합계가 매장마다 달라진다").isEmpty();
		assertThat(query.settlements(BUSINESS, null, null, null, null).content()).hasSize(1);
	}

	@Test
	@DisplayName("매장 정산은 공용 경로에서 보이지 않는다 — 같은 규칙의 반대 방향")
	void storeSettlementIsNotVisibleOnTheSharedPath() {
		expectation(BUSINESS, STORE);

		assertThat(query.settlements(BUSINESS, null, null, null, null).content()).isEmpty();
	}

	// ── SET-02 조회 ─────────────────────────────────────────────

	@Test
	@DisplayName("대사 결과도 같은 범위를 본다")
	void reconciliationsUseTheSameScope() {
		expectation(OTHER_BUSINESS, STORE);
		expectation(BUSINESS, OTHER_STORE);

		assertThat(query.reconciliations(BUSINESS, STORE, null)).isEmpty();
	}

	// ── SET-03·04 명령 ──────────────────────────────────────────

	@Test
	@DisplayName("타 사업장의 이벤트는 연결할 수 없다 — 404 다")
	void cannotLinkAcrossBusinesses() {
		long theirs = expectation(OTHER_BUSINESS, STORE);
		long mineDeposit = deposit(BUSINESS, STORE, expectedOn, 97_500L);

		assertThatThrownBy(() -> command.link(BUSINESS, STORE, eventPublicId(theirs),
				publicId(mineDeposit), null, 1L, "r"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_NOT_FOUND);
	}

	@Test
	@DisplayName("타 매장의 입금은 연결할 수 없다 — 404 다")
	void cannotLinkAcrossStores() {
		long mine = expectation(BUSINESS, STORE);
		long theirDeposit = deposit(BUSINESS, OTHER_STORE, expectedOn, 97_500L);

		assertThatThrownBy(() -> command.link(BUSINESS, STORE, eventPublicId(mine),
				publicId(theirDeposit), null, 1L, "r"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_NOT_FOUND);
	}

	@Test
	@DisplayName("타 사업장의 대사는 해제할 수 없다 — 404 다")
	void cannotUnlinkAcrossBusinesses() {
		long theirs = expectation(OTHER_BUSINESS, STORE);
		long theirDeposit = deposit(OTHER_BUSINESS, STORE, expectedOn, 97_500L);
		var linked = command.link(OTHER_BUSINESS, STORE, eventPublicId(theirs),
				publicId(theirDeposit), null, 1L, "r");

		assertThatThrownBy(() -> command.unlink(BUSINESS, STORE, linked.reconciliationId(), 1L, "r"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.RECONCILIATION_NOT_FOUND);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private String eventPublicId(long expectationId) {
		return jdbc.queryForObject("SELECT x.public_id FROM financial.settlement_expectation e"
				+ " JOIN financial.cash_flow_event x ON x.cash_flow_event_id = e.cash_flow_event_id"
				+ " WHERE e.settlement_expectation_id = ?", String.class, expectationId);
	}

	private String publicId(long eventId) {
		return jdbc.queryForObject("SELECT public_id FROM financial.cash_flow_event"
				+ " WHERE cash_flow_event_id = ?", String.class, eventId);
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

	private long deposit(long businessId, Long storeId, LocalDate on, long amount) {
		long sourceId = dataSource(businessId, storeId, "BANK_ACCOUNT");
		long recordId = sourceRecord(businessId, storeId, sourceId, "BANK_TRANSACTION");
		return event(businessId, storeId, recordId, "OBSERVED", "BANK", amount, on);
	}

	private long sourceRecord(long businessId, Long storeId, long dataSourceId, String recordType) {
		String external = "ext-" + UUID.randomUUID();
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
				+ " VALUES (?, ?, ?, 'SETTLEMENT', 'IN', ?, ?, ?, ?, 'UNKNOWN', ?, true, false,"
				+ "  false, 'UNCLASSIFIED', 1, false, 'NEEDS_REVIEW', now(), now(), ?)",
				businessId, storeId, recordId, amount, flowStatus,
				"OBSERVED".equals(flowStatus) ? at : null,
				"EXPECTED".equals(flowStatus) ? at : null,
				sourceType, publicId);
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Long.class, publicId);
	}
}
