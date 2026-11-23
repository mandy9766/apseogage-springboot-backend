package com.ssafy.apseogage.financial.sync.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.event.Topics;
import com.ssafy.apseogage.financial.datasource.domain.ConnectionStatus;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceRepository;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.sync.domain.CollectionRange;
import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.SyncJobStatus;
import com.ssafy.apseogage.financial.sync.domain.SyncRequestHash;
import com.ssafy.apseogage.financial.sync.domain.SyncTrigger;
import com.ssafy.apseogage.financial.sync.domain.SyncType;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * SYNC-01 접수 (FR-JOB-001, FR-DATA-002).
 *
 * <p><b>접수 성공 = 이 트랜잭션의 commit 이다.</b> commit 이 확인된 뒤에만 {@code 202} 와
 * {@code jobId} 를 돌려준다.
 *
 * <h2>한 요청이 여러 행이 된다</h2>
 * {@code sync_job.data_source_id} 가 단일 {@code NOT NULL} 이라 소스마다 1행이다.
 * 형제 행은 {@code idempotency_key}·{@code request_hash}·{@code request_id} 를 공유하고
 * {@code operation_scope} 만 다르다 ({@code INITIAL_SYNC:{ds_publicId}}).
 *
 * <ul>
 *   <li>응답 {@code jobId} — {@code data_source_id} 오름차순 <b>첫 행</b>.
 *       요청 배열 순서를 쓰면 같은 키가 다른 {@code jobId} 를 내놓는다</li>
 *   <li>응답 {@code status} — 형제 전체를 {@link SyncJobStatus#aggregate} 로 합친 값</li>
 * </ul>
 *
 * <h2>멱등 판정은 DB 가 한다</h2>
 * <ul>
 *   <li>같은 키·같은 요청 해시 → 기존 형제들을 그대로 반환 ({@code reused=true})</li>
 *   <li>같은 키·다른 요청 해시 → {@code 409 IDEMPOTENCY_KEY_REUSED}.
 *       소스 집합이 달라진 경우가 여기 잡힌다 — 그게 없으면 겹치는 소스만 재사용되고
 *       나머지는 그냥 없는 <b>조용한 부분 재사용</b>이 된다</li>
 *   <li>동시 접수 → UNIQUE 충돌을 받은 쪽이 새 트랜잭션에서 다시 조회해 하나로 수렴</li>
 * </ul>
 *
 * <p>{@code Idempotency-Key} 는 <b>Job 접수의 중복</b>만 막는다. 같은 외부 거래가 다시
 * 내려오는 것은 {@code source_record} 의 유니크가 따로 막는다 (sync.md §3.1).
 */
@Service
public class SyncJobIntake {

	private static final Logger log = LoggerFactory.getLogger(SyncJobIntake.class);

	/** 전 구간 KST. 수집 기준일을 여기서 뽑는다. */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final SyncJobWriteRepository jobs;
	private final DataSourceRepository dataSources;
	private final OutboxAppender outbox;
	private final TransactionTemplate transaction;
	private final Clock clock;

	public SyncJobIntake(SyncJobWriteRepository jobs, DataSourceRepository dataSources,
			OutboxAppender outbox, TransactionTemplate transaction, Clock clock) {
		this.jobs = jobs;
		this.dataSources = dataSources;
		this.outbox = outbox;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * Job 을 접수한다.
	 *
	 * <p>{@link TransactionTemplate} 을 쓰는 이유: UNIQUE 충돌을 잡은 뒤 <b>새 트랜잭션</b>으로
	 * 기존 행을 다시 조회해야 한다. 충돌이 난 트랜잭션은 이미 abort 상태라 그 안에서는
	 * 어떤 쿼리도 실행할 수 없다.
	 */
	public IntakeResult accept(IntakeCommand command) {
		List<DataSourceEntity> targets = resolveTargets(command);
		SyncRequestHash requestHash = SyncRequestHash.of(command.syncType(),
				targets.stream().map(t -> new PublicId(t.publicId())).toList());

		try {
			return transaction.execute(status -> tryAccept(command, targets, requestHash));
		} catch (DataIntegrityViolationException race) {
			log.info("동시 접수 경합 — 기존 Job 으로 수렴한다 businessId={} key={}",
					command.businessId(), command.idempotencyKey());
			return transaction.execute(status ->
					resolveExisting(command.businessId(), command.idempotencyKey(), requestHash));
		}
	}

	private IntakeResult tryAccept(IntakeCommand command, List<DataSourceEntity> targets,
			SyncRequestHash requestHash) {

		List<SyncJobWriteEntity> existing = jobs
				.findAllByBusinessIdAndIdempotencyKeyOrderByDataSourceIdAsc(
						command.businessId(), command.idempotencyKey());
		if (!existing.isEmpty()) {
			return asExisting(existing, requestHash);
		}

		// 새 접수일 때만 본다. 같은 키 재요청은 이미 위에서 기존 Job 으로 빠졌으므로,
		// 진행 중이라는 이유로 자기 자신의 재조회가 409 가 되는 일이 없다.
		if (jobs.existsActiveForBusiness(command.businessId())) {
			throw new BusinessException(ErrorCode.SYNC_ALREADY_RUNNING);
		}

		Instant now = clock.instant();
		LocalDate baseDate = LocalDate.ofInstant(now, KST);
		List<SyncJobWriteEntity> created = new ArrayList<>();

		for (DataSourceEntity target : targets) {
			PublicId dataSourceId = new PublicId(target.publicId());
			SyncJobWriteEntity job = SyncJobWriteEntity.queued(
					PublicId.generate(PublicId.Prefix.JOB).value(),
					command.businessId(),
					target.dataSourceId(),
					target.storeId(),
					command.syncType(),
					// 계약에 이 값을 정하는 요청 필드가 없다. 서버가 정한다 —
					// 클라이언트가 SCHEDULE 을 보내 정책을 우회하는 길을 만들지 않는다.
					SyncTrigger.USER,
					OperationScope.of(command.syncType(), dataSourceId),
					command.idempotencyKey(),
					requestHash,
					command.requestId(),
					rangeFor(command.syncType(), target, baseDate),
					now);
			created.add(jobs.save(job));
		}

		SyncJobWriteEntity representative = created.get(0);
		appendSyncRequestedEvent(representative, created, command.requestId(), now);

		return new IntakeResult(representative.publicId(),
				created.stream().map(SyncJobWriteEntity::publicId).toList(),
				command.syncType().jobType(), SyncJobStatus.QUEUED,
				representative.requestedAt(), false);
	}

	/**
	 * 수집 대상 소스를 고른다.
	 *
	 * <p>{@code dataSourceIds} 가 없으면 사업장의 전체 소스다 (sync.md "미지정 시 전체").
	 * 지정됐는데 없는 ID 면 {@code 404} 다 — 조용히 건너뛰면 사용자는 요청한 소스가
	 * 수집된 줄 안다.
	 *
	 * <p>{@code DISCONNECTED} 는 제외한다. {@code ConnectionStatus} 전이표에서 그 행의
	 * SYNC 사건 칸이 전부 비어 있다 — 사용자가 DS-05 로 끊은 소스를 수집이 되살리지 않는다.
	 *
	 * <p><b>{@code INCREMENTAL} 인데 수집 지점이 없는 소스도 제외한다.</b> 마지막 성공 지점
	 * 이후를 가져오는 것이 증분인데 그 지점이 없으면 시작할 자리가 없다. 여기서 36개월을
	 * 대신 가져오면 사용자가 요청하지 않은 최초 수집이 조용히 도는 셈이다.
	 *
	 * @throws BusinessException 남은 소스가 없으면 {@code 422 NO_CONNECTED_DATA_SOURCE}
	 */
	private List<DataSourceEntity> resolveTargets(IntakeCommand command) {
		List<DataSourceEntity> candidates = new ArrayList<>();
		if (command.dataSourcePublicIds() == null || command.dataSourcePublicIds().isEmpty()) {
			candidates.addAll(dataSources.findAllByBusinessIdOrderByCreatedAtAsc(command.businessId()));
		} else {
			// 중복 지정은 소스 하나로 친다 — LinkedHashMap 이 순서를 지키며 중복을 없앤다.
			Map<String, DataSourceEntity> unique = new LinkedHashMap<>();
			for (String publicId : command.dataSourcePublicIds()) {
				DataSourceEntity found = dataSources
						.findByBusinessIdAndPublicId(command.businessId(), publicId)
						.orElseThrow(() -> new BusinessException(ErrorCode.DATA_SOURCE_NOT_FOUND));
				unique.put(found.publicId(), found);
			}
			candidates.addAll(unique.values());
		}

		List<DataSourceEntity> targets = candidates.stream()
				.filter(SyncJobIntake::collectable)
				.filter(source -> command.syncType() != SyncType.INCREMENTAL
						|| source.collectionEndAt() != null
						|| ("HELD_CARD".equals(source.sourceType()) && source.lastSuccessAt() != null))
				// 대표 Job 선정이 결정론적이어야 한다 — 요청 배열 순서에 기대지 않는다.
				.sorted(Comparator.comparingLong(DataSourceEntity::dataSourceId))
				.toList();

		if (targets.isEmpty()) {
			throw new BusinessException(ErrorCode.NO_CONNECTED_DATA_SOURCE);
		}
		return targets;
	}

	/**
	 * 부채 소스인가. 구간 없는 시점 조회라 {@code range_*} 를 NULL 로 둔다 (BE-006).
	 *
	 * <p>계약 밖 {@code source_type} 은 거짓이다 — 모르는 값을 부채로 취급하지 않는다.
	 * 그 소스는 워커가 {@code NOTHING_COLLECTED} 로 끝낸다.
	 */
	private static boolean isLoan(DataSourceEntity source) {
		return SourceKind.fromStorage(source.sourceType())
				.filter(kind -> kind == SourceKind.LOAN)
				.isPresent();
	}

	private static boolean collectable(DataSourceEntity source) {
		return ConnectionStatus.fromStorage(source.connectionStatus())
				.filter(status -> status != ConnectionStatus.DISCONNECTED)
				.isPresent();
	}

	/**
	 * 소스별 수집 구간.
	 *
	 * <p>{@code INITIAL} 은 기준일 이전 36개월이다. 호출자가 범위를 줄이는 파라미터는 없다.
	 *
	 * <p>{@code INCREMENTAL} 은 마지막 수집 지점부터다 — 그 날을 <b>포함</b>해 다시 조회한다
	 * (Watermark + Overlap Window). 겹치는 하루는 {@code source_record} 유니크가 흡수하고,
	 * 그 대신 제공자가 나중에 추가·정정한 그 날의 거래를 놓치지 않는다.
	 */
	private CollectionRange rangeFor(SyncType type, DataSourceEntity source, LocalDate baseDate) {
		if ("HELD_CARD".equals(source.sourceType()) && type == SyncType.INCREMENTAL) {
			Instant original = jobs.firstRequestedStart(source.businessId(), source.dataSourceId());
			LocalDate floor = baseDate.minusMonths(CollectionRange.MAX_MONTHS);
			LocalDate from = original == null ? floor : LocalDate.ofInstant(original, KST);
			return new CollectionRange(from.isBefore(floor) ? floor : from, baseDate);
		}
		if (isLoan(source)) {
			// 부채는 시점 조회다. 구간이 없어 NULL 이고 컬럼도 NULL 을 허용한다 (BE-006).
			// 36개월을 넣으면 DS-01 이 "그 구간의 부채 자료를 확보했다" 로 읽는다.
			return null;
		}
		if (type == SyncType.INITIAL) {
			return CollectionRange.initial(baseDate);
		}
		// 저장된 끝은 exclusive 다. 그대로 날짜로 바꾸면 하루 미래를 가리킨다 (S15P21A308-472).
		return CollectionRange.incremental(
				CollectionRange.lastCollectedDate(source.collectionEndAt(), KST), baseDate);
	}

	/**
	 * 같은 트랜잭션에서 {@code FINANCIAL_SYNC_REQUESTED} 를 적재한다 (NFR-020).
	 *
	 * <p><b>실행 신호가 아니다.</b> 워커는 {@code @Scheduled} 스윕이 깨운다 (sync/README).
	 * 이 이벤트는 다른 서비스가 "수집이 시작됐다" 를 알기 위한 것이다 —
	 * Kafka 가 죽어 있어도 수집은 도는 것이 이 설계의 요점이다.
	 *
	 * <p>payload 에 형제 {@code jobId} 를 전부 싣는다. 대표 하나만 실으면 구독자가
	 * 나머지 소스의 수집을 알 방법이 없다.
	 */
	private void appendSyncRequestedEvent(SyncJobWriteEntity representative,
			List<SyncJobWriteEntity> siblings, String requestId, Instant now) {

		outbox.append(
				"SYNC_JOB",
				representative.publicId(),
				Topics.FINANCIAL_SYNC_REQUESTED,
				representative.businessId(),
				Map.of(
						"jobId", representative.publicId(),
						"jobType", representative.jobType(),
						"jobIds", siblings.stream().map(SyncJobWriteEntity::publicId).toList(),
						"requestId", requestId == null ? "" : requestId),
				now);
	}

	/** 경합에서 진 쪽의 재해석. 이긴 쪽이 commit 했으므로 그 형제들을 돌려준다. */
	IntakeResult resolveExisting(long businessId, String idempotencyKey, SyncRequestHash requestHash) {
		List<SyncJobWriteEntity> existing = jobs
				.findAllByBusinessIdAndIdempotencyKeyOrderByDataSourceIdAsc(businessId, idempotencyKey);
		if (existing.isEmpty()) {
			throw new IllegalStateException(
					"UNIQUE 충돌이 났는데 기존 Job 이 없다 — 제약과 조회 범위가 어긋났다");
		}
		return asExisting(existing, requestHash);
	}

	/**
	 * 기존 형제들을 응답으로 만든다.
	 *
	 * <p>요청 해시가 다르면 {@code 409} 다. <b>형제 전체가 같은 해시를 갖는다</b>는 것이
	 * 전제이므로 대표 하나만 대조하면 된다.
	 */
	private IntakeResult asExisting(List<SyncJobWriteEntity> siblings, SyncRequestHash requestHash) {
		SyncJobWriteEntity representative = siblings.get(0);
		if (!requestHash.value().equals(representative.requestHash())) {
			throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
		}
		SyncJobStatus status = SyncJobStatus.aggregate(
				siblings.stream().map(SyncJobWriteEntity::status).toList());
		return new IntakeResult(representative.publicId(),
				siblings.stream().map(SyncJobWriteEntity::publicId).toList(),
				representative.jobType(), status, representative.requestedAt(), true);
	}

	/**
	 * 접수 요청.
	 *
	 * @param dataSourcePublicIds 대상 소스. {@code null} 이거나 비어 있으면 전체다
	 * @param requestId {@code X-Request-Id}. 없으면 상위에서 만들어 넘긴다 (NFR-024)
	 */
	public record IntakeCommand(long businessId, SyncType syncType,
			List<String> dataSourcePublicIds, String idempotencyKey, String requestId) {
	}

	/**
	 * 접수 결과.
	 *
	 * @param jobId 대표 Job ({@code data_source_id} 오름차순 첫 행)
	 * @param jobIds <b>형제 전체.</b> 대표 하나만 주면 호출자가 나머지 소스의 수집을 알 방법이
	 *     없다 — Outbox payload 에 형제를 전부 실은 것과 같은 이유다. 순서는 대표가 맨 앞
	 * @param status 형제 집계 상태. 신규 접수면 언제나 {@code QUEUED} 다
	 * @param reused {@code true} 면 같은 키의 기존 접수다 — 응답은 {@code 200}, 아니면 {@code 202}
	 */
	public record IntakeResult(String jobId, List<String> jobIds, String type,
			SyncJobStatus status, Instant acceptedAt, boolean reused) {

		public IntakeResult {
			jobIds = List.copyOf(jobIds);
		}
	}
}
