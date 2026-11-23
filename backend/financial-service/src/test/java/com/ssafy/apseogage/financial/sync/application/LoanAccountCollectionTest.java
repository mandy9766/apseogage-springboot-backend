package com.ssafy.apseogage.financial.sync.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.NormalizedLoanAccount;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.twin.infrastructure.DebtBalanceReader;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.SyncRequestHash;
import com.ssafy.apseogage.financial.sync.domain.SyncTrigger;
import com.ssafy.apseogage.financial.sync.domain.SyncType;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
 * 부채 적재를 워커 본문으로 끝까지 돌린다 (BE-006 · FR-DATA-020).
 *
 * <p>MOCK 어댑터를 그대로 쓴다 — 별도 스텁을 끼우면 "우리 코드가 제공자 응답을 어떻게
 * 다루는가" 가 아니라 스텁 동작을 보게 된다. Seed 1.0.0 에 부채 1건이 있다
 * ({@code seed-loan-01}, 소상공인 운전자금 대출).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class LoanAccountCollectionTest {

	private static final long BUSINESS = 9410L;
	private static final long STORE = 9411L;

	@Autowired
	private SyncJobWorker worker;

	@Autowired
	private SyncJobWriteRepository jobs;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	private long loanSourceId;

	@MockitoSpyBean(name = "mockFinancialAccountPort")
	private FinancialAccountPort provider;

	@Test
	void workerLosingItsAttemptDuringFetchCannotPublishLoanSnapshot() {
		String job = insertQueued();
		org.mockito.Mockito.doAnswer(invocation -> {
			jdbc.update("UPDATE financial.sync_job SET worker_id='worker-new', attempt_no=attempt_no+1 WHERE public_id=?", job);
			return List.of(loan("late-loan", 9_000_000));
		}).when(provider).fetchLoanAccounts(org.mockito.ArgumentMatchers.eq(BUSINESS), org.mockito.ArgumentMatchers.any());

		worker.tryRun(job, BUSINESS, "worker-old");

		assertThat(currentDebt()).isZero();
		assertThat(count("loan_account")).isZero();
		assertThat(jdbc.queryForObject("SELECT last_success_at FROM financial.data_source WHERE data_source_id=?",
				Instant.class, loanSourceId)).isNull();
	}

	@Test
	void secondRowWriteFailureRollsBackWholeSnapshot() {
		Instant first = Instant.parse("2026-09-21T00:00:00Z");
		collect(List.of(loan("loan-A", 1_000_000)), first);
		assertThatThrownBy(() -> collect(List.of(loan("loan-A", 500_000), loan("x".repeat(256), 1)),
				first.plusSeconds(1))).isInstanceOf(RuntimeException.class);
		assertThat(currentDebt()).isEqualTo(1_000_000L);
		assertThat(count("loan_account")).isEqualTo(1);
	}

	@Autowired private LoanAccountCollector collector;
	@Autowired private DebtBalanceReader debt;

	@Test
	void successfulEmptySnapshotRemovesCurrentDebtButPreservesHistory() {
		Instant first = Instant.parse("2026-09-21T00:00:00Z");
		collect(List.of(loan("loan-A", 1_000_000)), first);
		assertThat(currentDebt()).isEqualTo(1_000_000L);

		collect(List.of(), first.plusSeconds(1));

		assertThat(currentDebt()).isZero();
		assertThat(count("loan_account")).isEqualTo(1);
	}

	@Test
	void missingLoanIsExcludedAndLaterReappearingLoanKeepsItsHistoryRow() {
		Instant first = Instant.parse("2026-09-21T00:00:00Z");
		collect(List.of(loan("loan-A", 1_000_000), loan("loan-B", 2_000_000)), first);
		collect(List.of(loan("loan-B", 1_500_000)), first.plusSeconds(1));
		assertThat(currentDebt()).isEqualTo(1_500_000L);
		collect(List.of(loan("loan-A", 500_000)), first.plusSeconds(2));
		assertThat(currentDebt()).isEqualTo(500_000L);
		assertThat(count("loan_account")).isEqualTo(2);
	}

	@Test
	void staleEmptyAndStaleNonemptySnapshotsCannotReplaceNewerMembership() {
		Instant first = Instant.parse("2026-09-21T00:00:00Z");
		collect(List.of(loan("loan-A", 1_000_000)), first.plusSeconds(2));
		collect(List.of(), first.plusSeconds(1));
		assertThat(currentDebt()).isEqualTo(1_000_000L);
		collect(List.of(), first.plusSeconds(3));
		collect(List.of(loan("loan-new-stale", 9_000_000)), first);
		assertThat(currentDebt()).isZero();
		assertThat(count("loan_account")).isEqualTo(1);
	}

	@Test
	void emptySnapshotDoesNotRemoveAnotherSourcesDebt() {
		Instant first = Instant.parse("2026-09-21T00:00:00Z");
		collect(List.of(loan("loan-A", 1_000_000)), first);
		loanSourceId = insertLoanSource();
		collect(List.of(loan("loan-B", 2_000_000)), first);

		collect(List.of(), first.plusSeconds(1));

		assertThat(currentDebt()).isEqualTo(1_000_000L);
		assertThat(count("loan_account")).isEqualTo(2);
	}

	@Test
	void failedProviderSnapshotPreservesCurrentDebt() {
		Instant first = Instant.parse("2026-09-21T00:00:00Z");
		collect(List.of(loan("loan-A", 1_000_000)), first);
		org.mockito.Mockito.doThrow(new IllegalStateException("partial provider failure"))
				.when(provider).fetchLoanAccounts(org.mockito.ArgumentMatchers.eq(BUSINESS), org.mockito.ArgumentMatchers.any());
		String job = insertQueued();
		worker.tryRun(job, BUSINESS, "worker-failed");
		assertThat(currentDebt()).isEqualTo(1_000_000L);
		assertThat(jdbc.queryForObject("SELECT status FROM financial.sync_job WHERE public_id=?", String.class, job))
				.isEqualTo("FAILED");
	}

	private long currentDebt() {
		return debt.read(TwinScope.shared(BUSINESS)).total();
	}

	private void collect(List<NormalizedLoanAccount> provided,
			Instant fetchedAt) {
		collector.collect(BUSINESS, loanSourceId, provided, fetchedAt, fetchedAt);
	}

	private NormalizedLoanAccount loan(String id, long amount) {
		return new NormalizedLoanAccount(BUSINESS,
				ProviderCode.MOCK, id, id, amount,
				null, null, null, null, null, null);
	}

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.loan_account WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.sync_job WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.financial_account WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", BUSINESS);
		loanSourceId = insertLoanSource();
	}

	@Test
	@DisplayName("부채 계정을 적재한다 — 이 서비스에서 loan_account 에 쓰는 첫 코드다")
	void collectsLoanAccounts() {
		assertThat(worker.tryRun(insertQueued(), BUSINESS, "worker-A")).isTrue();

		List<Map<String, Object>> rows = jdbc.queryForList(
				"SELECT * FROM financial.loan_account WHERE business_id = ?", BUSINESS);
		assertThat(rows).as("Seed 의 부채 1건이 적재됐다").hasSize(1);

		Map<String, Object> loan = rows.get(0);
		assertThat(loan.get("outstanding_balance")).isNotNull();
		assertThat(loan.get("product_name")).isNotNull();
		assertThat(loan.get("external_loan_id")).isNotNull();
		assertThat(loan.get("data_source_id")).isEqualTo(loanSourceId);
		assertThat(loan.get("last_synced_at")).as("조회 시각이 찍힌다").isNotNull();
	}

	@Test
	@DisplayName("부채는 현금성 계좌와 같은 테이블에 담기지 않는다 (FR-DATA-020 · BR-031)")
	void debtIsNotStoredAsCashAccount() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");

		assertThat(count("financial_account"))
				.as("대출 수집이 현금 계좌를 만들지 않는다")
				.isZero();
		assertThat(count("loan_account")).isPositive();
	}

	@Test
	@DisplayName("제공자가 주지 않는 값은 NULL 이다 — 0 이나 추정으로 채우지 않는다")
	void unknownColumnsStayNull() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");

		Map<String, Object> loan = jdbc.queryForList(
				"SELECT * FROM financial.loan_account WHERE business_id = ?", BUSINESS).get(0);

		// NormalizedLoanAccount 에 필드 자체가 없다. 어댑터가 주지 않는다.
		assertThat(loan.get("rate_type")).isNull();
		assertThat(loan.get("remaining_months")).isNull();
		assertThat(loan.get("prepayment_fee_rate")).isNull();
		// 대출의 매장 귀속을 정한 문서가 없다. NULL(사업자 공용)이 임의 기본값이다.
		assertThat(loan.get("store_id")).isNull();
	}

	@Test
	@DisplayName("같은 대출을 다시 수집해도 행이 늘지 않는다 — 막는 것은 V1 의 loan_account_external_loan_uq 다")
	void recollectingDoesNotDuplicate() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");
		int afterFirst = count("loan_account");

		worker.tryRun(insertQueued(), BUSINESS, "worker-B");

		assertThat(count("loan_account")).isEqualTo(afterFirst);
	}

	@Test
	@DisplayName("수집 지점이 시점으로 전진한다 — 구간은 NULL 로 남는다")
	void advancesCollectionEndAtWithoutRange() {
		String jobId = insertQueued();

		// 대출 Job 은 구간이 없다. 시점 조회라 물어본 구간이 없기 때문이다.
		assertThat(jdbc.queryForObject("SELECT range_start_at FROM financial.sync_job"
				+ " WHERE public_id = ?", Instant.class, jobId)).isNull();
		assertThat(jdbc.queryForObject("SELECT range_end_at FROM financial.sync_job"
				+ " WHERE public_id = ?", Instant.class, jobId)).isNull();

		worker.tryRun(jobId, BUSINESS, "worker-A");

		// 전진하지 않으면 SyncJobIntake 의 증분 필터에서 대출 소스가 영영 빠진다.
		assertThat(jdbc.queryForObject("SELECT collection_end_at FROM financial.data_source"
				+ " WHERE data_source_id = ?", Instant.class, loanSourceId)).isNotNull();
		// 시작점은 밀지 않는다. "이 날부터 확보했다" 는 구간이 없다.
		assertThat(jdbc.queryForObject("SELECT collection_start_at FROM financial.data_source"
				+ " WHERE data_source_id = ?", Instant.class, loanSourceId)).isNull();
		assertThat(jdbc.queryForObject("SELECT connection_status FROM financial.data_source"
				+ " WHERE data_source_id = ?", String.class, loanSourceId)).isEqualTo("CONNECTED");
	}

	@Test
	@DisplayName("stage_progress 가 슬라이스가 아니라 대출 기록이다 — fetched 0 이 실패와 갈린다")
	void stageProgressCarriesLoanCounts() {
		String jobId = insertQueued();
		worker.tryRun(jobId, BUSINESS, "worker-A");

		// jsonb 연산자로 읽는다. ::text 는 PostgreSQL 이 공백을 넣어 포맷에 기대게 된다.
		assertThat(jdbc.queryForObject("SELECT stage_progress->>'kind' FROM financial.sync_job"
				+ " WHERE public_id = ?", String.class, jobId)).isEqualTo("LOAN");
		assertThat(jdbc.queryForObject("SELECT stage_progress->>'fetched' FROM financial.sync_job"
				+ " WHERE public_id = ?", String.class, jobId)).isEqualTo("1");
		assertThat(jdbc.queryForObject("SELECT processed_count FROM financial.sync_job"
				+ " WHERE public_id = ?", Long.class, jobId)).isEqualTo(1L);
		assertThat(jdbc.queryForObject("SELECT status FROM financial.sync_job WHERE public_id = ?",
				String.class, jobId)).isEqualTo("SUCCEEDED");
	}

	// ── 보조 ────────────────────────────────────────────────────

	private long insertLoanSource() {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("""
				INSERT INTO financial.data_source
				  (business_id, source_type, connection_status, is_mock, public_id,
				   provides_item_level_sales, provider, seed_version, store_id, created_at, updated_at)
				VALUES (?, 'LOAN', 'CONNECTED', true, ?, false, 'MOCK', '1.0.0', ?, now(), now())
				""", BUSINESS, publicId, STORE);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	private String insertQueued() {
		SyncJobWriteEntity job = SyncJobWriteEntity.queued(
				PublicId.generate(PublicId.Prefix.JOB).value(), BUSINESS, loanSourceId, STORE,
				SyncType.INITIAL, SyncTrigger.USER,
				new OperationScope("INITIAL_SYNC:ds_" + loanSourceId),
				UUID.randomUUID().toString(),
				SyncRequestHash.of(SyncType.INITIAL,
						List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE))),
				"req-" + UUID.randomUUID(),
				// 부채 Job 은 구간이 없다 (SyncJobIntake.rangeFor 가 LOAN 에서 null 을 낸다).
				null, Instant.now());
		return transaction.execute(status -> jobs.save(job)).publicId();
	}

	private int count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM financial." + table
				+ " WHERE business_id = ?", Integer.class, BUSINESS);
	}
}
