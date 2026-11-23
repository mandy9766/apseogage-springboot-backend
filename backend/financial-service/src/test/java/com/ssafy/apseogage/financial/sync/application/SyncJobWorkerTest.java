package com.ssafy.apseogage.financial.sync.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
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
 * 워커 본문을 <b>끝까지 실제로 돌린다.</b>
 *
 * <h2>이 테스트가 없어서 무엇을 놓쳤나</h2>
 * 리포지터리(lease)·읽기 모델·HTTP 접수는 덮었는데 {@code SyncJobWorker} 본문이 한 번도
 * 실행되지 않았다. 그래서 <b>아무도 {@code financial_account} 행을 만들지 않는다</b>는 사실이
 * 1271건을 통과한 뒤 로컬 구동에서야 드러났다. 순회할 계좌가 없어 수집이 영원히 0건이었다.
 *
 * <p>MOCK 어댑터를 그대로 쓴다 — 별도 스텁을 끼우면 "우리 코드가 제공자 응답을 어떻게 다루는가"
 * 가 아니라 스텁 동작을 보게 된다.
 */
@SpringBootTest(properties = "apseogage.integration.seed-version=1.1.0")
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SyncJobWorkerTest {

	private static final long BUSINESS = 9400L;
	private static final long STORE = 9401L;

	@Autowired
	private SyncJobWorker worker;

	@Autowired
	private SyncJobWriteRepository jobs;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;
	@Autowired private com.ssafy.apseogage.financial.datasource.infrastructure.BusinessCredentialCache credentialCache;

	@org.springframework.test.context.bean.override.mockito.MockitoSpyBean
	private com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort port;
	@org.springframework.test.context.bean.override.mockito.MockitoBean
	private com.ssafy.apseogage.financial.pattern.application.TransactionClassificationGateway classificationGateway;

    @Test void collectionNeverCallsAiOrCreatesRecurringCandidates() {
        String jobId = insertQueued();
        worker.tryRun(jobId, BUSINESS, "worker-A");
        assertThat(status(jobId)).isEqualTo("SUCCEEDED");
        assertThat(count("cash_flow_event")).isPositive();
        assertThat(count("recurring_pattern")).isZero();
        org.mockito.Mockito.verifyNoInteractions(classificationGateway);
    }
    @Test
    void syncLogsUseDurableRequestAndRestoreCaller() {
        String jobId = insertQueued();
        jdbc.update("update financial.sync_job set request_id='req-sync354' where public_id=?", jobId);
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(SyncJobWorker.class);
        var captured = new java.util.ArrayList<java.util.Map<String,String>>();
        var appender = new ch.qos.logback.core.AppenderBase<ch.qos.logback.classic.spi.ILoggingEvent>() {
            protected void append(ch.qos.logback.classic.spi.ILoggingEvent e) {
                captured.add(java.util.Map.copyOf(e.getMDCPropertyMap()));
            }
        };
        appender.start(); logger.addAppender(appender);
        org.slf4j.MDC.put("requestId", "unrelated");
        try {
            worker.tryRun(jobId, BUSINESS, "worker-A");
            assertThat(captured).isNotEmpty().allSatisfy(m -> {
                assertThat(m.get("requestId")).isEqualTo("req-sync354");
                assertThat(m.get("jobId")).isEqualTo(jobId);
            });
            assertThat(org.slf4j.MDC.get("requestId")).isEqualTo("unrelated");
        } finally { logger.detachAppender(appender); org.slf4j.MDC.clear(); }
    }
	private long dataSourceId;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.account_verification WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.provider_business_identity WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.recurring_pattern_event WHERE recurring_pattern_id IN (SELECT recurring_pattern_id FROM financial.recurring_pattern WHERE business_id=?)", BUSINESS);
		jdbc.update("DELETE FROM financial.recurring_pattern WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.sync_job WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.financial_account WHERE business_id = ?", BUSINESS);
		// loan_account 가 data_source 를 FK 로 잡는다. 먼저 지우지 않으면 아래가 막힌다.
		jdbc.update("DELETE FROM financial.loan_account WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", BUSINESS);
		dataSourceId = insertDataSource();
	}

	@Test
	@DisplayName("워커가 계좌를 만들고 거래를 쌓는다 — 계좌 행이 없어도 수집이 된다")
	void createsAccountsAndCollectsTransactions() {
		String jobId = insertQueued();

		assertThat(worker.tryRun(jobId, BUSINESS, "worker-A")).isTrue();

		// 이게 이번에 고친 것이다. DS-02 는 계좌 행을 만들지 않으므로 수집이 만들어야 한다.
		assertThat(count("financial_account")).as("제공자가 준 계좌가 저장됐다").isPositive();
		assertThat(count("source_record")).as("거래 원본이 쌓였다").isPositive();
		assertThat(count("recurring_pattern")).as("반복 탐지는 분석 요청에서만 실행한다").isZero();
		assertThat(jdbc.queryForObject("""
			SELECT count(*) FROM financial.recurring_pattern_event e
			JOIN financial.recurring_pattern p ON p.recurring_pattern_id=e.recurring_pattern_id
			WHERE p.business_id=?
			""", Integer.class, BUSINESS)).isZero();

		assertThat(status(jobId)).isEqualTo("SUCCEEDED");
		assertThat(jdbc.queryForObject("SELECT processed_count FROM financial.sync_job"
				+ " WHERE public_id = ?", Long.class, jobId)).isPositive();
	}

	@Test
	@DisplayName("만든 계좌는 원문이 아니라 토큰과 마스킹만 갖는다")
	void storedAccountsCarryNoRawNumber() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");

		List<String> masked = jdbc.queryForList("SELECT account_number_masked"
				+ " FROM financial.financial_account WHERE business_id = ?", String.class, BUSINESS);
		assertThat(masked).isNotEmpty().allSatisfy(value -> assertThat(value).contains("*"));

		// 소유 확인은 DS-07·DS-08 의 일이다. 제공자 목록에 있다는 것이 소유 확인은 아니다.
		assertThat(jdbc.queryForList("SELECT verification_status FROM financial.financial_account"
				+ " WHERE business_id = ?", String.class, BUSINESS))
				.containsOnly("UNVERIFIED");
		// 사업장당 주거래는 하나뿐이라(financial_account_primary_uq) 수집이 찍지 않는다.
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_account"
				+ " WHERE business_id = ? AND is_primary", Integer.class, BUSINESS)).isZero();
	}

	@Test
	@DisplayName("같은 구간을 다시 수집해도 건수가 늘지 않는다 (FR-DATA-011)")
	void recollectingDoesNotGrowCounts() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");
		int accountsAfterFirst = count("financial_account");
		int recordsAfterFirst = count("source_record");

		String second = insertQueued();
		assertThat(worker.tryRun(second, BUSINESS, "worker-B")).isTrue();

		assertThat(count("financial_account")).isEqualTo(accountsAfterFirst);
		assertThat(count("source_record")).as("중복은 유니크가 흡수한다").isEqualTo(recordsAfterFirst);
		assertThat(jdbc.queryForObject("SELECT duplicate_count FROM financial.sync_job"
				+ " WHERE public_id = ?", Long.class, second))
				.as("중복으로 집계된다 — 조용히 사라지지 않는다").isPositive();
	}

	@Test
	@DisplayName("수집이 끝나면 수집 지점과 잔액이 반영된다")
	void reflectsCollectionPointAndBalance() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");

		assertThat(jdbc.queryForObject("SELECT collection_end_at IS NOT NULL"
				+ " FROM financial.data_source WHERE data_source_id = ?", Boolean.class, dataSourceId))
				.as("완전 수집이면 수집 지점이 전진한다").isTrue();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_account"
				+ " WHERE business_id = ? AND last_synced_at IS NOT NULL", Integer.class, BUSINESS))
				.as("잔액 갱신 시각이 찍힌다 — 멈춰 있으면 갱신 안 된 계좌를 판별할 수 있다")
				.isPositive();
	}

	@Test
	@DisplayName("오늘 개설한 단일 계좌의 완료 수집은 요청한 36개월이 아닌 개설일부터 기록한다")
	void newlyOpenedAccountDoesNotClaimRequestedHistory() {
		jdbc.update("UPDATE financial.data_source SET seed_version='1.1.0' WHERE data_source_id=?",dataSourceId);
		String jobId = insertQueued();
		LocalDate requestedFrom = jdbc.queryForObject("SELECT range_start_at FROM financial.sync_job WHERE public_id = ?",
				Instant.class, jobId).atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
		LocalDate openedAt = requestedFrom.plusMonths(36);
		org.mockito.Mockito.doAnswer(call -> {
			var original = (List<com.ssafy.apseogage.financial.integration.domain.NormalizedAccount>) call.callRealMethod();
			var account = original.get(0);
			return List.of(new com.ssafy.apseogage.financial.integration.domain.NormalizedAccount(
					account.businessId(), account.provider(), account.account(), account.bankCode(),
					account.bankName(), account.accountType(), account.currentBalance(), openedAt,
					account.lastTransactionAt(), account.currency()));
		}).when(port).fetchAccounts(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
		org.mockito.Mockito.doAnswer(call -> {
			var original = (com.ssafy.apseogage.financial.integration.domain.TransactionSlice) call.callRealMethod();
			var rows = original.transactionsAllowingPartial().stream().limit(3).map(tx ->
					new com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction(
							tx.businessId(), tx.provider(), tx.externalAccountId(), tx.externalRecordId(),
							openedAt.atStartOfDay().atOffset(java.time.ZoneOffset.ofHours(9)), tx.direction(),
							tx.amount(), tx.balanceAfter(), tx.description(), tx.counterpartyName(), tx.metadata()))
					.toList();
			return com.ssafy.apseogage.financial.integration.domain.TransactionSlice.complete(rows,
					new com.ssafy.apseogage.financial.integration.domain.CollectionWindow(
							requestedFrom, openedAt, openedAt, openedAt, rows.size()));
		}).when(port).fetchTransactions(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

		assertThat(worker.tryRun(jobId, BUSINESS, "worker-A")).isTrue();

		assertThat(status(jobId)).isEqualTo("SUCCEEDED");
		assertThat(count("source_record")).isEqualTo(3);
		assertThat(jdbc.queryForObject("SELECT range_start_at FROM financial.sync_job WHERE public_id = ?",
				Instant.class, jobId).atZone(ZoneId.of("Asia/Seoul")).toLocalDate()).isEqualTo(requestedFrom);
		assertThat(jdbc.queryForObject("SELECT collection_start_at FROM financial.data_source WHERE data_source_id = ?",
				Instant.class, dataSourceId).atZone(ZoneId.of("Asia/Seoul")).toLocalDate()).isEqualTo(openedAt);
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"false,CONNECTED", "true,CONNECTED", "false,FAILED", "true,CONNECTING"})
	void consumedRealOwnershipActivatesOnlySelectedAccount(boolean alreadyCollected, String sourceStatus) {
		org.mockito.Mockito.doReturn(com.ssafy.apseogage.financial.integration.domain.ProviderCode.SSAFY_FINANCE).when(port).provider();
		String businessPublicId = "biz_01K00000000000000000000000";
		credentialCache.put(businessPublicId, com.ssafy.apseogage.financial.integration.domain.SecretText.of("synthetic-local-only"));
		String token = "synthetic-owned-account";
		jdbc.update("INSERT INTO financial.provider_business_identity VALUES (?, ?, now() - interval '1 hour')",
				BUSINESS, businessPublicId);
		jdbc.update("UPDATE financial.data_source SET provider='SSAFY_FINANCE', is_mock=false, seed_version=null, credential_ref=? WHERE data_source_id=?",
				"ssafy-business:" + businessPublicId, dataSourceId);
		jdbc.update("UPDATE financial.data_source SET connection_status=? WHERE data_source_id=?", sourceStatus, dataSourceId);
		String identity = com.ssafy.apseogage.financial.integration.domain.AccountIdentity.of(
				com.ssafy.apseogage.financial.integration.domain.ProviderCode.SSAFY_FINANCE, "004", token);
		jdbc.update("""
			INSERT INTO financial.account_verification
			(business_id,data_source_id,public_id,requested_by_user_id,bank_code,account_number_masked,
			verification_method,verification_status,attempt_count,max_attempts,requested_at,expires_at,
			verified_at,used_at,created_at,updated_at,account_identity_hash,provider,adapter_mode)
			VALUES (?,? ,?,1,'004','***1234','ONE_WON','VERIFIED',1,3,now(),now()+interval '1 hour',
			now(),now(),now(),now(),?,'SSAFY_FINANCE','REAL')
			""", BUSINESS, dataSourceId, PublicId.generate(PublicId.Prefix.ACCOUNT_VERIFICATION).value(), identity);
		if (alreadyCollected) insertUnverifiedAccount(token);
		insertUnverifiedAccount("unselected-legacy-token");
		var selected = new com.ssafy.apseogage.financial.integration.domain.NormalizedAccount(
				BUSINESS, com.ssafy.apseogage.financial.integration.domain.ProviderCode.SSAFY_FINANCE,
				new com.ssafy.apseogage.financial.integration.domain.AccountRef(token, "***1234",
						com.ssafy.apseogage.financial.integration.domain.SecretText.of("synthetic")),
				"004", "test bank", com.ssafy.apseogage.financial.integration.domain.AccountType.CHECKING,
				1000000, LocalDate.now(), null, "KRW");
		org.mockito.Mockito.doReturn(List.of(selected)).when(port).fetchAccounts(
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
		org.mockito.Mockito.doReturn(com.ssafy.apseogage.financial.integration.domain.TransactionSlice.complete(
				List.of(), com.ssafy.apseogage.financial.integration.domain.CollectionWindow.empty(LocalDate.now(), LocalDate.now())))
				.when(port).fetchTransactions(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
						org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
		String jobId = insertQueued();
		assertThat(worker.tryRun(jobId, BUSINESS, "worker-ownership")).isTrue();
		assertThat(status(jobId)).isEqualTo("SUCCEEDED");
		assertThat(jdbc.queryForObject("SELECT verification_status FROM financial.financial_account WHERE data_source_id=? AND external_account_id=?",
				String.class, dataSourceId, token)).isEqualTo("VERIFIED");
		assertThat(jdbc.queryForObject("SELECT activated_at IS NOT NULL FROM financial.financial_account WHERE data_source_id=? AND external_account_id=?",
				Boolean.class, dataSourceId, token)).isTrue();
		assertThat(jdbc.queryForObject("SELECT verification_status FROM financial.financial_account WHERE data_source_id=? AND external_account_id='unselected-legacy-token'",
				String.class, dataSourceId)).isEqualTo("UNVERIFIED");
	}

	private void insertUnverifiedAccount(String token) {
		jdbc.update("""
			INSERT INTO financial.financial_account
			(business_id,data_source_id,external_account_id,bank_code,account_number_masked,
			current_balance,is_primary,verification_status,created_at,updated_at)
			VALUES (?,? ,?,'004','***1234',0,false,'UNVERIFIED',now(),now())
			""", BUSINESS, dataSourceId, token);
	}

	@Test
	@DisplayName("요청 시작보다 오래된 단일 계좌는 요청 범위만 기록한다")
	void olderSingleAccountKeepsRequestedBoundary() {
		String jobId = insertQueued();
		LocalDate requestedFrom = requestedFrom(jobId);
		stubSingleAccountOpening(requestedFrom.minusYears(1));

		assertThat(worker.tryRun(jobId, BUSINESS, "worker-A")).isTrue();

		assertThat(status(jobId)).isEqualTo("SUCCEEDED");
		assertThat(collectionStart()).isEqualTo(requestedFrom);
	}

	@Test
	@DisplayName("개설일 미확인 단일 계좌는 기존 체크포인트 정책을 바꾸지 않는다")
	void unknownOpeningDateKeepsExistingBoundaryPolicy() {
		String jobId = insertQueued();
		LocalDate requestedFrom = requestedFrom(jobId);
		stubSingleAccountOpening(null);

		assertThat(worker.tryRun(jobId, BUSINESS, "worker-A")).isTrue();

		assertThat(status(jobId)).isEqualTo("SUCCEEDED");
		assertThat(collectionStart()).isEqualTo(requestedFrom);
	}

	@Test
	@DisplayName("개설일 미확인 계좌가 섞인 다중 계좌는 단일 계좌 보정을 적용하지 않는다")
	void mixedOpeningDatesKeepExistingBoundaryPolicy() {
		String jobId = insertQueued();
		LocalDate requestedFrom = requestedFrom(jobId);
		org.mockito.Mockito.doAnswer(call -> {
			var original = (List<com.ssafy.apseogage.financial.integration.domain.NormalizedAccount>) call.callRealMethod();
			return List.of(withOpening(original.get(0), requestedFrom.plusMonths(36)),
					withOpening(original.get(1), null));
		}).when(port).fetchAccounts(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

		assertThat(worker.tryRun(jobId, BUSINESS, "worker-A")).isTrue();

		assertThat(status(jobId)).isEqualTo("SUCCEEDED");
		assertThat(collectionStart()).isEqualTo(requestedFrom);
	}

	private void stubSingleAccountOpening(LocalDate openedAt) {
		org.mockito.Mockito.doAnswer(call -> {
			var original = (List<com.ssafy.apseogage.financial.integration.domain.NormalizedAccount>) call.callRealMethod();
			return List.of(withOpening(original.get(0), openedAt));
		}).when(port).fetchAccounts(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}

	private static com.ssafy.apseogage.financial.integration.domain.NormalizedAccount withOpening(
			com.ssafy.apseogage.financial.integration.domain.NormalizedAccount account, LocalDate openedAt) {
		return new com.ssafy.apseogage.financial.integration.domain.NormalizedAccount(
				account.businessId(), account.provider(), account.account(), account.bankCode(),
				account.bankName(), account.accountType(), account.currentBalance(), openedAt,
				account.lastTransactionAt(), account.currency());
	}

	private LocalDate requestedFrom(String jobId) {
		return jdbc.queryForObject("SELECT range_start_at FROM financial.sync_job WHERE public_id = ?",
				Instant.class, jobId).atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
	}

	private LocalDate collectionStart() {
		return jdbc.queryForObject("SELECT collection_start_at FROM financial.data_source WHERE data_source_id = ?",
				Instant.class, dataSourceId).atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
	}

	@Test
	@DisplayName("수집이 공통 이벤트까지 만든다 (BE-013 · FR-NORM-001)")
	void collectionProducesCashFlowEvents() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");

		// 원본 1건 = 이벤트 1건. 변환에 필요한 금액·방향은 source_record 에 없으므로
		// 수집 시점에 만들지 않으면 나중에 다시 만들 수 없다.
		assertThat(count("cash_flow_event")).isEqualTo(count("source_record")).isPositive();

		assertThat(jdbc.queryForList("SELECT record_status FROM financial.source_record"
				+ " WHERE business_id = ?", String.class, BUSINESS))
				.as("변환한 원본은 NORMALIZED 로 올라간다").containsOnly("NORMALIZED");

		assertThat(jdbc.queryForList("SELECT event_type FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", String.class, BUSINESS)).containsOnly("BANK_TRANSACTION");
		assertThat(jdbc.queryForList("SELECT flow_status FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", String.class, BUSINESS)).containsOnly("OBSERVED");
		/*
		  수집은 정규화까지만 한다. 규칙·AI 분류와 반복 후보 탐지는 사용자가 분석하기를 눌렀을 때
		  TWIN_BUILD 에서 실행한다 (FR-NORM.md "2026-09-22 사용자 승인 — 수집과 분석 단계 분리",
		  e5ddaed9). 그래서 수집 직후의 이벤트는 전부 미분류여야 하고, 여기서 MERCHANT_RULE 이
		  나오면 수집이 다시 분류를 시작했다는 뜻이다. FR-NORM-009 의 보증 "규칙이 닿지 않은 것을
		  임의로 채우지 않는다" 는 아래 category = UNKNOWN 단언이 지킨다.
		*/
		assertThat(jdbc.queryForList("SELECT classification_source FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", String.class, BUSINESS))
				.as("수집은 분류하지 않는다 — 분류는 분석 요청(TWIN_BUILD)에서만 (FR-NORM-009)")
				.containsOnly("UNCLASSIFIED");
		assertThat(jdbc.queryForList("SELECT category FROM financial.cash_flow_event"
				+ " WHERE business_id = ? AND classification_source = 'UNCLASSIFIED'", String.class, BUSINESS))
				.as("미분류를 임의 분류로 채우지 않는다 (FR-NORM-009)").containsOnly("UNKNOWN");
	}

	@Test
	@DisplayName("이벤트는 필수 필드와 원본 식별자를 갖는다 (완료 기준)")
	void eventsCarryRequiredFields() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");

		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM financial.cash_flow_event
				 WHERE business_id = ?
				   AND (source_record_id IS NULL OR occurred_at IS NULL
				        OR amount < 0 OR public_id IS NULL)
				""", Integer.class, BUSINESS))
				.as("사업장·금액·방향·날짜·상태·출처·원본 식별자가 전부 있어야 한다")
				.isZero();

		assertThat(jdbc.queryForList("SELECT public_id FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", String.class, BUSINESS))
				.isNotEmpty().allSatisfy(id -> assertThat(id).startsWith("cfe_"));
	}

	@Test
	@DisplayName("같은 원본을 다시 수집해도 이벤트가 늘지 않는다 (재처리 멱등)")
	void recollectingDoesNotGrowEvents() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");
		int eventsAfterFirst = count("cash_flow_event");

		worker.tryRun(insertQueued(), BUSINESS, "worker-B");

		// 막는 것은 코드 규율이 아니라 cash_flow_event_source_record_uq 다.
		assertThat(count("cash_flow_event")).isEqualTo(eventsAfterFirst);
	}

	@Test
	@DisplayName("이미 쌓인 원본의 빠진 이벤트를 재수집이 채운다 (백필)")
	void recollectionBackfillsMissingEvents() {
		worker.tryRun(insertQueued(), BUSINESS, "worker-A");
		int records = count("source_record");

		// BE-004-2 가 적재한 원본들의 상태를 그대로 만든다 — 원본은 있고 이벤트는 없다.
		jdbc.update("DELETE FROM financial.recurring_pattern_event WHERE recurring_pattern_id IN (SELECT recurring_pattern_id FROM financial.recurring_pattern WHERE business_id=?)", BUSINESS);
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", BUSINESS);
		jdbc.update("UPDATE financial.source_record SET record_status = 'RECEIVED'"
				+ " WHERE business_id = ?", BUSINESS);
		assertThat(count("cash_flow_event")).isZero();

		worker.tryRun(insertQueued(), BUSINESS, "worker-B");

		// 원본은 전부 중복으로 걸러지므로, 중복 경로에서 채우지 않으면 영영 비어 있다.
		assertThat(count("cash_flow_event")).isEqualTo(records);
		assertThat(jdbc.queryForList("SELECT record_status FROM financial.source_record"
				+ " WHERE business_id = ?", String.class, BUSINESS)).containsOnly("NORMALIZED");
	}

	@Test
	@DisplayName("LOAN 소스에는 현금성 계좌를 만들지 않는다 — 대출 소스 밑에 계좌가 붙던 결함")
	void loanSourceDoesNotCollectCashAccounts() {
		long loanSourceId = insertLoanDataSource();

		assertThat(worker.tryRun(insertQueuedFor(loanSourceId), BUSINESS, "worker-A")).isTrue();

		// 제공자 목록에는 현금성 계좌가 있다. 그것을 대출 소스에 붙이지 않는 것이 이 테스트다.
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_account"
				+ " WHERE business_id = ? AND data_source_id = ?", Integer.class,
				BUSINESS, loanSourceId))
				.as("대출 소스 밑에 현금 계좌가 생기지 않았다")
				.isZero();
		assertThat(count("source_record")).as("거래 원본도 쌓이지 않았다").isZero();
		// 연결은 멀쩡하다. 대출 소스를 건너뛴 것이지 실패한 것이 아니다.
		assertThat(jdbc.queryForObject("SELECT connection_status FROM financial.data_source"
				+ " WHERE data_source_id = ?", String.class, loanSourceId)).isEqualTo("CONNECTED");

		// 대출 소스가 무엇을 수집하는지는 LoanAccountCollectionTest 가 본다. 여기서 고정하는
		// 것은 "현금성 계좌 경로를 타지 않는다" 하나다.
	}

	// ── 보조 ────────────────────────────────────────────────────

	private long insertLoanDataSource() {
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

	private String insertQueued() {
		return insertQueuedFor(dataSourceId);
	}

	private String insertQueuedFor(long dataSourceId) {
		SyncJobWriteEntity job = SyncJobWriteEntity.queued(
				PublicId.generate(PublicId.Prefix.JOB).value(), BUSINESS, dataSourceId, STORE,
				SyncType.INITIAL, SyncTrigger.USER,
				new OperationScope("INITIAL_SYNC:ds_" + dataSourceId),
				UUID.randomUUID().toString(),
				SyncRequestHash.of(SyncType.INITIAL,
						List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE))),
				"req-" + UUID.randomUUID(),
				CollectionRange.initial(LocalDate.now()), Instant.now());
		return transaction.execute(status -> jobs.save(job)).publicId();
	}

	private int count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM financial." + table
				+ " WHERE business_id = ?", Integer.class, BUSINESS);
	}

	private String status(String jobId) {
		return jdbc.queryForObject("SELECT status FROM financial.sync_job WHERE public_id = ?",
				String.class, jobId);
	}
}
