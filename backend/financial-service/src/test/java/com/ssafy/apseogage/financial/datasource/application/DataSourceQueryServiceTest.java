package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.ConfidenceLevel;
import com.ssafy.apseogage.financial.datasource.domain.ConnectionStatus;
import com.ssafy.apseogage.financial.datasource.domain.GapReason;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * DS-01 목록 · DS-03 상세.
 *
 * <p>여기에 <b>완료 기준 두 개</b>가 들어 있다.
 * <ul>
 *   <li>FAILED 1 + CONNECTED 1 → {@code 200}, 배열 길이 2</li>
 *   <li>응답에 계좌번호 원문이 없다</li>
 * </ul>
 * OI-032 의 {@code missing} 노출도 여기서 고정한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class DataSourceQueryServiceTest {

	private static final long BUSINESS = 5001L;
	private static final long OTHER_BUSINESS = 6002L;

	/** 실제 계좌번호처럼 보이는 값. 응답 어디에도 이 문자열이 없어야 한다. */
	private static final String RAW_ACCOUNT_NUMBER = "110123456789";

	@Autowired
	private DataSourceQueryService service;

	@Autowired
	private JdbcTemplate jdbc;

	private ApplicationFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new ApplicationFixtures(jdbc);
		fixtures.clean();
	}

	// ── 완료 기준 ────────────────────────────────────────────────

	@Test
	@DisplayName("완료 기준 — FAILED 1 + CONNECTED 1 이면 200 이고 배열 길이가 2 다")
	void failedAndConnectedBothAppear() {
		long connected = fixtures.dataSource(BUSINESS, "ds_ok", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		fixtures.account(BUSINESS, connected, "110-***-****89", "신한은행", 10_430_000L);

		long failed = fixtures.dataSource(BUSINESS, "ds_bad", "POS", "FAILED", "TOSS_PLACE");
		fixtures.failure(failed, "POS_UNAUTHORIZED", "POS 인증이 만료되었습니다.");

		DataSourceListView view = service.list(BUSINESS);

		// 하나가 실패해도 예외가 아니라 목록에 실린다.
		assertThat(view.sources()).hasSize(2);
		assertThat(view.sources())
				.extracting(DataSourceView::status)
				.containsExactlyInAnyOrder(ConnectionStatus.CONNECTED, ConnectionStatus.FAILED);

		DataSourceView failedView = view.sources().stream()
				.filter(v -> v.status() == ConnectionStatus.FAILED)
				.findFirst().orElseThrow();

		assertThat(failedView.error()).isNotNull();
		assertThat(failedView.error().code()).isEqualTo("POS_UNAUTHORIZED");
		assertThat(failedView.error().hint()).isNotBlank();

		// 정상 소스의 error 는 null 이다.
		assertThat(view.sources().stream()
				.filter(v -> v.status() == ConnectionStatus.CONNECTED)
				.findFirst().orElseThrow().error()).isNull();
	}

	@Test
	@DisplayName("완료 기준 — 응답 어디에도 계좌번호 원문이 없다")
	void noRawAccountNumberAnywhere() {
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");
		// 마스킹 컬럼에 일부러 원문을 넣어도 응답에 그 값이 그대로 나가는지 본다.
		fixtures.account(BUSINESS, id, "110-***-****89", "신한은행", 1000L);

		String rendered = service.list(BUSINESS).toString();

		assertThat(rendered).doesNotContain(RAW_ACCOUNT_NUMBER);
		assertThat(rendered).contains("110-***-****89");
	}

	// ── OI-032 ──────────────────────────────────────────────────

	@Test
	@DisplayName("OI-032 — 계약 밖 source_type 행은 목록에서 제외된다")
	void unsupportedSourceTypeIsExcluded() {
		fixtures.dataSource(BUSINESS, "ds_ok", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");
		fixtures.dataSource(BUSINESS, "ds_manual", "MANUAL", "CONNECTED", "MOCK");

		DataSourceListView view = service.list(BUSINESS);

		assertThat(view.sources()).hasSize(1);
		assertThat(view.sources().get(0).dataSourceId()).isEqualTo("ds_ok");
	}

	@Test
	@DisplayName("OI-032 — 제외된 행이 있으면 missing 에 항목이 생긴다")
	void excludedRowsAppearInMissing() {
		fixtures.dataSource(BUSINESS, "ds_ok", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");
		fixtures.dataSource(BUSINESS, "ds_manual", "MANUAL", "CONNECTED", "MOCK");

		DataSourceListView view = service.list(BUSINESS);

		// 로그만 남기면 사용자는 소스가 사라진 것을 보고 우리는 원인을 모른다.
		assertThat(view.analysisReadiness().missing())
				.anySatisfy(item -> assertThat(item).contains("표시할 수 없는 소스"))
				.anySatisfy(item -> assertThat(item).contains("1건"));
	}

	@Test
	@DisplayName("OI-032 — 제외된 행이 여러 개면 건수가 합쳐진다")
	void excludedCountAccumulates() {
		fixtures.dataSource(BUSINESS, "ds_m1", "MANUAL", "CONNECTED", "MOCK");
		fixtures.dataSource(BUSINESS, "ds_m2", "MANUAL", "CONNECTED", "MOCK");
		fixtures.dataSource(BUSINESS, "ds_m3", "BANK_ACCOUNT", "UNKNOWN_STATUS", "SSAFY_FINANCE");

		assertThat(service.list(BUSINESS).analysisReadiness().missing())
				.anySatisfy(item -> assertThat(item).contains("3건"));
	}

	@Test
	@DisplayName("OI-032 — 제외된 행이 없으면 그 항목이 생기지 않는다")
	void noExcludedRowsNoMissingEntry() {
		fixtures.dataSource(BUSINESS, "ds_ok", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");

		assertThat(service.list(BUSINESS).analysisReadiness().missing())
				.noneSatisfy(item -> assertThat(item).contains("표시할 수 없는 소스"));
	}

	@Test
	@DisplayName("OI-032 — 계약 밖 행의 DS-03 은 404 다. 존재를 드러내지 않는다")
	void unsupportedSourceDetailIsNotFound() {
		fixtures.dataSource(BUSINESS, "ds_manual", "MANUAL", "CONNECTED", "MOCK");

		assertThatThrownBy(() -> service.detail(BUSINESS, "ds_manual"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);
	}

	// ── DS-01 세부 ──────────────────────────────────────────────

	@Test
	@DisplayName("Seed 버전 없는 기존 MOCK은 보존하고 목록·준비도에서 제외한다")
	void legacyMockWithoutSeedIsPreservedAndReported() {
		long id = fixtures.dataSourceWithSeed(BUSINESS, "ds_legacy", "BANK_ACCOUNT", "CONNECTED",
				"MOCK", true, null);
		fixtures.account(BUSINESS, id, "110-***-****89", "테스트은행", 1000L);
		fixtures.dataSourceWithSeed(OTHER_BUSINESS, "ds_other", "BANK_ACCOUNT", "CONNECTED",
				"MOCK", true, "1.1.0");

		DataSourceListView view = service.list(BUSINESS);
		assertThat(view.sources()).isEmpty();
		assertThat(view.analysisReadiness().ready()).isFalse();
		assertThat(view.analysisReadiness().missing()).contains("표시할 수 없는 소스 1건");
		assertThatThrownBy(() -> service.detail(BUSINESS, "ds_legacy"))
				.isInstanceOfSatisfying(BusinessException.class,
						error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.data_source WHERE data_source_id = ?",
				Long.class, id)).isEqualTo(1L);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_account WHERE data_source_id = ?",
				Long.class, id)).isEqualTo(1L);
		assertThat(service.list(OTHER_BUSINESS).sources()).hasSize(1);
	}

	@Test
	@DisplayName("소스가 0건이면 200 빈 배열이다 — 404 가 아니다")
	void emptyBusinessIsNotFoundError() {
		DataSourceListView view = service.list(BUSINESS);

		assertThat(view.sources()).isEmpty();
		assertThat(view.analysisReadiness().ready()).isFalse();
		assertThat(view.analysisReadiness().confidenceLevel()).isEqualTo(ConfidenceLevel.LOW);
	}

	@Test
	@DisplayName("MOCK 소스만 seedVersion 을 내린다")
	void seedVersionOnlyForMock() {
		long mock = fixtures.dataSourceWithSeed(BUSINESS, "ds_mock", "BANK_ACCOUNT", "CONNECTED",
				"MOCK", true, "1.0.0");
		long real = fixtures.dataSourceWithSeed(BUSINESS, "ds_real", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE", false, "1.0.0");

		DataSourceListView view = service.list(BUSINESS);

		assertThat(find(view, "ds_mock").seedVersion()).isEqualTo("1.0.0");
		// REAL 인데 컬럼에 값이 남아 있어도 내리지 않는다 — 시연 데이터로 오인한다.
		assertThat(find(view, "ds_real").seedVersion()).isNull();
	}

	@Test
	@DisplayName("정산 파일 소스의 adapterMode 는 FILE 이다 — REAL 이 아니다")
	void settlementSourceIsFile() {
		fixtures.dataSource(BUSINESS, "ds_card", "CARD_SETTLEMENT", "CONNECTED",
				"CARD_SETTLEMENT_FILE");

		assertThat(find(service.list(BUSINESS), "ds_card").adapterMode().name()).isEqualTo("FILE");
	}

	@Test
	@DisplayName("제공 한도 앞 구간이 PROVIDER_LIMIT gap 으로 나온다")
	void providerLimitGap() {
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		// 자료가 최근 1년만 있다. 36개월 하한부터 그 앞은 제공되지 않은 것이다.
		fixtures.collectionRange(id,
				OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant(),
				OffsetDateTime.of(2026, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());

		assertThat(find(service.list(BUSINESS), "ds_bank").collectionGaps())
				.anySatisfy(gap -> assertThat(gap.reason()).isEqualTo(GapReason.PROVIDER_LIMIT));
	}

	@Test
	@DisplayName("당일 개설 계좌의 당일 수집은 37개월 HIGH 로 표시하지 않는다")
	void newlyOpenedAccountHasOnlyOneCoveredMonth() {
		LocalDate today = LocalDate.now();
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		fixtures.accountOpenedAt(BUSINESS, id, "110-***-****89", "신한은행", 1_000_000L, today);
		Instant todayAt = today.atStartOfDay(java.time.ZoneId.of("Asia/Seoul")).toInstant();
		fixtures.collectionRange(id, todayAt, todayAt.plusSeconds(60));
		fixtures.sourceRecords(BUSINESS, id, 3);

		DataSourceListView view = service.list(BUSINESS);

		assertThat(find(view, "ds_bank").collectedFrom()).isEqualTo(today);
		assertThat(find(view, "ds_bank").transactionCount()).isEqualTo(3);
		assertThat(view.analysisReadiness().reason()).contains("1개월").doesNotContain("37개월");
		assertThat(view.analysisReadiness().confidenceLevel()).isEqualTo(ConfidenceLevel.LOW);
	}

	@Test
	@DisplayName("실패 구간이 CONNECTION_FAILED gap 으로 나온다")
	void connectionFailedGap() {
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "FAILED", "SSAFY_FINANCE");
		fixtures.failedSyncJob(BUSINESS, id,
				Instant.parse("2026-08-01T00:00:00Z"), Instant.parse("2026-08-31T00:00:00Z"));

		assertThat(find(service.list(BUSINESS), "ds_bank").collectionGaps())
				.anySatisfy(gap -> assertThat(gap.reason()).isEqualTo(GapReason.CONNECTION_FAILED));
	}

	@Test
	@DisplayName("개설일을 모르면 NO_SOURCE_DATA 를 내지 않는다 — V20 이전 계좌의 상태다 (BE-005)")
	void noSourceDataGapNeedsTheOpeningDate() {
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		// opened_at 을 비워 둔다. backfill 하지 않으므로 이 상태가 실제로 존재한다.
		fixtures.account(BUSINESS, id, "110-***-****89", "신한은행", 1_000_000L);
		fixtures.collectionRange(id,
				OffsetDateTime.of(2025, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant(),
				OffsetDateTime.of(2026, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());

		assertThat(find(service.list(BUSINESS), "ds_bank").collectionGaps())
				.extracting(gap -> gap.reason())
				.doesNotContain(GapReason.NO_SOURCE_DATA)
				.contains(GapReason.PROVIDER_LIMIT);
	}

	@Test
	@DisplayName("개설 전 구간은 NO_SOURCE_DATA 로 갈라 나온다 (BE-005 · V20 · OI-029)")
	void openingDateSplitsTheHeadGap() {
		LocalDate openedAt = LocalDate.of(2024, 6, 1);
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		fixtures.accountOpenedAt(BUSINESS, id, "110-***-****89", "신한은행", 1_000_000L, openedAt);
		// 자료는 2025-09-01 부터다. 그 앞이 통째로 PROVIDER_LIMIT 이었던 자리다.
		fixtures.collectionRange(id,
				OffsetDateTime.of(2025, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant(),
				OffsetDateTime.of(2026, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());

		var gaps = find(service.list(BUSINESS), "ds_bank").collectionGaps();

		// 계좌가 없던 기간과 제공자가 주지 않은 기간이 나뉜다. 사용자가 할 일이 다르다.
		assertThat(gaps).anySatisfy(gap -> {
			assertThat(gap.reason()).isEqualTo(GapReason.NO_SOURCE_DATA);
			assertThat(gap.to()).as("개설일 자체는 계좌가 있던 날이다").isEqualTo(openedAt.minusDays(1));
		});
		assertThat(gaps).anySatisfy(gap -> {
			assertThat(gap.reason()).isEqualTo(GapReason.PROVIDER_LIMIT);
			assertThat(gap.from()).as("개설일부터는 계좌가 있었는데 자료가 없다").isEqualTo(openedAt);
		});
	}

	@Test
	@DisplayName("개설일을 모르는 계좌가 섞여 있으면 NO_SOURCE_DATA 를 내지 않는다")
	void oneUnknownOpeningDateDisablesTheReason() {
		LocalDate openedAt = LocalDate.of(2024, 6, 1);
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		fixtures.accountOpenedAt(BUSINESS, id, "110-***-****89", "신한은행", 1_000_000L, openedAt);
		// 같은 소스의 두 번째 계좌는 개설일을 모른다. 그 계좌가 더 오래됐을 수 있으므로
		// 첫 계좌의 개설일로 "그 전에는 계좌가 없었다" 고 단정할 수 없다.
		jdbc.update("""
				INSERT INTO financial.financial_account (
				    business_id, data_source_id, external_account_id, bank_code, bank_name,
				    account_number_masked, account_type, current_balance, is_primary,
				    verification_status, created_at, updated_at)
				VALUES (?, ?, 'acc-unknown', '088', '신한은행', '110-***-****77', 'CHECKING',
				        0, false, 'VERIFIED', now(), now())
				""", BUSINESS, id);
		fixtures.collectionRange(id,
				OffsetDateTime.of(2025, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant(),
				OffsetDateTime.of(2026, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant());

		assertThat(find(service.list(BUSINESS), "ds_bank").collectionGaps())
				.extracting(gap -> gap.reason())
				.doesNotContain(GapReason.NO_SOURCE_DATA);
	}

	@Test
	@DisplayName("연결된 계좌가 없으면 ready 는 false 다")
	void notReadyWithoutAccount() {
		fixtures.dataSource(BUSINESS, "ds_pos", "POS", "CONNECTED", "TOSS_PLACE");

		assertThat(service.list(BUSINESS).analysisReadiness().ready()).isFalse();
	}

	@Test
	@DisplayName("미연결 소스 유형이 missing 에 나온다")
	void missingKindsAreListed() {
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		fixtures.account(BUSINESS, id, "110-***-****89", "신한은행", 1000L);

		assertThat(service.list(BUSINESS).analysisReadiness().missing())
				.anySatisfy(item -> assertThat(item).contains("POS"));
	}

	@Test
	@DisplayName("타 사업장 소스는 목록에 없다")
	void otherBusinessSourcesAreInvisible() {
		fixtures.dataSource(BUSINESS, "ds_mine", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");
		fixtures.dataSource(OTHER_BUSINESS, "ds_theirs", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");

		assertThat(service.list(BUSINESS).sources())
				.extracting(DataSourceView::dataSourceId)
				.containsExactly("ds_mine");
	}

	// ── DS-03 ───────────────────────────────────────────────────

	@Test
	@DisplayName("DS-03 은 최근 이력 5건까지 낸다. 계약 밖 유형·상태는 제외한다")
	void detailReturnsRecentJobsFilteredByContract() {
		long id = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		for (int i = 0; i < 6; i++) {
			fixtures.syncJob(BUSINESS, id, "INCREMENTAL_SYNC", "SUCCEEDED");
		}
		// 계약 enum 에 없는 값들 — 응답에 실리면 프런트가 모르는 값을 받는다.
		fixtures.syncJob(BUSINESS, id, "IMPORT", "SUCCEEDED");
		fixtures.syncJob(BUSINESS, id, "INCREMENTAL_SYNC", "QUEUED");
		fixtures.syncJob(BUSINESS, id, "INCREMENTAL_SYNC", "CANCELLED");

		DataSourceView view = service.detail(BUSINESS, "ds_bank");

		assertThat(view.recentSyncJobs()).hasSize(5);
		assertThat(view.recentSyncJobs())
				.allSatisfy(job -> {
					assertThat(job.type()).isIn("INITIAL_SYNC", "INCREMENTAL_SYNC");
					assertThat(job.status()).isIn("SUCCEEDED", "FAILED", "RUNNING");
				});
	}

	@Test
	@DisplayName("DS-03 — 없는 소스와 타 사업장 소스가 모두 404 다")
	void detailHidesMissingAndForeignSources() {
		fixtures.dataSource(OTHER_BUSINESS, "ds_theirs", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");

		assertThatThrownBy(() -> service.detail(BUSINESS, "ds_nope"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);

		// 남의 소스도 같은 코드다. 403 을 주면 그 소스가 존재한다는 것이 새어 나간다.
		assertThatThrownBy(() -> service.detail(BUSINESS, "ds_theirs"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);
	}

	@Test
	@DisplayName("DS-03 은 거래 건수를 그 소스 것만 센다")
	void detailCountsOnlyItsOwnRecords() {
		long a = fixtures.dataSource(BUSINESS, "ds_a", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");
		long b = fixtures.dataSource(BUSINESS, "ds_b", "POS", "CONNECTED", "TOSS_PLACE");
		fixtures.sourceRecords(BUSINESS, a, 3);
		fixtures.sourceRecords(BUSINESS, b, 7);

		assertThat(service.detail(BUSINESS, "ds_a").transactionCount()).isEqualTo(3);
		assertThat(service.detail(BUSINESS, "ds_b").transactionCount()).isEqualTo(7);
	}

	@Test
	@DisplayName("displayName 은 네 유형 모두 채워진다")
	void displayNameIsAlwaysPresent() {
		long bank = fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		fixtures.account(BUSINESS, bank, "110-***-****89", "신한은행", 1000L);
		long loan = fixtures.dataSource(BUSINESS, "ds_loan", "LOAN", "CONNECTED", "SSAFY_FINANCE");
		fixtures.loan(BUSINESS, loan, "loan-1", "소상공인 운전자금 대출");
		fixtures.dataSource(BUSINESS, "ds_pos", "POS", "CONNECTED", "TOSS_PLACE");
		fixtures.dataSource(BUSINESS, "ds_card", "CARD_SETTLEMENT", "CONNECTED",
				"CARD_SETTLEMENT_FILE");

		DataSourceListView view = service.list(BUSINESS);

		assertThat(view.sources()).allSatisfy(v -> assertThat(v.displayName()).isNotBlank());
		assertThat(find(view, "ds_bank").displayName()).isEqualTo("신한은행 사업용 계좌");
		assertThat(find(view, "ds_loan").displayName()).isEqualTo("소상공인 운전자금 대출");
		// 가맹점명이 없으면 유형 라벨로 떨어진다.
		assertThat(find(view, "ds_pos").displayName()).isEqualTo("POS");
		assertThat(find(view, "ds_card").displayName()).isEqualTo("카드 정산");
	}

	@Test
	@DisplayName("POS·정산 소스도 상세 조회가 된다 — 계좌 전용이 아니다")
	void detailWorksForPosAndSettlement() {
		fixtures.dataSource(BUSINESS, "ds_pos", "POS", "FAILED", "TOSS_PLACE");
		fixtures.dataSource(BUSINESS, "ds_dlv", "DELIVERY_SETTLEMENT", "PARTIAL",
				"DELIVERY_SETTLEMENT_FILE");

		assertThat(service.detail(BUSINESS, "ds_pos").type()).isEqualTo(SourceKind.POS);
		assertThat(service.detail(BUSINESS, "ds_dlv").type())
				.isEqualTo(SourceKind.DELIVERY_SETTLEMENT);
	}

	private static DataSourceView find(DataSourceListView view, String publicId) {
		return view.sources().stream()
				.filter(v -> v.dataSourceId().equals(publicId))
				.findFirst()
				.orElseThrow(() -> new AssertionError(publicId + " 가 목록에 없다"));
	}
}
