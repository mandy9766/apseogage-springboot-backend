package com.ssafy.apseogage.financial.sync.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.sync.domain.CollectionRange;
import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.SyncRequestHash;
import com.ssafy.apseogage.financial.sync.domain.SyncTrigger;
import com.ssafy.apseogage.financial.sync.domain.SyncType;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 증분 수집 경로 (BE-005 · FR-DATA-003 · FR-DATA-011).
 *
 * <h2>왜 따로 있는가</h2>
 * 구현은 BE-004-2 때 이미 들어가 있었는데 <b>그것을 실행하는 테스트가 하나도 없었다.</b>
 * 1,624건 중 {@link CollectionRange#incremental} 를 부르는 것이 0건이었고, 접수의
 * {@code INCREMENTAL} 필터를 보는 것도, 워커가 증분 Job 을 돌린 것도 없었다.
 *
 * <p>{@code SyncType.INCREMENTAL} 을 참조하는 운영 코드는 {@link SyncJobIntake} 한 곳뿐이라
 * 그 필터나 분기가 지워져도 빌드가 통과한다. {@code SyncJobWorkerTest} 가 없어 "아무도
 * 계좌 행을 만들지 않는다" 를 로컬 구동에서야 알았던 것과 같은 자리다.
 *
 * <h2>완료 기준을 여기서 고정한다</h2>
 * "동일 거래를 반복 수집해도 <b>건수와 현금흐름 합계</b>가 증가하지 않고 신규 거래만
 * 추가된다." 기존 테스트는 건수만 보고 합계를 보지 않았다.
 *
 * <p>MOCK 어댑터를 그대로 쓴다 — 스텁을 끼우면 우리 코드가 아니라 스텁을 보게 된다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class IncrementalSyncTest {

	private static final long BUSINESS = 9920L;
	private static final long STORE = 9921L;

	/** 전 구간 KST. 수집 지점과 Job 범위를 같은 기준으로 읽는다. */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	@Autowired
	private SyncJobIntake intake;

	@Autowired
	private SyncJobWorker worker;

	@Autowired
	private SyncJobWriteRepository jobs;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	private long dataSourceId;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.sync_job WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.financial_account WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.loan_account WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", BUSINESS);
		dataSourceId = insertDataSource();
	}

	// ── 접수 ────────────────────────────────────────────────────

	@Test
	@DisplayName("수집 지점이 없는 소스는 증분 대상이 아니다 (sync.md §4 · FR-DATA-003)")
	void incrementalSkipsSourcesWithoutWatermark() {
		// 한 번도 수집하지 않은 소스다. 여기서 36개월을 대신 가져오면 사용자가 요청하지
		// 않은 최초 수집이 조용히 도는 셈이다.
		assertThatThrownBy(() -> accept(SyncType.INCREMENTAL))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.NO_CONNECTED_DATA_SOURCE);

		// 같은 소스라도 최초 수집은 접수된다 — 걸러진 것은 증분뿐이다.
		assertThat(accept(SyncType.INITIAL).jobIds()).hasSize(1);
	}

	@Test
	@DisplayName("증분 범위는 마지막 수집 지점을 포함해 시작한다 (Watermark + Overlap Window)")
	void incrementalRangeStartsAtTheWatermarkItself() {
		LocalDate watermark = LocalDate.now(KST).minusDays(10);
		setCollectionEndAt(watermark);

		String jobId = accept(SyncType.INCREMENTAL).jobIds().get(0);

		// 하루 뒤가 아니라 그 날부터다. 제공자가 그 날의 거래를 나중에 추가·정정할 수 있고,
		// 겹치는 하루는 source_record 유니크가 흡수한다 (V1 주석 · 기획서 §17).
		assertThat(rangeStartDateOf(jobId)).isEqualTo(watermark);
		assertThat(jobTypeOf(jobId)).isEqualTo("INCREMENTAL_SYNC");
	}

	@Test
	@DisplayName("증분 범위는 36개월이 아니다 — 최초 수집과 구간이 다르다")
	void incrementalIsNotAFullWindow() {
		LocalDate watermark = LocalDate.now(KST).minusDays(10);
		setCollectionEndAt(watermark);

		String incremental = accept(SyncType.INCREMENTAL).jobIds().get(0);
		LocalDate incrementalFrom = rangeStartDateOf(incremental);

		assertThat(incrementalFrom)
				.as("증분이 최초 수집 하한까지 내려가면 그것은 증분이 아니다")
				.isAfter(LocalDate.now(KST).minusMonths(CollectionRange.MAX_MONTHS));
	}

	// ── 완료 기준 ────────────────────────────────────────────────

	@Test
	@DisplayName("완료 기준 — 증분이 같은 구간을 다시 가져와도 건수와 현금흐름 합계가 늘지 않는다")
	void incrementalOverTheSameWindowGrowsNothing() {
		worker.tryRun(insertInitialJob(), BUSINESS, "worker-A");

		int records = count("source_record");
		int events = count("cash_flow_event");
		long total = cashFlowTotal();
		assertThat(records).isPositive();
		assertThat(total).isPositive();

		// 수집 지점을 최초 수집의 하한으로 되돌린다 — 증분이 같은 구간을 통째로 다시
		// 물어보게 만든다. 이 상황이 실제로 생기는 자리는 OI-024 의 부분 수집이다.
		setCollectionEndAt(LocalDate.now(KST).minusMonths(CollectionRange.MAX_MONTHS));

		String incremental = accept(SyncType.INCREMENTAL).jobIds().get(0);
		assertThat(worker.tryRun(incremental, BUSINESS, "worker-B")).isTrue();

		assertThat(count("source_record")).as("원본 건수").isEqualTo(records);
		assertThat(count("cash_flow_event")).as("현금흐름 건수").isEqualTo(events);
		assertThat(cashFlowTotal()).as("현금흐름 합계 — 완료 기준이 따로 적은 값이다").isEqualTo(total);

		// 조용히 사라진 것이 아니라 중복으로 집계됐다는 것까지 본다.
		assertThat(duplicateCountOf(incremental)).isPositive();
	}

	@Test
	@DisplayName("완료 기준 — 증분은 없는 것만 채운다. 남아 있는 것을 다시 만들지 않는다")
	void incrementalAddsOnlyWhatIsMissing() {
		worker.tryRun(insertInitialJob(), BUSINESS, "worker-A");

		int records = count("source_record");
		int events = count("cash_flow_event");
		long total = cashFlowTotal();

		// 원본 두 건이 빠진 상태를 만든다. 이벤트가 FK 로 원본을 잡으므로 이벤트부터 지운다.
		List<Long> removed = jdbc.queryForList("SELECT source_record_id FROM financial.source_record"
				+ " WHERE business_id = ? ORDER BY source_record_id LIMIT 2", Long.class, BUSINESS);
		assertThat(removed).hasSize(2);
		for (Long id : removed) {
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE source_record_id = ?", id);
			jdbc.update("DELETE FROM financial.source_record WHERE source_record_id = ?", id);
		}
		assertThat(count("source_record")).isEqualTo(records - 2);

		setCollectionEndAt(LocalDate.now(KST).minusMonths(CollectionRange.MAX_MONTHS));
		worker.tryRun(accept(SyncType.INCREMENTAL).jobIds().get(0), BUSINESS, "worker-B");

		// 빠진 둘만 돌아온다. 나머지는 유니크가 막는다.
		assertThat(count("source_record")).as("신규만 추가된다").isEqualTo(records);
		assertThat(count("cash_flow_event")).isEqualTo(events);
		assertThat(cashFlowTotal()).as("합계도 원래 값으로 돌아온다").isEqualTo(total);
	}

	@Test
	@DisplayName("오늘까지 수집한 직후에도 증분이 접수된다 (S15P21A308-472)")
	void incrementalIsAcceptedRightAfterCollectingThroughToday() {
		// 최초 수집이 끝나면 collection_end_at 은 "오늘 + 1일 0시" 다 — 구간 끝을 exclusive 로
		// 담기 때문이다. 그 값을 그대로 날짜로 읽으면 내일이 되어 증분이 400 으로 막혔다.
		worker.tryRun(insertInitialJob(), BUSINESS, "worker-A");

		LocalDate today = LocalDate.now(KST);
		assertThat(collectionEndDate()).as("확보한 마지막 날은 오늘이다 — 내일이 아니다").isEqualTo(today);

		String jobId = accept(SyncType.INCREMENTAL).jobIds().get(0);

		assertThat(rangeStartDateOf(jobId))
				.as("겹치는 하루를 포함해 오늘부터 다시 묻는다")
				.isEqualTo(today);
	}

	@Test
	@DisplayName("증분이 끝나면 수집 지점이 전진한다 — 다음 증분이 같은 구간을 다시 보지 않는다")
	void incrementalAdvancesTheWatermark() {
		worker.tryRun(insertInitialJob(), BUSINESS, "worker-A");

		LocalDate pushedBack = LocalDate.now(KST).minusMonths(CollectionRange.MAX_MONTHS);
		setCollectionEndAt(pushedBack);

		worker.tryRun(accept(SyncType.INCREMENTAL).jobIds().get(0), BUSINESS, "worker-B");

		assertThat(collectionEndDate())
				.as("완전 수집이면 지점이 Job 범위 끝으로 간다")
				.isAfter(pushedBack);
	}

	// ── 개설일 (V20 · OI-029) ───────────────────────────────────

	@Test
	@DisplayName("수집이 계좌 개설일을 저장한다 (BE-005 · V20 · OI-029)")
	void collectionStoresTheOpeningDate() {
		worker.tryRun(insertInitialJob(), BUSINESS, "worker-A");

		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_account"
				+ " WHERE business_id = ? AND opened_at IS NOT NULL", Integer.class, BUSINESS))
				.as("제공자가 준 개설일이 버려지지 않는다").isPositive();
	}

	@Test
	@DisplayName("V20 이전에 만들어진 계좌의 개설일을 다음 수집이 채운다 — backfill 하지 않는 대신이다")
	void nextCollectionFillsTheMissingOpeningDate() {
		worker.tryRun(insertInitialJob(), BUSINESS, "worker-A");

		// V20 이전에 만들어진 행의 상태를 그대로 만든다. insertMissing 은 DO NOTHING 이라
		// 이 행들은 그 경로로 다시 오지 않는다.
		jdbc.update("UPDATE financial.financial_account SET opened_at = NULL WHERE business_id = ?",
				BUSINESS);

		setCollectionEndAt(LocalDate.now(KST).minusMonths(CollectionRange.MAX_MONTHS));
		worker.tryRun(accept(SyncType.INCREMENTAL).jobIds().get(0), BUSINESS, "worker-B");

		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_account"
				+ " WHERE business_id = ? AND opened_at IS NULL", Integer.class, BUSINESS))
				.as("채우지 않으면 NO_SOURCE_DATA 가 영영 나오지 않는다").isZero();
	}

	// ── 보조 ────────────────────────────────────────────────────

	private SyncJobIntake.IntakeResult accept(SyncType type) {
		return intake.accept(new SyncJobIntake.IntakeCommand(
				BUSINESS, type, null, UUID.randomUUID().toString(), "req-" + UUID.randomUUID()));
	}

	/** 최초 수집 Job 하나. 접수 경로를 거치지 않는 이유는 여기서 볼 것이 증분이기 때문이다. */
	private String insertInitialJob() {
		SyncJobWriteEntity job = SyncJobWriteEntity.queued(
				PublicId.generate(PublicId.Prefix.JOB).value(), BUSINESS, dataSourceId, STORE,
				SyncType.INITIAL, SyncTrigger.USER,
				new OperationScope("INITIAL_SYNC:ds_" + dataSourceId),
				UUID.randomUUID().toString(),
				SyncRequestHash.of(SyncType.INITIAL,
						List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE))),
				"req-" + UUID.randomUUID(),
				CollectionRange.initial(LocalDate.now(KST)), Instant.now());
		return transaction.execute(status -> jobs.save(job)).publicId();
	}

	private long insertDataSource() {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("""
				INSERT INTO financial.data_source
				  (business_id, source_type, connection_status, is_mock, public_id,
				   provides_item_level_sales, provider, seed_version, store_id, created_at, updated_at)
				VALUES (?, 'BANK_ACCOUNT', 'CONNECTED', true, ?, false, 'MOCK', '1.0.0', ?, now(), now())
				""", BUSINESS, publicId, STORE);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	/**
	 * 수집이 끝났을 때 운영이 실제로 넣는 값으로 맞춘다 — 구간 끝은 <b>exclusive</b> 다
	 * ({@code SyncJobWriteEntity.endOfDay()} = 그 날 + 1일 0시).
	 *
	 * <p>예전에는 여기서 {@code date.atStartOfDay} 를 넣었다. 운영이 쓰지 않는 값이라
	 * 하루가 밀리는 버그가 테스트를 그대로 통과했다 (S15P21A308-472).
	 */
	private void setCollectionEndAt(LocalDate lastCollectedDate) {
		jdbc.update("UPDATE financial.data_source SET collection_end_at = ? WHERE data_source_id = ?",
				lastCollectedDate.plusDays(1).atStartOfDay(KST).toOffsetDateTime(), dataSourceId);
	}

	/** 저장은 exclusive 다. 운영이 읽는 것과 같은 규칙으로 "확보한 마지막 날" 을 본다. */
	private LocalDate collectionEndDate() {
		Instant value = jdbc.queryForObject(
				"SELECT collection_end_at FROM financial.data_source WHERE data_source_id = ?",
				Instant.class, dataSourceId);
		return CollectionRange.lastCollectedDate(value, KST);
	}

	private LocalDate rangeStartDateOf(String jobId) {
		Instant value = jdbc.queryForObject(
				"SELECT range_start_at FROM financial.sync_job WHERE public_id = ?",
				Instant.class, jobId);
		return value == null ? null : LocalDate.ofInstant(value, KST);
	}

	private String jobTypeOf(String jobId) {
		return jdbc.queryForObject("SELECT job_type FROM financial.sync_job WHERE public_id = ?",
				String.class, jobId);
	}

	private long duplicateCountOf(String jobId) {
		return jdbc.queryForObject("SELECT duplicate_count FROM financial.sync_job"
				+ " WHERE public_id = ?", Long.class, jobId);
	}

	private int count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM financial." + table
				+ " WHERE business_id = ?", Integer.class, BUSINESS);
	}

	/** 완료 기준이 건수와 따로 적은 값이다. 금액은 원 단위 정수다. */
	private long cashFlowTotal() {
		return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", Long.class, BUSINESS);
	}
}
