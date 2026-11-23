package com.ssafy.apseogage.financial.transaction.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.transaction.domain.PosSaleNormalizer;
import com.ssafy.apseogage.financial.transaction.infrastructure.PendingPosNormalizationReader;
import java.time.LocalDate;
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
 * 미변환 원본 스윕이 <b>이미 쌓인 원본</b>을 옮기는가.
 *
 * <p>이 경로가 없으면 BE-007·BE-010 이 적재한 POS 원본은 영영 이벤트를 갖지 못한다.
 * 파일을 다시 올려도 중복으로 거부되기 때문이다 — 계좌의 재수집 백필에 해당하는 것이 없다.
 *
 * <p>판별 기준이 {@code record_status} 가 아니라는 것도 여기서 확인한다. 파일 경로는
 * 적재 시점에 이미 {@code NORMALIZED} 라 그 값으로는 변환 여부를 알 수 없다 (OI-052).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class CashFlowNormalizationSweepTest {

	private static final long BUSINESS = 9700L;
	private static final long OTHER_BUSINESS = 9701L;
	private static final long STORE = 9702L;

	private CashFlowNormalizationSweep sweep;

	@Autowired
	private PendingPosNormalizationReader pending;

	@Autowired
	private CashFlowEventWriter writer;

	@Autowired
	private PosSaleNormalizer posNormalizer;

	@Autowired
	private JdbcTemplate jdbc;

	private long dataSourceId;

	@BeforeEach
	void setUp() {
		// 순회 위치는 실행 인스턴스의 상태다. 테스트마다 새 인스턴스와 실제 DB 의존성을 쓴다.
		sweep = new CashFlowNormalizationSweep(pending, writer, posNormalizer);
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.pos_daily_sales WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", business);
		}
		dataSourceId = insertDataSource(BUSINESS);
	}

	@Test
	@DisplayName("이미 NORMALIZED 로 쌓인 POS 원본을 이벤트로 옮긴다")
	void convertsAlreadyStoredPosRecords() {
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 1), "CARD",
				1_000_000L, 70_000L, 30_000L, 900_000L);
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 1), "CASH",
				200_000L, 0L, 0L, 200_000L);

		assertThat(sweep.sweepPosSales(100)).isEqualTo(2);

		assertThat(events(BUSINESS)).isEqualTo(2);
		assertThat(jdbc.queryForList("SELECT event_type FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", String.class, BUSINESS)).containsOnly("POS_SALE");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event"
				+ " WHERE business_id = ? AND affects_cash_balance", Integer.class, BUSINESS))
				.as("POS 매출은 현금 유입이 아니다 (BR-001)").isZero();
		assertThat(jdbc.queryForObject("SELECT sum(amount) FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", Long.class, BUSINESS))
				.as("순매출만 센다").isEqualTo(1_100_000L);
	}

	@Test
	@DisplayName("두 번 돌려도 이벤트가 늘지 않는다 (재처리 멱등)")
	void secondSweepCreatesNothing() {
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 2), "CARD",
				500_000L, 0L, 0L, 500_000L);
		sweep.sweepPosSales(100);

		// 첫 스윕이 이벤트를 만들었으므로 두 번째는 대상 자체가 없다.
		assertThat(sweep.sweepPosSales(100)).isZero();
		assertThat(events(BUSINESS)).isEqualTo(1);
	}

	@Test
	@DisplayName("record_status 가 아니라 이벤트 존재로 판별한다 (OI-052)")
	void pendingIsDecidedByEventAbsenceNotRecordStatus() {
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 3), "CARD",
				300_000L, 0L, 0L, 300_000L);

		// 파일 경로는 적재 시점에 이미 NORMALIZED 다. 그런데도 이벤트가 없으면 대상이다.
		assertThat(jdbc.queryForList("SELECT record_status FROM financial.source_record"
				+ " WHERE business_id = ?", String.class, BUSINESS)).containsOnly("NORMALIZED");

		assertThat(sweep.sweepPosSales(100)).isEqualTo(1);
	}

	@Test
	@DisplayName("발생 시각은 영업일에서 파생하고 그 사실을 남긴다")
	void marksDerivedOccurredAt() {
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 4), "CARD",
				100_000L, 0L, 0L, 100_000L);
		sweep.sweepPosSales(100);

		assertThat(jdbc.queryForObject("SELECT (event_metadata->>'derivedOccurredAt')::boolean"
				+ " FROM financial.cash_flow_event WHERE business_id = ?", Boolean.class, BUSINESS))
				.as("표시가 없으면 실제 발생 시각과 구분할 수 없다").isTrue();
		assertThat(jdbc.queryForObject(
				"SELECT to_char(occurred_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI')"
						+ " FROM financial.cash_flow_event WHERE business_id = ?",
				String.class, BUSINESS)).isEqualTo("2026-09-04 00:00");
	}

	@Test
	@DisplayName("한 묶음 상한을 넘기면 다음 스윕으로 밀린다")
	void respectsTheBatchLimit() {
		for (int day = 10; day < 15; day++) {
			insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, day), "CARD",
					1_000L, 0L, 0L, 1_000L);
		}

		assertThat(sweep.sweepPosSales(2)).isEqualTo(2);
		assertThat(events(BUSINESS)).isEqualTo(2);

		assertThat(sweep.sweepPosSales(100)).as("남은 셋이 다음 차례를 가져간다").isEqualTo(3);
		assertThat(events(BUSINESS)).isEqualTo(5);
	}

	@Test
	@DisplayName("사업장마다 자기 원본만 자기 이벤트가 된다")
	void doesNotMixBusinesses() {
		long theirSource = insertDataSource(OTHER_BUSINESS);
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 6), "CARD",
				100_000L, 0L, 0L, 100_000L);
		insertPosRecord(OTHER_BUSINESS, theirSource, LocalDate.of(2026, 9, 6), "CARD",
				900_000L, 0L, 0L, 900_000L);

		sweep.sweepPosSales(100);

		assertThat(jdbc.queryForObject("SELECT amount FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", Long.class, BUSINESS)).isEqualTo(100_000L);
		assertThat(jdbc.queryForObject("SELECT amount FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", Long.class, OTHER_BUSINESS)).isEqualTo(900_000L);
		assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM financial.cash_flow_event e"
						+ " JOIN financial.source_record r ON r.source_record_id = e.source_record_id"
						+ " WHERE e.business_id <> r.business_id", Integer.class))
				.as("이벤트와 원본의 사업장이 어긋난 행이 없다").isZero();
	}

	@Test
	@DisplayName("실패 행이 배치 상한을 채워도 후속 사업장을 처리하고 실패 행은 다시 시도한다")
	void failedBatchDoesNotStarveLaterBusinessAndRemainsRetryable() {
		// 과거 적재/백필의 잘못된 금액: 현재 Import 파서를 통과한 값이라고 가정하지 않는다.
		long first = insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 20), "CARD",
				100L, 200L, 0L, -100L);
		long second = insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 21), "CARD",
				100L, 200L, 0L, -100L);
		long theirSource = insertDataSource(OTHER_BUSINESS);
		insertPosRecord(OTHER_BUSINESS, theirSource, LocalDate.of(2026, 9, 22), "CARD",
				1_000L, 0L, 0L, 1_000L);
		jdbc.update("UPDATE financial.source_record SET record_status = 'RECEIVED'"
				+ " WHERE source_record_id IN (?, ?)", first, second);

		assertThat(sweep.sweepPosSales(2)).isZero();
		assertThat(sweep.sweepPosSales(2)).isEqualTo(1);
		assertThat(events(OTHER_BUSINESS)).isEqualTo(1);
		assertThat(events(BUSINESS)).isZero();
		// BE-014 부터 거부된 원본은 상태로 남는다. BE-013 은 여기서 RECEIVED 였다.
		assertThat(jdbc.queryForList("SELECT record_status FROM financial.source_record"
				+ " WHERE source_record_id IN (?, ?)", String.class, first, second))
				.containsOnly("FAILED");

		jdbc.update("UPDATE financial.pos_daily_sales SET cancel_amount = 0, net_sales_amount = 100"
				+ " WHERE source_record_id IN (?, ?)", first, second);
		assertThat(sweep.sweepPosSales(2)).as("순회를 마치면 앞의 실패 원본도 다시 처리한다").isEqualTo(2);
		assertThat(events(BUSINESS)).isEqualTo(2);
		assertThat(sweep.sweepPosSales(2)).isZero();
		// FAILED 가 재시도를 막지 않는다는 것이 이 줄이다. 판별은 record_status 가 아니라
		// cash_flow_event 부재이고(OI-052) 성공하면 상태도 따라 올라간다.
		assertThat(jdbc.queryForList("SELECT record_status FROM financial.source_record"
				+ " WHERE source_record_id IN (?, ?)", String.class, first, second))
				.containsOnly("NORMALIZED");
	}

	@Test
	@DisplayName("순회 중 새 원본이 들어와도 이번 순회 끝에서 앞의 실패 행으로 돌아온다")
	void newArrivalsDoNotPostponeRetryForever() {
		long failed = insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 20), "CARD",
				100L, 200L, 0L, -100L);
		long next = insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 21), "CARD",
				100L, 0L, 0L, 100L);
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 22), "CARD",
				100L, 0L, 0L, 100L);
		assertThat(sweep.sweepPosSales(1)).isZero();
		jdbc.update("UPDATE financial.pos_daily_sales SET cancel_amount = 0, net_sales_amount = 100"
				+ " WHERE source_record_id = ?", failed);
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 23), "CARD",
				100L, 0L, 0L, 100L);

		assertThat(sweep.sweepPosSales(1)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event"
				+ " WHERE source_record_id = ?", Integer.class, next)).isEqualTo(1);
		insertPosRecord(BUSINESS, dataSourceId, LocalDate.of(2026, 9, 24), "CARD",
				100L, 0L, 0L, 100L);
		assertThat(sweep.sweepPosSales(1)).isEqualTo(1);
		assertThat(sweep.sweepPosSales(1)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event"
				+ " WHERE source_record_id = ?", Integer.class, failed))
				.as("최초 순회의 상한에서 되돌아와 수정된 실패 행을 재시도했다").isEqualTo(1);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private long insertDataSource(long businessId) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("INSERT INTO financial.data_source"
				+ " (business_id, source_type, connection_status, is_mock, public_id,"
				+ "  provides_item_level_sales, provider, store_id, created_at, updated_at)"
				+ " VALUES (?, 'POS', 'DISCONNECTED', true, ?, false, 'POS_STANDARD_FILE', ?, now(), now())",
				businessId, publicId, STORE);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	/** 파일 Import 가 남기는 모양 그대로 — {@code record_status} 는 처음부터 NORMALIZED 다. */
	private long insertPosRecord(long businessId, long sourceId, LocalDate day, String method,
			long gross, long cancel, long refund, long net) {

		String fingerprint = "pos-" + UUID.randomUUID();
		jdbc.update("INSERT INTO financial.source_record"
				+ " (data_source_id, business_id, store_id, source_fingerprint, record_type,"
				+ "  received_at, payload_location, payload_hash, record_status, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, 'POS_SALE', now(), 's3://bucket/file.csv', 'hash',"
				+ "         'NORMALIZED', now(), now())",
				sourceId, businessId, STORE, fingerprint);
		long recordId = jdbc.queryForObject(
				"SELECT source_record_id FROM financial.source_record WHERE source_fingerprint = ?",
				Long.class, fingerprint);
		jdbc.update("INSERT INTO financial.pos_daily_sales"
				+ " (sales_date, day_of_week, is_business_day, payment_method, gross_sales_amount,"
				+ "  cancel_amount, refund_amount, net_sales_amount, order_count, created_at, updated_at,"
				+ "  business_id, data_source_id, source_record_id, store_id)"
				+ " VALUES (?, ?, true, ?, ?, ?, ?, ?, 10, now(), now(), ?, ?, ?, ?)",
				day, day.getDayOfWeek().name(), method, gross, cancel, refund, net,
				businessId, sourceId, recordId, STORE);
		return recordId;
	}

	private int events(long businessId) {
		return jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", Integer.class, businessId);
	}
}
