package com.ssafy.apseogage.financial.datasource.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@link DataSourceListLoader} — 매핑 검증 + <b>N+1 부재</b> 고정.
 *
 * <p>{@code ddl-auto: validate} 라서 이 테스트가 뜨는 것만으로 엔티티 매핑이 실제 DDL 과
 * 맞는다는 뜻이다 — 어긋나면 컨텍스트 기동에서 실패한다.
 */
@SpringBootTest(properties = {
		// 실행된 JDBC statement 수를 세려면 통계를 켜야 한다. 운영에는 켜지 않는다.
		"spring.jpa.properties.hibernate.generate_statistics=true"
})
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class DataSourceListLoaderTest {

	private static final long BUSINESS = 1001L;
	private static final long OTHER_BUSINESS = 2002L;

	@Autowired
	private DataSourceListLoader loader;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private DataSourceFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new DataSourceFixtures(jdbc);
		fixtures.clean();
	}

	// ── 매핑·격리 ───────────────────────────────────────────────

	@Test
	@DisplayName("소스와 딸린 행을 모두 읽는다")
	void loadsSourcesWithRelatedRows() {
		long bank = fixtures.insertDataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE", false);
		fixtures.insertFinancialAccount(BUSINESS, bank, "110-***-****89", "신한은행", null, 10_430_000L);
		fixtures.insertSourceRecords(BUSINESS, bank, 3);

		long loan = fixtures.insertDataSource(BUSINESS, "ds_loan", "LOAN", "CONNECTED",
				"SSAFY_FINANCE", false);
		fixtures.insertLoanAccount(BUSINESS, loan, "loan-1", "소상공인 운전자금 대출");

		DataSourceListLoader.Rows rows = loader.load(BUSINESS);

		assertThat(rows.sources()).hasSize(2);
		assertThat(rows.accountsBySource(bank)).hasSize(1);
		assertThat(rows.accountsBySource(bank).get(0).currentBalance()).isEqualTo(10_430_000L);
		assertThat(rows.recordCountBySource(bank)).isEqualTo(3);
		assertThat(rows.loansBySource(loan)).hasSize(1);
		assertThat(rows.loansBySource(loan).get(0).externalLoanId()).isEqualTo("loan-1");
	}

	@Test
	@DisplayName("POS·정산 소스도 그대로 읽는다 — 계좌 전용이 아니다")
	void loadsPosAndSettlementSources() {
		fixtures.insertDataSource(BUSINESS, "ds_pos", "POS", "FAILED", "TOSS_PLACE", false);
		fixtures.insertDataSource(BUSINESS, "ds_card", "CARD_SETTLEMENT", "CONNECTED",
				"CARD_SETTLEMENT_FILE", false);
		fixtures.insertDataSource(BUSINESS, "ds_dlv", "DELIVERY_SETTLEMENT", "PARTIAL",
				"DELIVERY_SETTLEMENT_FILE", false);

		DataSourceListLoader.Rows rows = loader.load(BUSINESS);

		assertThat(rows.sources())
				.extracting(DataSourceEntity::sourceType)
				.containsExactlyInAnyOrder("POS", "CARD_SETTLEMENT", "DELIVERY_SETTLEMENT");
	}

	@Test
	@DisplayName("타 사업장 행은 하나도 섞이지 않는다")
	void otherBusinessRowsAreInvisible() {
		long mine = fixtures.insertDataSource(BUSINESS, "ds_mine", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE", false);
		fixtures.insertFinancialAccount(BUSINESS, mine, "110-***-****89", "신한은행", null, 1000L);
		fixtures.insertSourceRecords(BUSINESS, mine, 2);

		long theirs = fixtures.insertDataSource(OTHER_BUSINESS, "ds_theirs", "BANK_ACCOUNT",
				"CONNECTED", "SSAFY_FINANCE", false);
		fixtures.insertFinancialAccount(OTHER_BUSINESS, theirs, "222-***-****11", "국민은행", null, 9999L);
		fixtures.insertSourceRecords(OTHER_BUSINESS, theirs, 50);

		DataSourceListLoader.Rows rows = loader.load(BUSINESS);

		assertThat(rows.sources()).extracting(DataSourceEntity::publicId).containsExactly("ds_mine");
		assertThat(rows.accountsBySource(theirs)).isEmpty();
		// 남의 거래 건수가 우리 집계에 새어 들어오지 않는다.
		assertThat(rows.recordCountBySource(theirs)).isZero();
		assertThat(rows.recordCountBySource(mine)).isEqualTo(2);
	}

	@Test
	@DisplayName("소스가 없으면 빈 결과다 — 404 가 아니다")
	void emptyBusinessYieldsEmptyRows() {
		DataSourceListLoader.Rows rows = loader.load(BUSINESS);

		assertThat(rows.sources()).isEmpty();
		assertThat(rows.recordCountBySource(1L)).isZero();
	}

	@Test
	@DisplayName("거래가 한 건도 없는 소스의 건수는 0 이다 — null 이 아니다")
	void sourceWithoutRecordsCountsZero() {
		long id = fixtures.insertDataSource(BUSINESS, "ds_empty", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE", false);

		assertThat(loader.load(BUSINESS).recordCountBySource(id)).isZero();
	}

	@Test
	@DisplayName("실패 Job 이 소스별로 묶인다 — collectionGaps 근거")
	void failedJobsAreGroupedBySource() {
		long a = fixtures.insertDataSource(BUSINESS, "ds_a", "BANK_ACCOUNT", "FAILED",
				"SSAFY_FINANCE", false);
		long b = fixtures.insertDataSource(BUSINESS, "ds_b", "POS", "CONNECTED", "TOSS_PLACE", false);
		fixtures.insertFailedSyncJob(BUSINESS, a,
				Instant.parse("2026-08-01T00:00:00Z"), Instant.parse("2026-08-31T00:00:00Z"));

		DataSourceListLoader.Rows rows = loader.load(BUSINESS);

		assertThat(rows.failedJobsBySource(a)).hasSize(1);
		assertThat(rows.failedJobsBySource(b)).isEmpty();
	}

	// ── N+1 ─────────────────────────────────────────────────────

	@Test
	@DisplayName("쿼리 수가 소스 개수에 비례하지 않는다 — 소스 1개와 20개가 같다")
	void queryCountDoesNotGrowWithSourceCount() {
		long withOne = countStatements(() -> {
			fixtures.clean();
			seedSources(1);
			return loader.load(BUSINESS);
		});

		long withTwenty = countStatements(() -> {
			fixtures.clean();
			seedSources(20);
			return loader.load(BUSINESS);
		});

		// 소스가 20배로 늘어도 쿼리 수는 같아야 한다. 하나라도 늘면 N+1 이다.
		assertThat(withTwenty)
				.as("소스 1개일 때 %d개, 20개일 때 %d개 — 소스 수에 비례하면 N+1 이다", withOne, withTwenty)
				.isEqualTo(withOne);

		// 실제 값도 못 박는다.
		//
		// ┌─ 이 숫자를 고치려는 사람에게 ────────────────────────────────────┐
		// │ 5는 임의의 값이 아니라 "사업장당 한 번씩" 이라는 규칙의 결과다.  │
		// │   ① data_source  ② financial_account  ③ loan_account            │
		// │   ④ 실패한 sync_job  ⑤ source_record 건수                       │
		// │                                                                  │
		// │ 이 값을 늘리려면 먼저 "소스 수에 비례하지 않는가" 를 확인하고,   │
		// │ 아래 목록에 늘어난 쿼리와 그것이 사업장당 한 번인 이유를 적어라. │
		// │ 이유를 적을 수 없으면 그 쿼리는 N+1 이다 — 숫자만 고치지 마라.   │
		// └──────────────────────────────────────────────────────────────────┘
		assertThat(withOne).as("소스·계좌·대출·실패Job·건수 다섯 번").isEqualTo(5);
	}

	@Test
	@DisplayName("소스가 없으면 뒤따르는 네 쿼리를 아예 부르지 않는다")
	void emptyBusinessRunsOnlyOneQuery() {
		long statements = countStatements(() -> {
			fixtures.clean();
			return loader.load(BUSINESS);
		});

		assertThat(statements).isEqualTo(1);
	}

	/**
	 * Hibernate 통계로 실제 준비된 JDBC statement 수를 센다.
	 *
	 * <p>로그를 세는 방법도 있지만 형식에 의존하고, 쿼리 카운터를 직접 붙이면 프록시가
	 * 한 겹 더 생긴다. {@code Statistics#getPrepareStatementCount} 는 Hibernate 가 실제로
	 * DB 에 보낸 횟수라 우리가 세고 싶은 값 그 자체다.
	 *
	 * <p>{@code fixtures} 준비 SQL 은 {@code JdbcTemplate} 이 직접 실행해 Hibernate 를
	 * 거치지 않으므로 이 카운터에 잡히지 않는다 — 그래서 준비 작업을 람다 안에 넣고
	 * 직전에 통계를 초기화해도 안전하다.
	 */
	private long countStatements(Runnable0 action) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		action.run();
		statistics.clear();
		long before = statistics.getPrepareStatementCount();
		loader.load(BUSINESS);
		return statistics.getPrepareStatementCount() - before;
	}

	private void seedSources(int count) {
		for (int i = 0; i < count; i++) {
			long id = fixtures.insertDataSource(BUSINESS,
					DataSourceFixtures.uniquePublicId("ds_"), "BANK_ACCOUNT", "CONNECTED",
					"SSAFY_FINANCE", false);
			fixtures.insertFinancialAccount(BUSINESS, id, "110-***-****" + i, "신한은행", null, 1000L + i);
			fixtures.insertSourceRecords(BUSINESS, id, 2);
			fixtures.insertFailedSyncJob(BUSINESS, id,
					Instant.parse("2026-08-01T00:00:00Z"), Instant.parse("2026-08-31T00:00:00Z"));
		}
	}

	@FunctionalInterface
	private interface Runnable0 {
		Object get();

		default void run() {
			get();
		}
	}
}
