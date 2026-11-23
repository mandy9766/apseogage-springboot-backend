package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.twin.application.TwinSnapshotService;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 부채 잔액의 <b>0 과 "모른다" 를 가른다</b> (BE-006 · FR-DATA-020 · BR-031).
 *
 * <p>이 구분이 이 티켓의 핵심이다. BE-018 이 {@code debt_balance} 를 NULL 로 둔 이유가
 * "0 으로 채우면 빚이 없다로 읽힌다" 였는데, 적재 코드가 생기면 <b>진짜 0</b> 이 나올 수
 * 있다. 둘이 응답에서 갈리지 않으면 같은 함정이 반대 방향으로 반복된다.
 *
 * <ul>
 *   <li>부채 소스 없음 → {@code debtBalance} 키 자체가 없고 {@code limitations} 가 말한다</li>
 *   <li>부채 소스 있고 0건 → {@code debtBalance = 0}, 그 줄은 붙지 않는다</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class DebtBalanceTest {

	private static final long BUSINESS = 9420L;
	private static final long OTHER_BUSINESS = 9421L;

	@Autowired
	private TwinVersionWriter writer;

	@Autowired
	private TwinSnapshotService service;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void setUp() {
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			jdbc.update("DELETE FROM financial.financial_twin_baseline"
					+ " WHERE twin_version_id IN (SELECT v.twin_version_id"
					+ " FROM financial.financial_twin_version v"
					+ " JOIN financial.financial_twin t ON t.financial_twin_id = v.financial_twin_id"
					+ " WHERE t.business_id = ?)", business);
			jdbc.update("DELETE FROM financial.financial_twin_cash_flow"
					+ " WHERE twin_version_id IN (SELECT v.twin_version_id"
					+ " FROM financial.financial_twin_version v"
					+ " JOIN financial.financial_twin t ON t.financial_twin_id = v.financial_twin_id"
					+ " WHERE t.business_id = ?)", business);
			jdbc.update("DELETE FROM financial.financial_twin_version"
					+ " WHERE financial_twin_id IN (SELECT financial_twin_id"
					+ " FROM financial.financial_twin WHERE business_id = ?)", business);
			jdbc.update("DELETE FROM financial.financial_twin WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.loan_account WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", business);
		}
	}

	@Test
	@DisplayName("부채 소스가 없으면 NULL 이다 — 0 이 아니라 모른다는 뜻이다")
	void debtBalanceIsNullWhenNoLoanSourceConnected() {
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtBalance()).isNull();
		assertThat(snapshot.limitations())
				.as("키가 없는 이유를 문장이 말한다. Simulation 은 우리 javadoc 을 볼 수 없다")
				.anyMatch(l -> l.contains("연결된 부채 소스가 없어"));
	}

	@Test
	@DisplayName("부채 소스가 있고 부채가 0건이면 0 이다 — 확인했고 없다는 뜻이다")
	void debtBalanceIsZeroWhenLoanSourceHasNoDebt() {
		insertLoanSource(BUSINESS);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtBalance()).isZero();
		assertThat(snapshot.limitations())
				.as("0 은 근거가 있는 값이라 미제공 사유가 붙지 않는다")
				.noneMatch(l -> l.contains("연결된 부채 소스가 없어"));
	}

	@Test
	@DisplayName("부채 합계는 loan_account 의 합이다 — 현금과 상계하지 않는다 (BR-031)")
	void debtBalanceSumsLoanAccountsWithoutNettingCash() {
		long sourceId = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, sourceId, "loan-1", 28_400_000L);
		insertLoan(BUSINESS, sourceId, "loan-2", 1_600_000L);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtBalance()).isEqualTo(30_000_000L);
		// 현금은 부채를 뺀 값이 아니다. 두 숫자가 각자 남는다.
		assertThat(snapshot.currentCashBalance()).isZero();
	}

	@Test
	@DisplayName("타 사업장의 부채를 세지 않는다 (NFR-007)")
	void otherBusinessDebtIsNotCounted() {
		long ours = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, ours, "ours-1", 1_000_000L);
		long theirs = insertLoanSource(OTHER_BUSINESS);
		insertLoan(OTHER_BUSINESS, theirs, "theirs-1", 99_000_000L);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtBalance()).isEqualTo(1_000_000L);
	}

	@Test
	@DisplayName("연결을 끊은 소스의 부채는 근거로 치지 않는다")
	void disconnectedSourceIsNotEvidence() {
		long sourceId = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, sourceId, "loan-1", 5_000_000L);
		jdbc.update("UPDATE financial.data_source SET connection_status = 'DISCONNECTED'"
				+ " WHERE data_source_id = ?", sourceId);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		// 끊긴 소스의 마지막 값을 현재 부채로 계속 보고하면 갚았는지 알 수 없는 숫자가 남는다.
		assertThat(snapshot.debtBalance()).isNull();
		assertThat(snapshot.limitations()).anyMatch(l -> l.contains("연결된 부채 소스가 없어"));
	}

	@Test
	@DisplayName("버전에 고정된다 — 나중에 부채가 바뀌어도 과거 버전은 그대로다 (FR-TWIN-004)")
	void debtBalanceIsFrozenPerVersion() {
		long sourceId = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, sourceId, "loan-1", 28_400_000L);
		var first = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		jdbc.update("UPDATE financial.loan_account SET outstanding_balance = ?"
				+ " WHERE business_id = ? AND external_loan_id = 'loan-1'", 27_000_000L, BUSINESS);
		var second = writer.create(TwinScope.shared(BUSINESS), "INCREMENTAL_SYNC");

		assertThat(service.find(BUSINESS, null, first.versionNo()).orElseThrow().debtBalance())
				.as("과거 버전은 현재 원본을 다시 읽지 않는다")
				.isEqualTo(28_400_000L);
		assertThat(service.find(BUSINESS, null, second.versionNo()).orElseThrow().debtBalance())
				.isEqualTo(27_000_000L);
	}

	@Test
	@DisplayName("debtSchedule 이 버전에 고정된다 — 현재 loan_account 를 다시 읽지 않는다")
	void debtScheduleIsFrozenPerVersion() {
		long sourceId = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, sourceId, "loan-1", 28_400_000L);
		var first = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		jdbc.update("UPDATE financial.loan_account SET outstanding_balance = ?, product_name = ?"
				+ " WHERE business_id = ? AND external_loan_id = 'loan-1'",
				27_000_000L, "이름이 바뀐 대출", BUSINESS);

		var snapshot = service.find(BUSINESS, null, first.versionNo()).orElseThrow();
		assertThat(snapshot.debtSchedule()).hasSize(1);
		assertThat(snapshot.debtSchedule().get(0).outstandingBalance()).isEqualTo(28_400_000L);
		assertThat(snapshot.debtSchedule().get(0).productName()).isEqualTo("테스트 대출");
	}

	@Test
	@DisplayName("debtBalance 와 debtSchedule 의 합이 같다 — 같은 스냅샷에서 나온다")
	void debtBalanceEqualsScheduleSum() {
		long sourceId = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, sourceId, "loan-1", 28_400_000L);
		insertLoan(BUSINESS, sourceId, "loan-2", 1_600_000L);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		long sum = snapshot.debtSchedule().stream()
				.mapToLong(l -> l.outstandingBalance()).sum();
		assertThat(snapshot.debtBalance())
				.as("합계와 내역이 따로 계산되면 어긋날 수 있다. 같은 Debt 하나에서 나온다")
				.isEqualTo(sum);
	}

	@Test
	@DisplayName("부채 소스가 없으면 debtSchedule 키도 없다 — 빈 배열이 아니다")
	void debtScheduleIsAbsentWhenNoEvidence() {
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtSchedule())
				.as("빈 배열로 내면 '부채가 없다' 로 읽힌다")
				.isNull();
	}

	@Test
	@DisplayName("소스는 있고 부채가 0건이면 빈 배열이고 그 뜻을 limitations 가 말한다")
	void emptyScheduleCarriesReason() {
		insertLoanSource(BUSINESS);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtSchedule()).isEmpty();
		assertThat(snapshot.limitations()).anyMatch(l -> l.contains("확인한 결과 0건"));
	}

	@Test
	@DisplayName("스냅샷이 없는 구버전은 키를 내지 않고 사유를 싣는다 — 409 로 막지 않는다")
	void versionWithoutSnapshotOmitsScheduleWithoutRejecting() {
		long sourceId = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, sourceId, "loan-1", 5_000_000L);
		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");

		// V16 이전에 만들어진 버전의 상태를 그대로 만든다 — 합계는 있고 내역이 없다.
		jdbc.update("UPDATE financial.financial_twin_version SET debt_snapshot = NULL"
				+ " WHERE twin_version_id = ?", created.twinVersionId());

		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.debtBalance()).isEqualTo(5_000_000L);
		assertThat(snapshot.debtSchedule()).isNull();
		assertThat(snapshot.limitations()).anyMatch(l -> l.contains("부채 구성 내역이 기록되지 않았"));
	}

	@Test
	@DisplayName("원금·이자 분리를 내지 않는 사유가 언제나 실린다")
	void principalInterestSplitIsNotProvided() {
		long sourceId = insertLoanSource(BUSINESS);
		insertLoan(BUSINESS, sourceId, "loan-1", 5_000_000L);

		var created = writer.create(TwinScope.shared(BUSINESS), "INITIAL_SYNC");
		var snapshot = service.find(BUSINESS, null, created.versionNo()).orElseThrow();

		assertThat(snapshot.limitations()).anyMatch(l -> l.contains("원금·이자 분리"));
	}

	// ── 보조 ────────────────────────────────────────────────────

	private long insertLoanSource(long business) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("""
				INSERT INTO financial.data_source
				  (business_id, source_type, connection_status, is_mock, public_id,
				   provides_item_level_sales, provider, created_at, updated_at)
				VALUES (?, 'LOAN', 'CONNECTED', true, ?, false, 'MOCK', now(), now())
				""", business, publicId);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	private void insertLoan(long business, long dataSourceId, String externalId, long balance) {
		jdbc.update("""
				INSERT INTO financial.loan_account
				  (business_id, data_source_id, external_loan_id, product_name,
				   outstanding_balance, last_synced_at, created_at, updated_at)
				VALUES (?, ?, ?, '테스트 대출', ?, now(), now(), now())
				""", business, dataSourceId, externalId, balance);
	}
}
