package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.Coverage;
import com.ssafy.apseogage.financial.twin.domain.RevenueForecaster.SalesDay;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.infrastructure.BaselineInputReader;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 사용자 POS 파일도 기본 예상 매출의 "확인된 날" 출처다 (FR-DATA-005 — 표준 파일로 전체 흐름).
 *
 * <p>고치기 전에는 시드 원본 문서와 대조한 날만 확인된 날이라, 파일로만 매출을 올린 매장은
 * 기간과 상관없이 {@code revenueCoverage=INCOMPLETE} 였다 (2026-09-25 운영 싸피커피).
 * Spec {@code docs/specs/2026-09-25-pos-file-revenue-coverage.md}.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class PosFileRevenueCoverageTest {

	@Autowired BaselineInputReader reader;
	@Autowired JdbcTemplate jdbc;

	static final long BUSINESS = 925040;
	static final long STORE = 925041;

	/** 2026-09-15 KST 정오. 오늘(09-15)은 판정에 들어가지 않고 어제까지 빈 날이 없어야 한다. */
	static final Instant AS_OF = Instant.parse("2026-09-15T03:00:00Z");
	static final LocalDate YESTERDAY = LocalDate.of(2026, 9, 14);
	static final String LOADED = "2026-09-14T09:00:00+09:00";

	long source;

	@BeforeEach void setUp() {
		clean();
		source = jdbc.queryForObject("""
				INSERT INTO financial.data_source
				(business_id,store_id,source_type,connection_status,provider,is_mock,provides_item_level_sales,public_id,created_at,updated_at)
				VALUES (?,?,'POS','CONNECTED','TOSS_PLACE',false,false,?,now(),now()) RETURNING data_source_id
				""", Long.class, BUSINESS, STORE, PublicId.generate(PublicId.Prefix.DATA_SOURCE).value());
	}

	@AfterEach void clean() {
		jdbc.update("DELETE FROM financial.pos_daily_sales WHERE business_id=?", BUSINESS);
		jdbc.update("DELETE FROM financial.source_record WHERE business_id=?", BUSINESS);
		jdbc.update("DELETE FROM financial.import_file WHERE business_id=?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id=?", BUSINESS);
	}

	// --- 정상 흐름 ---

	@Test void aUserFileOfNinetyDaysOrMoreMakesRevenueKnown() {
		long file = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		rows(file, YESTERDAY.minusDays(119), YESTERDAY, false);

		var input = read();

		assertThat(input.revenueCoverage()).isEqualTo(Coverage.AVAILABLE);
		assertThat(input.salesDays()).hasSize(120).allMatch(SalesDay::complete);
		assertThat(input.limitations()).doesNotContain("POS_FILE_GAP_ASSUMED_CLOSED");
	}

	/** 7일 내내 장사하지 않는다 — 파일 기간 안의 빈 월요일은 휴무다. */
	@Test void missingDaysInsideTheFileAreClosedDays() {
		long file = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		rows(file, YESTERDAY.minusDays(119), YESTERDAY, true);

		var input = read();

		assertThat(input.revenueCoverage()).isEqualTo(Coverage.AVAILABLE);
		assertThat(input.limitations()).contains("POS_FILE_GAP_ASSUMED_CLOSED");
		var mondays = input.salesDays().stream().filter(d -> innerMonday(d.date())).toList();
		assertThat(mondays).isNotEmpty().allSatisfy(d -> {
			assertThat(d.open()).isFalse();
			assertThat(d.revenue()).isZero();
			assertThat(d.complete()).isTrue();
			assertThat(d.knownAt()).isEqualTo(Instant.parse("2026-09-14T00:00:00Z"));
		});
		assertThat(input.posObservations()).noneMatch(p -> innerMonday(p.date()));
	}

	@Test void twoAdjacentFilesTogetherCoverTheHistory() {
		long older = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		long newer = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		rows(older, YESTERDAY.minusDays(119), YESTERDAY.minusDays(30), false);
		rows(newer, YESTERDAY.minusDays(29), YESTERDAY, false);

		assertThat(read().revenueCoverage()).isEqualTo(Coverage.AVAILABLE);
	}

	// --- 실패 흐름 ---

	/** 3개월 미만 자료를 확정값으로 표현하지 않는다 (FR-TWIN-008). */
	@Test void aShortFileStaysIncomplete() {
		long file = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		rows(file, YESTERDAY.minusDays(59), YESTERDAY, false);

		assertThat(read().revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
	}

	/** 파일이 끝난 뒤 오늘까지의 날은 파일 기간 밖이다 — 휴무로 채우지 않는다. */
	@Test void daysAfterTheFileEndsAreUnknown() {
		long file = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		rows(file, YESTERDAY.minusDays(124), YESTERDAY.minusDays(5), false);

		var input = read();

		assertThat(input.revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
		assertThat(input.salesDays()).noneMatch(d -> d.date().isAfter(YESTERDAY.minusDays(5)));
	}

	/** 오류 행이 있는 파일은 기간을 보증하지 않는다 — 오류로 빠진 날이 휴무로 둔갑하면 안 된다. */
	@Test void aFileWithInvalidRowsDoesNotFillItsGaps() {
		long file = file("USER_FILE", "SUCCEEDED", 1, LOADED);
		rows(file, YESTERDAY.minusDays(119), YESTERDAY, true);

		var input = read();

		assertThat(input.revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
		assertThat(input.salesDays()).noneMatch(d -> innerMonday(d.date()));
		assertThat(input.salesDays()).allMatch(SalesDay::complete);
	}

	@Test void anUnfinishedImportIsNotEvidence() {
		long file = file("USER_FILE", "VALIDATED", 0, null);
		rows(file, YESTERDAY.minusDays(119), YESTERDAY, false);

		var input = read();

		assertThat(input.revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
		assertThat(input.salesDays()).noneMatch(SalesDay::complete);
	}

	/** asOf 이후에 끝난 적재는 그 시점에 알 수 없던 진술이다. */
	@Test void anImportCompletedAfterAsOfIsNotEvidence() {
		long file = file("USER_FILE", "SUCCEEDED", 0, "2026-09-16T09:00:00+09:00");
		rows(file, YESTERDAY.minusDays(119), YESTERDAY, false);

		assertThat(read().revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
	}

	// --- Edge Case ---

	@Test void aGapBetweenTwoFilesIsUnknown() {
		long older = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		long newer = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		rows(older, YESTERDAY.minusDays(119), YESTERDAY.minusDays(33), false);
		rows(newer, YESTERDAY.minusDays(29), YESTERDAY, false);

		var input = read();

		assertThat(input.revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
		assertThat(input.limitations()).doesNotContain("POS_FILE_GAP_ASSUMED_CLOSED");
	}

	/** 값이 충돌해 정규화에서 빠진 날은 원본 행이 있다 — 휴무가 아니다. */
	@Test void aConflictingDayIsNotFilledAsClosed() {
		long file = file("USER_FILE", "SUCCEEDED", 0, LOADED);
		rows(file, YESTERDAY.minusDays(119), YESTERDAY, false);
		long other = jdbc.queryForObject("""
				INSERT INTO financial.data_source
				(business_id,store_id,source_type,connection_status,provider,is_mock,provides_item_level_sales,public_id,created_at,updated_at)
				VALUES (?,?,'POS','CONNECTED','TOSS_PLACE',false,false,?,now(),now()) RETURNING data_source_id
				""", Long.class, BUSINESS, STORE, PublicId.generate(PublicId.Prefix.DATA_SOURCE).value());
		LocalDate conflict = YESTERDAY.minusDays(10);
		row(other, null, conflict, 1);

		var input = read();

		assertThat(input.limitations()).contains("AMBIGUOUS_DUPLICATE_POS_DAY_CHANNEL");
		assertThat(input.salesDays()).noneMatch(d -> d.date().equals(conflict));
		assertThat(input.revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
	}

	/** TEST_FIXTURE 는 시드 원본 대조가 판정한다. 원본 문서가 없으면 이전과 같이 확인된 날이 없다. */
	@Test void testFixtureFilesKeepTheSeedVerificationPath() {
		long file = file("TEST_FIXTURE", "SUCCEEDED", 0, LOADED);
		rows(file, YESTERDAY.minusDays(119), YESTERDAY, true);

		var input = read();

		assertThat(input.revenueCoverage()).isEqualTo(Coverage.INCOMPLETE);
		assertThat(input.salesDays()).noneMatch(SalesDay::complete);
		assertThat(input.limitations()).doesNotContain("POS_FILE_GAP_ASSUMED_CLOSED");
	}

	/** rows(..., skipMondays) 가 비운 날 — 120일 파일(05-18~09-14)의 양 끝 월요일은 행이 있다. */
	private static boolean innerMonday(LocalDate date) {
		return date.getDayOfWeek() == DayOfWeek.MONDAY && date.isAfter(YESTERDAY.minusDays(119)) && date.isBefore(YESTERDAY);
	}

	private BaselineInput read() {
		return reader.read(-1L, new TwinScope(BUSINESS, STORE), AS_OF, 0L, false);
	}

	private long file(String provenance, String status, int invalidRows, String completedAt) {
		boolean fixture = "TEST_FIXTURE".equals(provenance);
		return jdbc.queryForObject("""
				INSERT INTO financial.import_file
				(file_type,original_file_name,storage_location,file_hash,total_row_count,valid_row_count,invalid_row_count,
				status,uploaded_at,completed_at,created_at,updated_at,business_id,data_source_id,store_id,public_id,
				provenance_kind,dataset_version,manifest_hash)
				VALUES ('POS_SALES','pos-sales.csv','imports/test/pos-sales.csv',?,0,0,?,?,now(),?::timestamptz,now(),now(),?,?,?,?,?,?,?)
				RETURNING import_file_id
				""", Long.class, UUID.randomUUID().toString(), invalidRows, status, completedAt, BUSINESS, source, STORE,
				"imp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 26), provenance,
				fixture ? "2.2.20260925" : null, fixture ? "a".repeat(64) : null);
	}

	/**
	 * {@code from}~{@code to} 하루 한 행(CARD). {@code skipMondays} 면 기간 <b>안쪽</b> 월요일 행을 넣지 않는다.
	 * 첫 날·마지막 날은 파일 기간을 정하므로 남긴다 (YESTERDAY 2026-09-14 가 월요일이다).
	 */
	private void rows(long file, LocalDate from, LocalDate to, boolean skipMondays) {
		for (var date = from; !date.isAfter(to); date = date.plusDays(1)) {
			if (skipMondays && date.getDayOfWeek() == DayOfWeek.MONDAY && !date.equals(from) && !date.equals(to)) continue;
			row(source, file, date, 0);
		}
	}

	private void row(long dataSource, Long file, LocalDate date, long extra) {
		long record = jdbc.queryForObject("""
				INSERT INTO financial.source_record
				(data_source_id,business_id,source_fingerprint,record_type,received_at,record_status,created_at,updated_at,import_file_id,store_id)
				VALUES (?,?,?,'POS_SALE',?::timestamptz,'NORMALIZED',?::timestamptz,?::timestamptz,?,?) RETURNING source_record_id
				""", Long.class, dataSource, BUSINESS, UUID.randomUUID().toString(), LOADED, LOADED, LOADED, file, STORE);
		long net = 1_500_000 + extra;
		jdbc.update("""
				INSERT INTO financial.pos_daily_sales
				(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,cancel_amount,refund_amount,net_sales_amount,
				order_count,created_at,updated_at,business_id,data_source_id,source_record_id,store_id)
				VALUES (?,?,true,'CARD',?,0,0,?,100,?::timestamptz,?::timestamptz,?,?,?,?)
				""", date, date.getDayOfWeek().name(), net, net, LOADED, LOADED, BUSINESS, dataSource, record, STORE);
	}
}
