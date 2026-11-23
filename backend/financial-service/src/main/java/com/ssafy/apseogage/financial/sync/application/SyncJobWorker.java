package com.ssafy.apseogage.financial.sync.application;

import com.ssafy.apseogage.financial.datasource.application.ProviderAccountLocator;
import com.ssafy.apseogage.financial.datasource.application.VerifiedSourceAccounts;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.FinancialAccountEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.FinancialAccountRepository;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedLoanAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.sync.domain.CollectionOutcome;
import com.ssafy.apseogage.financial.sync.domain.SliceFailure;
import com.ssafy.apseogage.financial.sync.domain.SliceOutcome;
import com.ssafy.apseogage.financial.sync.domain.StageProgress;
import com.ssafy.apseogage.financial.sync.domain.SyncStage;
import com.ssafy.apseogage.financial.sync.infrastructure.DataSourceCollectionRepository;
import com.ssafy.apseogage.financial.sync.infrastructure.FinancialAccountCollectionRepository;
import com.ssafy.apseogage.financial.sync.infrastructure.SourceRecordEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SourceRecordRepository;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import com.ssafy.apseogage.financial.transaction.application.CashFlowEventWriter;
import com.ssafy.apseogage.financial.transaction.application.CashFlowWriteResult;
import com.ssafy.apseogage.financial.transaction.domain.BankTransactionNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordRef;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordType;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 수집 실행 (FR-DATA-002, FR-DATA-003, OI-024).
 *
 * <h2>왜 계좌를 제공자에게 다시 묻는가</h2>
 * {@code fetchTransactions} 는 {@link AccountRef} 를 받고 그 안에는 <b>계좌번호 원문</b>이
 * 들어 있다. 그런데 {@code financial_account} 에 있는 것은 마스킹 값과
 * {@code external_account_id}(HMAC) 뿐이라 <b>되돌릴 수 없다</b> (NFR-006).
 * {@code sync_job} 에도 계좌 정보가 없고 {@code external_credential} 에도 없다.
 *
 * <p><b>연결 해제를 잡으려는 것이 아니다.</b> 그건 반영 리포지터리의
 * {@code connectionStatus <> 'DISCONNECTED'} 가 이미 막는다. 여기서 목록을 다시 받는 것은
 * <b>원문 없이는 조회 자체를 할 수 없기 때문</b>이고, DS-08 이 같은 이유로 같은 선택을 했다
 * ({@code ProviderAccountLocator} javadoc).
 *
 * <p>부수 효과로 잔액이 딸려 온다 — {@link NormalizedAccount#currentBalance()} 가 그 목록에
 * 있어 잔액 갱신에 추가 호출이 필요 없다.
 *
 * <h2>트랜잭션 경계</h2>
 * 이 메서드 전체에 {@code @Transactional} 을 걸지 않는다. 외부 호출이 안에 있어서
 * 트랜잭션이 제공자 응답 시간만큼 열려 있게 된다. 대신 <b>DB 쓰기마다 짧게 연다.</b>
 *
 * <h2>재시도</h2>
 * 재시도는 <b>아무것도 받지 못했고 실패가 전부 재시도 가능할 때만</b> 한다.
 * 일부라도 받았으면 {@code PARTIAL} 로 기록하고 끝낸다 — 워터마크를 전진시키지 않았으므로
 * 다음 증분이 나머지를 가져간다. 받은 것을 버리고 처음부터 다시 도는 것보다 낫다.
 *
 * <p>재개하지 않는다. 재시도는 처음부터 다시 돈다 — {@code source_record} 유니크가
 * 재수집을 멱등으로 만들고, 워터마크가 그대로라 처음부터가 정확한 시작점이다.
 */
@Service
public class SyncJobWorker {

	private static final Logger log = LoggerFactory.getLogger(SyncJobWorker.class);

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/** {@code error_message} 컬럼 길이. 제공자 메시지를 그대로 싣지 않으므로 여유가 있다. */
	private static final int MESSAGE_LIMIT = 500;

	private final SyncJobWriteRepository jobs;
	private final SourceRecordRepository records;
	private final DataSourceRepository dataSources;
	private final FinancialAccountRepository accounts;
	private final DataSourceCollectionRepository dataSourceCollection;
	private final FinancialAccountCollectionRepository accountCollection;
	private final ProviderAccountLocator locator;
	private final VerifiedSourceAccounts verifiedAccounts;
	private final CashFlowEventWriter cashFlow;
	private final LoanAccountCollector loanCollector;
	private final com.ssafy.apseogage.financial.heldcard.application.HeldCardCollector heldCardCollector;
	private final BankTransactionNormalizer bankNormalizer;
	private final TransactionTemplate transaction;
	private final ObjectMapper objectMapper;
	private final SyncWorkerProperties properties;
	private final Clock clock;
	private final com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedSourceEvidenceCollector sourceEvidence;

	public SyncJobWorker(SyncJobWriteRepository jobs, SourceRecordRepository records,
			DataSourceRepository dataSources, FinancialAccountRepository accounts,
			DataSourceCollectionRepository dataSourceCollection,
			FinancialAccountCollectionRepository accountCollection, ProviderAccountLocator locator,
			CashFlowEventWriter cashFlow, LoanAccountCollector loanCollector,
			BankTransactionNormalizer bankNormalizer,
			TransactionTemplate transaction, ObjectMapper objectMapper,
			SyncWorkerProperties properties, Clock clock, VerifiedSourceAccounts verifiedAccounts,
			com.ssafy.apseogage.financial.heldcard.application.HeldCardCollector heldCardCollector,
			com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedSourceEvidenceCollector sourceEvidence) {
		this.jobs = jobs;
		this.records = records;
		this.dataSources = dataSources;
		this.accounts = accounts;
		this.dataSourceCollection = dataSourceCollection;
		this.accountCollection = accountCollection;
		this.locator = locator;
		this.verifiedAccounts = verifiedAccounts;
		this.cashFlow = cashFlow;
		this.loanCollector = loanCollector;
		this.bankNormalizer = bankNormalizer;
		this.transaction = transaction;
		this.objectMapper = objectMapper;
		this.properties = properties;
		this.clock = clock;
		this.heldCardCollector = heldCardCollector;
		this.sourceEvidence = sourceEvidence;
	}

	/**
	 * Job 하나를 선점해 실행한다.
	 *
	 * @return 선점에 성공해 실행했으면 {@code true}. {@code false} 면 다른 워커가 가져갔거나
	 *     같은 소스에 이미 RUNNING 이 있다 — <b>오류가 아니다</b>
	 */
	public boolean tryRun(String jobPublicId, long businessId, String workerId) {
		Instant now = clock.instant();
		int claimed = transaction.execute(status -> jobs.claimForRun(
				jobPublicId, workerId, now.plus(properties.leaseDuration()), now));
		if (claimed == 0) {
			log.debug("선점 실패 — 다른 워커가 가져갔거나 같은 소스가 실행 중이다 jobId={}", jobPublicId);
			return false;
		}

		SyncJobWriteEntity job = jobs.findByPublicIdAndBusinessId(jobPublicId, businessId)
				.orElseThrow(() -> new IllegalStateException(
						"방금 선점한 Job 이 없다 — 조회 범위가 어긋났다: " + jobPublicId));
		try (var trace = com.ssafy.apseogage.financial.common.web.JobTraceScope.open(job.requestId(), job.publicId())) {
			try {
				run(job, workerId);
			} catch (com.ssafy.apseogage.financial.common.error.BusinessException expected) {
				finishFailed(job, workerId, null, expected.errorCode().name(), expected.getMessage());
			} catch (IntegrationException expected) {
				handleTotalFailure(job, workerId, SliceFailure.of(expected.type()), null);
			} catch (RuntimeException unexpected) {
				// 여기까지 올라온 것은 우리 코드 버그다. lease 만료 복구에 맡기면 그 Job 이
				// 소스의 RUNNING 자리를 lease 시간만큼 붙들고 있는다.
				log.error("수집 중 예상치 못한 오류 jobId={}", jobPublicId, unexpected);
				finishFailed(job, workerId, null, "INTERNAL_ERROR", "수집 처리 중 오류가 발생했습니다.");
			}
		}
		return true;
	}

	private void run(SyncJobWriteEntity job, String workerId) {
		Optional<DataSourceEntity> source = findSource(job.businessId(), job.dataSourceId());
		if (source.isEmpty()) {
			// 접수와 실행 사이에 소스가 사라졌다. 되살릴 근거가 없다.
			finishFailed(job, workerId, null, "DATA_SOURCE_NOT_FOUND", "데이터 소스를 찾을 수 없습니다.");
			return;
		}

		if ("HELD_CARD".equals(source.get().sourceType())) {
			// Collector validates persisted provider/version/hash and lease before any evidence write.
			heldCardCollector.collect(job.syncJobId(), workerId,
					LocalDate.ofInstant(job.rangeStartAt(), KST), LocalDate.ofInstant(job.rangeEndAt(), KST).minusDays(1));
			return;
		}
		if (!source.get().mock() && ProviderCode.SSAFY_FINANCE.name().equals(source.get().provider())) {
			locator.requireBoundSource(job.businessId(), source.get().credentialRef());
		}

		if (isLoan(source.get())) {
			runLoan(job, workerId, source.get());
			return;
		}

		if (!collectsCashAccounts(source.get())) {
			// 현금성 계좌 수집 대상이 아니다. 아래로 내려가면 fetchAccounts 가 준 계좌를
			// 이 소스 밑에 만들어 버린다 (createMissingAccounts).
			finish(job, workerId, new StageProgress(SyncStage.ACCOUNT_FETCH, List.of()),
					new Counts(), LocalDate.ofInstant(job.rangeStartAt(), KST));
			return;
		}

		ProviderCode provider = ProviderCode.valueOf(source.get().provider());
		FinancialAccountPort port = locator.portFor(job.businessId(), provider);
		if (source.get().mock() && port instanceof com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter seedPort)
			port = seedPort.forSeed(source.get().seedVersion());
		ProviderCredential credential = locator.credentialFor(job.businessId(), provider);

		List<NormalizedAccount> provided;
		Instant fetchedAt;
		try {
			fetchedAt = clock.instant();
			provided = port.fetchAccounts(job.businessId(), credential);
		} catch (IntegrationException e) {
			// 계좌 목록을 못 받으면 거래 조회를 시작할 수조차 없다 — 원문이 거기서 나온다.
			// 여기서 끝나는 것과 "목록은 받았는데 비어 있다" 는 다르다 (CollectionOutcome).
			handleTotalFailure(job, workerId, SliceFailure.of(e.type()), null);
			return;
		}

		// 제공자가 준 계좌 중 우리에게 없는 것을 만든다. 이게 없으면 아래 순회가 0회 돌고
		// 수집이 영원히 0건이다 — DS-02 는 계좌 행을 만들지 않는다.
		provided = verifiedAccounts.select(source.get(), provided);
		createMissingAccounts(job, source.get().storeId(), provided);

		Map<String, NormalizedAccount> byToken = indexByToken(provided);

		List<SliceOutcome> slices = new ArrayList<>();
		List<FinancialAccountEntity> collectedAccounts = new ArrayList<>();
		Counts counts = new Counts();
		LocalDate from = LocalDate.ofInstant(job.rangeStartAt(), KST);
		LocalDate to = LocalDate.ofInstant(job.rangeEndAt(), KST).minusDays(1);

		for (FinancialAccountEntity ours : accounts
				.findAllByBusinessIdAndDataSourceId(job.businessId(), job.dataSourceId())) {
			// Historical rows remain for audit, but REAL sync must not read another account.
			if (VerifiedSourceAccounts.requiresOwnership(source.get()) && !byToken.containsKey(ours.externalAccountId())) continue;
			collectedAccounts.add(ours);

			if (!extendLease(job, workerId)) {
				// lease 를 잃었다. 계속하면 같은 소스를 두 워커가 수집한다.
				log.warn("lease 를 잃어 수집을 중단한다 jobId={}", job.publicId());
				return;
			}
			slices.add(collectOne(job, ours, byToken, port, credential, from, to, fetchedAt, counts));
			// 슬라이스마다 쓴다. 재개 근거가 아니라 관측 때문이다 — 오래 걸리는 Job 이
			// 어느 계좌까지 갔는지 보이지 않으면 멈춘 것과 구분할 수 없다.
			publishProgress(job, workerId, slices, counts);
		}

		StageProgress progress = new StageProgress(SyncStage.ACCOUNT_FETCH, slices);
		LocalDate collectedFrom = from;
		if (progress.outcome() == CollectionOutcome.COMPLETE && collectedAccounts.size() == 1) {
			FinancialAccountEntity ours = collectedAccounts.get(0);
			NormalizedAccount fresh = byToken.get(ours.externalAccountId());
			LocalDate openedAt = fresh != null && fresh.openedAt() != null
					? fresh.openedAt() : ours.openedAt();
			if (openedAt != null && openedAt.isAfter(from) && !openedAt.isAfter(to)) {
				// 요청 범위는 Job 에 보존한다. 소스의 확보 시작점만 확인된 개설일로 좁힌다.
				collectedFrom = openedAt;
			}
		}
		finish(job, workerId, progress, counts, collectedFrom);
	}

	/**
	 * 이 소스가 현금성 계좌 수집 대상인가.
	 *
	 * <h2>왜 필요한가</h2>
	 * {@code SyncJobIntake.resolveTargets} 는 소스를 <b>종류로 거르지 않는다</b>.
	 * 필터가 {@code DISCONNECTED} 제외와 증분 수집 지점 유무 둘뿐이라 {@code LOAN} 소스도
	 * Job 을 받는다. 그대로 내려가면 {@link #run} 이 {@code fetchAccounts}(현금성 계좌)를
	 * 부르고 {@code createMissingAccounts} 가 <b>현금 계좌 행을 대출 소스 밑에 만든다.</b>
	 *
	 * <p>{@code financial_account.data_source_id} 가 대출 소스를 가리키게 되면 DS-01·DS-03 이
	 * 그 대출을 계좌로 표시하고, 이후 증분 수집이 그 계좌의 거래를 대출 소스에 쌓는다.
	 *
	 * <h2>모르는 값은 수집하지 않는다</h2>
	 * {@link SourceKind#fromStorage} 가 비어 있으면(계약 밖 값) 거짓이다. 무엇인지 모르는
	 * 소스에 현금성 계좌 수집을 돌리는 것보다 아무것도 하지 않는 편이 안전하다 —
	 * 그 상태는 {@code CollectionOutcome.NOTHING_COLLECTED} 로 남아 수집 지점을 밀지 않는다.
	 */
	private static boolean collectsCashAccounts(DataSourceEntity source) {
		return SourceKind.fromStorage(source.sourceType())
				.filter(kind -> kind != SourceKind.LOAN && kind != SourceKind.HELD_CARD)
				.isPresent();
	}

	private static boolean isLoan(DataSourceEntity source) {
		return SourceKind.fromStorage(source.sourceType())
				.filter(kind -> kind == SourceKind.LOAN)
				.isPresent();
	}

	/**
	 * 부채 소스 하나를 수집한다 (BE-006 · FR-DATA-020).
	 *
	 * <h2>계좌 경로와 무엇이 다른가</h2>
	 * <ul>
	 *   <li><b>구간이 없다.</b> 시점 조회라 {@code range_*} 가 NULL 이고
	 *       {@link SliceOutcome}(계좌 × 구간)으로 표현하지 않는다. 슬라이스를 만들려면
	 *       {@code requestedFrom}·{@code requestedTo} 를 지어내야 하고, 그것은 없는 구간을
	 *       기록하는 일이다 (BR-045)</li>
	 *   <li><b>{@code financial_account} 를 만들지 않는다.</b> 부채는 현금성 계좌와 같은
	 *       목록에 담지 않는다 (FR-DATA-020, BR-031)</li>
	 *   <li><b>정규화하지 않는다.</b> 부채 잔액은 현금흐름 이벤트가 아니다</li>
	 * </ul>
	 *
	 * <h2>0건은 실패가 아니다</h2>
	 * 목록 조회가 실패하면 {@link IntegrationException} 이 나고 기존
	 * {@link #handleTotalFailure} 로 간다. 정상으로 받았는데 비어 있는 것은 "물어봤고 부채가
	 * 없다" 이고 수집 성공이다 — 거래가 0건인 계좌를 {@code COMPLETE} 로 치는 것과 같다.
	 *
	 * <p><b>{@code CollectionOutcome.NOTHING_COLLECTED} 를 쓰지 않는 이유</b>가 여기 있다.
	 * 그 값은 BE-004-2 가 "물어본 구간이 하나도 없는데 36개월을 확보로 기록" 하는 것을 막으려고
	 * 뺀 것이다. 대출에는 칠할 구간 자체가 없어({@code range_*} NULL) 그 위험이 성립하지 않고,
	 * 반대로 그 경로를 쓰면 {@code collection_end_at} 이 영영 NULL 이라 증분에서 빠진다.
	 */
	private void runLoan(SyncJobWriteEntity job, String workerId, DataSourceEntity source) {
		ProviderCode provider = ProviderCode.valueOf(source.provider());
		FinancialAccountPort port = locator.portFor(job.businessId(), provider);
        if (source.mock() && port instanceof com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter seedPort)
            port = seedPort.forSeed(source.seedVersion());
		ProviderCredential credential = locator.credentialFor(job.businessId(), provider);

		Instant fetchedAt = clock.instant();
		List<NormalizedLoanAccount> provided;
		try {
			provided = port.fetchLoanAccounts(job.businessId(), credential);
		} catch (IntegrationException e) {
			handleTotalFailure(job, workerId, SliceFailure.of(e.type()), null);
			return;
		}

		Instant now = clock.instant();
		int updated = transaction.execute(status -> {
			// Lock/check the current attempt before publishing any snapshot rows.
			if (jobs.heartbeat(job.publicId(), workerId, job.attemptNo(),
					now.plus(properties.leaseDuration()), now) == 0) return 0;
			LoanAccountCollector.Result result = loanCollector.collect(
					job.businessId(), job.dataSourceId(), provided, fetchedAt, now);
			String json = serializeLoan(result);
			int completed = jobs.completeSuccess(job.publicId(), workerId, job.attemptNo(), json,
					result.fetched(), result.upserted(), result.unchanged(), 0, now);
			if (completed == 0) {
				status.setRollbackOnly();
				return 0;
			}
			dataSourceCollection.recordLoanCollection(job.businessId(), job.dataSourceId(), now);
			return completed;
		});

		if (updated == 0) {
			// 졌다 — lease 가 만료돼 복구됐거나 다른 워커가 이어받았다. 예외가 아니다.
			log.info("완료 기록이 거부됐다 — 이미 자격을 잃은 워커다 jobId={}", job.publicId());
		}
	}

	/**
	 * 대출 수집의 {@code stage_progress}.
	 *
	 * <p>{@code sync_job.stage_progress} 는 JSONB 이고 V1 주석이 "단계별 처리 건수·완료·실패"
	 * 라 슬라이스 모양을 강제하지 않는다. {@code kind} 로 계좌 기록과 구분해, 나중에 이 JSON 을
	 * 읽는 사람이 슬라이스가 없는 것을 결함으로 오해하지 않게 한다.
	 */
	private String serializeLoan(LoanAccountCollector.Result result) {
		return objectMapper.writeValueAsString(Map.of(
				"stage", SyncStage.ACCOUNT_FETCH.name(),
				"kind", SourceKind.LOAN.name(),
				"fetched", result.fetched(),
				"upserted", result.upserted(),
				"unchanged", result.unchanged()));
	}

	/**
	 * 계좌 하나의 거래를 수집한다.
	 *
	 * <p>실패해도 예외를 던지지 않는다 — 다른 계좌는 계속 수집해야 하고, 실패 사실은
	 * {@link SliceOutcome} 에 담겨 {@code stage_progress} 로 남는다.
	 */
	private SliceOutcome collectOne(SyncJobWriteEntity job, FinancialAccountEntity ours,
			Map<String, NormalizedAccount> byToken, FinancialAccountPort port,
			ProviderCredential credential, LocalDate from, LocalDate to, Instant fetchedAt,
			Counts counts) {

		NormalizedAccount provided = byToken.get(ours.externalAccountId());
		if (provided == null) {
			// 제공자 목록에 없다 — 해지됐거나 접근 권한이 사라졌다. 다시 물어도 없다.
			log.warn("저장된 계좌가 제공자 목록에 없다 jobId={} accountId={}",
					job.publicId(), ours.financialAccountId());
			return SliceOutcome.failed(ours.externalAccountId(), from, to,
					SliceFailure.accountNoLongerAvailable());
		}

		// 잔액은 목록 응답에 이미 있다. fetchedAt 이 단조 증가 조건의 기준값이다.
		transaction.executeWithoutResult(status -> accountCollection.recordBalance(
				job.businessId(), ours.financialAccountId(), provided.currentBalance(),
				fetchedAt, clock.instant()));

		// V20 이전에 만들어진 계좌의 개설일을 채운다 (BE-005 · OI-029). insertMissing 은
		// 새 행만 만들므로 그 행들은 이 경로가 아니면 영영 NULL 이고, 그러면 DS-01 이
		// 계좌 개설 전 구간을 계속 PROVIDER_LIMIT 으로 잘못 표시한다.
		if (ours.openedAt() == null && provided.openedAt() != null) {
			transaction.executeWithoutResult(status -> accountCollection.recordOpenedAt(
					job.businessId(), ours.financialAccountId(), provided.openedAt(), clock.instant()));
		}

		TransactionSlice slice;
		try {
			slice = port.fetchTransactions(job.businessId(), credential, provided.account(), from, to);
		} catch (IntegrationException e) {
			return SliceOutcome.failed(ours.externalAccountId(), from, to, SliceFailure.of(e.type()));
		}

		// 부분이어도 받은 것은 저장한다 (FR-DATA-002). 이 메서드를 부르는 쪽이
		// 수집 완료 지점을 전진시키지 않을 책임을 진다 — 아래 finish() 가 그 자리다.
		store(job, ours, slice.transactionsAllowingPartial(), counts);

		return SliceOutcome.collected(ours.externalAccountId(), from, to,
				slice.declaredCount(), slice.receivedCount(), slice.complete());
	}

	/**
	 * 원본을 적재하고 공통 이벤트로 변환한다 — 청크 트랜잭션, 충돌한 청크만 건별 폴백.
	 *
	 * <p>건별로만 하면 커밋 수가 건수를 그대로 따라가고, 청크로만 하면 충돌 1건이 청크 전체를
	 * 롤백시켜 성공분까지 날아간다. 증분의 Overlap Window 때문에 <b>충돌은 예외가 아니라
	 * 일상</b>이라 폴백 경로가 실제로 자주 돈다.
	 *
	 * <p>{@code source_record} 와 {@code cash_flow_event} 를 같은 트랜잭션에 쓴다. 변환에
	 * 필요한 금액·방향·적요는 {@link NormalizedTransaction} 에만 있고 {@code source_record}
	 * 컬럼에는 없다 — 여기서 하지 않으면 나중에 다시 만들 수 없다 (BE-013).
	 */
	private void store(SyncJobWriteEntity job, FinancialAccountEntity account,
			List<NormalizedTransaction> transactions, Counts counts) {

		int chunkSize = properties.chunkSize();
		for (int start = 0; start < transactions.size(); start += chunkSize) {
			List<NormalizedTransaction> chunk =
					transactions.subList(start, Math.min(start + chunkSize, transactions.size()));
			try {
				transaction.executeWithoutResult(status -> chunk.forEach(tx -> save(job, account, tx, counts)));
				counts.created += chunk.size();
			} catch (DataIntegrityViolationException conflict) {
				// 이 청크 어딘가에 이미 있는 거래가 섞였다. 어느 건인지는 모르므로 하나씩 다시 넣는다.
				// 청크가 통째로 롤백됐으므로 이벤트도 같이 사라졌다 — 건별 경로가 다시 만든다.
				storeOneByOne(job, account, chunk, counts);
			}
		}
	}

	private void storeOneByOne(SyncJobWriteEntity job, FinancialAccountEntity account,
			List<NormalizedTransaction> chunk, Counts counts) {

		for (NormalizedTransaction tx : chunk) {
			try {
				transaction.executeWithoutResult(status -> save(job, account, tx, counts));
				counts.created++;
			} catch (DataIntegrityViolationException duplicate) {
				// 예외가 아니라 판정 결과다 — 같은 거래를 이미 갖고 있다는 뜻이다 (NFR-003).
				counts.duplicate++;
				backfill(job, tx, counts);
			}
		}
	}

	private void save(SyncJobWriteEntity job, FinancialAccountEntity account,
			NormalizedTransaction tx, Counts counts) {

		SourceRecordEntity saved = records.saveAndFlush(SourceRecordEntity.bankTransaction(
				job.businessId(),
				job.dataSourceId(),
				account.financialAccountId(),
				job.storeId(),
				// Adapter 가 만든 값을 그대로 쓴다. MOCK Seed 의
				// {seedVersion}:{sourceType}:{sourceRecordId} 인코딩이 여기 실려 온다.
				tx.externalRecordId(),
				null,
				tx.occurredAt() == null ? null : tx.occurredAt().toInstant(),
				// payload_hash 는 채우지 않는다 — 포트가 정규화 값만 내보내므로
				// 해시할 원본이 없다. SourceRecordEntity javadoc 참고.
				null,
				clock.instant()));

		normalize(job, saved.sourceRecordId(), tx, counts);
	}

	/**
	 * 이미 있는 원본의 빠진 이벤트를 채운다.
	 *
	 * <p>이 경로가 있어서 <b>재수집이 곧 백필</b>이 된다. BE-004-2 가 적재한 원본들은
	 * {@code cash_flow_event} 없이 {@code RECEIVED} 로 남아 있는데, 다시 수집하면
	 * {@code source_record} 는 중복으로 걸러지므로 여기가 유일한 기회다.
	 *
	 * <p>충돌을 잡은 트랜잭션은 abort 상태라 그 안에서 조회할 수 없다. 새 트랜잭션을 연다.
	 *
	 * <p>원본을 못 찾으면 아무것도 하지 않는다 — 유니크 충돌의 상대가
	 * {@code source_fingerprint} 쪽이었거나 다른 사업장의 행이라는 뜻이고, 둘 다 우리가
	 * 건드릴 것이 아니다.
	 */
	private void backfill(SyncJobWriteEntity job, NormalizedTransaction tx, Counts counts) {
		transaction.executeWithoutResult(status -> records
				.findByBusinessIdAndDataSourceIdAndExternalRecordId(
						job.businessId(), job.dataSourceId(), tx.externalRecordId())
				.ifPresent(existing -> normalize(job, existing.sourceRecordId(), tx, counts)));
	}

	/** 원본 1건을 공통 이벤트로 옮긴다 (FR-NORM-001). 실패해도 던지지 않는다. */
	private void normalize(SyncJobWriteEntity job, long sourceRecordId,
			NormalizedTransaction tx, Counts counts) {

		SourceRecordRef ref = new SourceRecordRef(
				job.businessId(), job.storeId(), sourceRecordId, SourceRecordType.BANK_TRANSACTION);
		CashFlowWriteResult result = cashFlow.write(bankNormalizer, ref, tx);
		switch (result) {
			case CREATED -> counts.normalized++;
			case ALREADY_PRESENT -> counts.normalizedAlready++;
			case FAILED -> counts.normalizeFailed++;
		}
	}

	// ── 마무리 ──────────────────────────────────────────────────

	/** 수집 결과를 {@code data_source} 와 {@code sync_job} 에 반영한다. */
	private void finish(SyncJobWriteEntity job, String workerId, StageProgress progress,
			Counts counts, LocalDate collectedFrom) {

		CollectionOutcome outcome = progress.outcome();
		String json = serialize(progress);

		// 변환 결과는 sync_job 에 담을 컬럼이 없어 여기서 남긴다. 실패가 0 이 아니면
		// 어느 원본인지는 CashFlowEventWriter 가 건별로 이미 적어 뒀다.
		log.info("정규화 결과 jobId={} 생성={} 기존={} 실패={}",
				job.publicId(), counts.normalized, counts.normalizedAlready, counts.normalizeFailed);

		if (outcome == CollectionOutcome.FAILED) {
			handleTotalFailure(job, workerId, progress.failureForRetry(), json);
			return;
		}

		Instant now = clock.instant();
		Instant fromAt = collectedFrom.atStartOfDay(KST).toInstant();
		int updated = transaction.execute(status -> {
			int completed = jobs.completeSuccess(job.publicId(), workerId,
					job.attemptNo(), json, progress.receivedCount(), counts.created, counts.duplicate,
					counts.failed(progress), now);
			if (completed == 0) return 0;
			// 완료 선점과 소스 갱신을 함께 커밋한다. 복구된 이전 시도는 소스를 바꾸지 않는다.
			switch (outcome) {
				case COMPLETE -> {
					dataSourceCollection.recordCompleteCollection(
						job.businessId(), job.dataSourceId(), fromAt, job.rangeEndAt(), now);
					if(counts.normalizeFailed==0)sourceEvidence.afterComplete(job,now);
				}
				// OI-024 — 이 경로는 collection_end_at 을 건드리지 않는다. SET 절에 없다.
				case PARTIAL -> {
					dataSourceCollection.recordPartialCollection(job.businessId(), job.dataSourceId(), fromAt, now);
					// 예외 — 시드가 가진 기간 전체가 행 단위로 검증되면 그 기간만큼은 확보한 것이다.
					// 검증 실패(실제 금융망의 일부 수집 포함)는 위 SET 절 그대로다 (Spec 2026-09-25-demo-rehearsal-fixes §1).
					if(counts.normalizeFailed==0)sourceEvidence.afterLimitedHistory(job,now,progress).ifPresent(window ->
						dataSourceCollection.recordVerifiedSeedWindow(job.businessId(), job.dataSourceId(),
							window.from().atStartOfDay(KST).toInstant(), window.to().plusDays(1).atStartOfDay(KST).toInstant(), now));
				}
				// 물어본 계좌가 없다 — 시작점도 끝점도 밀지 않는다. 확보한 구간이 없다.
				case NOTHING_COLLECTED -> dataSourceCollection.recordEmptyCollection(
						job.businessId(), job.dataSourceId(), now);
				case FAILED -> throw new IllegalStateException(
						"FAILED 는 위에서 처리했다 — 여기 오면 분기가 새는 것이다");
			}
			return completed;
		});

		if (updated == 0) {
			// 졌다 — lease 가 만료돼 복구됐거나 다른 워커가 이어받았다. 예외가 아니다.
			log.info("완료 기록이 거부됐다 — 이미 자격을 잃은 워커다 jobId={}", job.publicId());
		}
	}

	/**
	 * 아무것도 받지 못했을 때. 재시도 가능하면 되돌리고, 아니면 실패로 확정한다.
	 *
	 * <p>상한 판정을 <b>여기서 명시적으로 분기</b>한다. {@code releaseForRetry} 의 0 을 보고
	 * 그냥 넘기면 Job 이 {@code RUNNING} 인 채 lease 만료까지 남는다. 두 SQL 모두
	 * 상한 술어를 갖고 있으므로 분기를 잘못해도 잘못된 전이는 일어나지 않는다.
	 */
	private void handleTotalFailure(SyncJobWriteEntity job, String workerId, SliceFailure failure,
			String stageProgress) {
		SliceFailure resolved = failure == null
				? new SliceFailure("INTERNAL_ERROR", false) : failure;
		boolean canRetry = resolved.retryable() && job.attemptNo() < job.maxRetries();

		if (canRetry) {
			int released = transaction.execute(status -> jobs.releaseForRetry(job.publicId(), workerId,
					job.attemptNo(), resolved.errorCode(), messageFor(resolved), clock.instant()));
			if (released > 0) {
				// ─ 진단 ─ attempt_no 소모 원인을 회수(LEASE_EXPIRED)와 구분해 남긴다.
				// 이 구분이 없으면 "lease 가 짧아 산 워커가 회수된 것" 과 "제공자가 계속
				// 실패한 것" 을 나중에 갈라낼 수 없다 (SyncWorkerProperties 참고).
				log.warn("재시도 가능한 실패 — 즉시 재큐한다. 원인=COLLECTION_FAILED "
								+ "jobId={} attempt={}/{} code={}",
						job.publicId(), job.attemptNo(), job.maxRetries(), resolved.errorCode());
				return;
			}
			// 상한 술어에 걸렸거나 자격을 잃었다. 아래로 떨어져 확정을 시도한다.
		}
		finishFailed(job, workerId, stageProgress, resolved.errorCode(), messageFor(resolved));
	}

	/** 실패 확정 — {@code data_source} 와 {@code sync_job} 양쪽. */
	private void finishFailed(SyncJobWriteEntity job, String workerId, String stageProgress,
			String errorCode, String message) {

		Instant now = clock.instant();
		int updated = transaction.execute(status -> {
			int completed = jobs.completeFailure(job.publicId(), workerId, job.attemptNo(),
					stageProgress, errorCode, message, now);
			if (completed > 0) {
				dataSourceCollection.recordFailedCollection(
						job.businessId(), job.dataSourceId(), errorCode, message, now);
			}
			return completed;
		});
		if (updated > 0) {
			log.warn("수집 실패로 확정한다. 원인=COLLECTION_FAILED jobId={} attempt={}/{} code={}",
					job.publicId(), job.attemptNo(), job.maxRetries(), errorCode);
		} else {
			log.info("실패 기록이 거부됐다 — 이미 자격을 잃은 워커다 jobId={}", job.publicId());
		}
	}

	// ── 보조 ────────────────────────────────────────────────────

	/**
	 * 소스를 내부 PK 로 찾는다.
	 *
	 * <p>{@code DataSourceRepository} 에 내부 PK 조회가 없어 사업장 목록에서 고른다.
	 * 사업장당 소스는 많아야 몇 건이고, <b>BE-003 소유 인터페이스에 메서드를 더하지 않으려고</b>
	 * 이렇게 둔다. 목록이 커지면 그때 조회를 추가한다.
	 */
	private Optional<DataSourceEntity> findSource(long businessId, long dataSourceId) {
		return dataSources.findAllByBusinessIdOrderByCreatedAtAsc(businessId).stream()
				.filter(source -> source.dataSourceId() == dataSourceId)
				.findFirst();
	}

	/**
	 * 제공자 목록에 있는데 우리에게 없는 계좌를 만든다.
	 *
	 * <p><b>계좌번호 원문을 넘기지 않는다.</b> 식별은 {@code externalAccountId}(HMAC 토큰),
	 * 표시는 마스킹 값이다 (NFR-006). {@code AccountRef.accountNumber} 는 제공자 호출을
	 * 조립할 때만 쓰고 저장 경로에 들어가지 않는다.
	 *
	 * <p>이미 있는 계좌의 잔액은 {@code recordBalance} 가 단조 증가 조건과 함께 갱신한다.
	 * 소유 상태는 소비된 DS-08 증거가 현재 소스/계좌와 일치할 때만 별도로 활성화한다.
	 *
	 * <p>제공자 목록에서 사라진 계좌를 <b>지우지 않는다.</b> 그 계좌는 아래 순회에서
	 * {@code accountNoLongerAvailable} 로 실패하고, {@code last_synced_at} 이 멈춰 있는 것이
	 * 판별 근거로 남는다.
	 */
	private void createMissingAccounts(SyncJobWriteEntity job, Long storeId,
			List<NormalizedAccount> provided) {

		Instant now = clock.instant();
		for (NormalizedAccount account : provided) {
			int created = transaction.execute(status -> {
				int inserted = accountCollection.insertMissing(
					job.businessId(), job.dataSourceId(), storeId,
					account.account().externalAccountId(),
					account.bankCode(), account.bankName(),
					account.account().accountNumberMasked(),
					account.accountType() == null ? null : account.accountType().name(),
					// 개설일은 제공자가 준 값이다 (BE-005 · V20). 주지 않으면 NULL 로 두고
					// 그 소스는 NO_SOURCE_DATA gap 을 내지 않는다 — 지어내지 않는다.
					account.currentBalance(), account.openedAt(), now);
				accountCollection.activateFromConsumedOwnership(job.businessId(), job.dataSourceId(),
						account.account().externalAccountId(), account.bankCode(), account.provider().name(),
						com.ssafy.apseogage.financial.integration.domain.AccountIdentity.of(
								account.provider(), account.bankCode(), account.account().externalAccountId()), now);
				return inserted;
			});
			if (created > 0) {
				// 계좌 식별자는 토큰이라 로그에 남아도 계좌번호가 새지 않는다.
				log.info("계좌를 새로 등록했다 jobId={} dataSourceId={} account={}",
						job.publicId(), job.dataSourceId(), account.account().externalAccountId());
			}
		}
	}

	private static Map<String, NormalizedAccount> indexByToken(List<NormalizedAccount> provided) {
		Map<String, NormalizedAccount> byToken = new HashMap<>();
		for (NormalizedAccount account : provided) {
			byToken.put(account.account().externalAccountId(), account);
		}
		return byToken;
	}

	/** lease 를 연장한다. {@code false} 면 이 워커는 자격을 잃었다. */
	private boolean extendLease(SyncJobWriteEntity job, String workerId) {
		Instant now = clock.instant();
		return transaction.execute(status -> jobs.heartbeat(job.publicId(), workerId,
				job.attemptNo(), now.plus(properties.leaseDuration()), now)) > 0;
	}

	private void publishProgress(SyncJobWriteEntity job, String workerId,
			List<SliceOutcome> slices, Counts counts) {

		StageProgress progress = new StageProgress(SyncStage.ACCOUNT_FETCH, slices);
		transaction.executeWithoutResult(status -> jobs.updateProgress(job.publicId(), workerId,
				job.attemptNo(), SyncStage.ACCOUNT_FETCH, serialize(progress),
				progress.receivedCount(),
				// 전체 건수를 모른다 — 추정 백분율을 만들지 않는다 (JOB-01).
				null, clock.instant()));
	}

	private String serialize(StageProgress progress) {
		return objectMapper.writeValueAsString(progress);
	}

	/**
	 * 사용자에게 보일 메시지.
	 *
	 * <p><b>제공자 응답 원문을 쓰지 않는다</b> — 계좌번호·Token 이 섞여 들어올 수 있고
	 * 이 값은 DS-01 을 타고 화면까지 나간다.
	 */
	private static String messageFor(SliceFailure failure) {
		String message = switch (failure.errorCode()) {
			case "EXTERNAL_AUTH_FAILED" -> "연동 인증이 만료되었습니다. 다시 연결해 주세요.";
			case "RATE_LIMITED" -> "연동 기관 호출이 일시적으로 제한되었습니다.";
			case "EXTERNAL_PROVIDER_UNAVAILABLE" -> "연동 기관에 연결하지 못했습니다.";
			case "BANK_ACCOUNT_NO_LONGER_AVAILABLE" -> "연결된 계좌를 더 이상 조회할 수 없습니다.";
			default -> "수집 처리 중 오류가 발생했습니다.";
		};
		return message.length() > MESSAGE_LIMIT ? message.substring(0, MESSAGE_LIMIT) : message;
	}

	/** 집계 카운터. {@code sync_job} 의 네 건수 컬럼으로 간다. */
	private static final class Counts {
		private long created;
		private long duplicate;

		/**
		 * 변환 결과 (BE-013). {@code sync_job} 에 대응 컬럼이 없어 로그로만 남긴다 —
		 * 컬럼을 늘리는 것은 계약 변경이라 이번 범위 밖이다.
		 *
		 * <p>{@code normalizedAlready} 가 큰 것은 정상이다. 재수집이 백필로 도는 중이거나
		 * 이미 다 변환된 구간을 다시 훑은 것이다. {@code normalizeFailed} 만 사람이 봐야 한다.
		 */
		private long normalized;
		private long normalizedAlready;
		private long normalizeFailed;

		/** 실패 건수는 <b>슬라이스</b> 수다. 실패한 조회의 거래 건수는 알 수 없다. */
		long failed(StageProgress progress) {
			return progress.slices().stream().filter(slice -> !slice.succeeded()).count();
		}
	}
}
