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
import com.ssafy.apseogage.financial.sync.domain.SyncJobStatus;
import com.ssafy.apseogage.financial.sync.domain.SyncRequestHash;
import com.ssafy.apseogage.financial.sync.domain.SyncTrigger;
import com.ssafy.apseogage.financial.sync.domain.SyncType;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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
 * 형제 집계 읽기 모델.
 *
 * <p>보는 것은 <b>조합</b>이다 — 형제 상태가 섞였을 때 무엇이 나가는지, 그리고 "아직 안 끝났다"
 * 와 "끝났는데 덜 받았다" 가 갈리는지.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SyncJobStatusServiceTest {

	private static final long BUSINESS = 9200L;
	private static final long OTHER_BUSINESS = 9201L;

	/** 전 슬라이스가 완전한 진행 기록. */
	private static final String COMPLETE_PROGRESS = """
			{"stage":"ACCOUNT_FETCH","slices":[{"externalAccountId":"tok-1",
			"requestedFrom":"2023-09-14","requestedTo":"2026-09-14","declaredCount":10,
			"receivedCount":10,"complete":true,"failure":null}]}""";

	/** 제공자가 10건이라 했는데 8건만 온 기록. */
	private static final String PARTIAL_PROGRESS = """
			{"stage":"ACCOUNT_FETCH","slices":[{"externalAccountId":"tok-1",
			"requestedFrom":"2023-09-14","requestedTo":"2026-09-14","declaredCount":10,
			"receivedCount":8,"complete":false,"failure":null}]}""";

	@Autowired
	private SyncJobStatusService service;

	@Autowired
	private SyncJobWriteRepository jobs;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	private String key;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.sync_job WHERE business_id IN (?, ?)",
				BUSINESS, OTHER_BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id IN (?, ?)",
				BUSINESS, OTHER_BUSINESS);
		key = UUID.randomUUID().toString();
	}

	// ─────────────────────────────────────────────────────────
	// 형제 상태 조합
	// ─────────────────────────────────────────────────────────

	@Test
	@DisplayName("전부 성공하고 전부 완전하면 SUCCEEDED · partial 아님")
	void allSucceededAndComplete() {
		List<String> ids = siblings(BUSINESS, 2);
		succeed(ids.get(0), COMPLETE_PROGRESS);
		succeed(ids.get(1), COMPLETE_PROGRESS);

		SyncJobStatusView view = service.find(BUSINESS, ids.get(0));

		assertThat(view.status()).isEqualTo(SyncJobStatus.SUCCEEDED);
		assertThat(view.partial()).isFalse();
		assertThat(view.completedAt()).as("전부 끝났으면 완료 시각이 있다").isNotNull();
		assertThat(view.sources()).hasSize(2);
	}

	@Test
	@DisplayName("일부가 덜 받았으면 SUCCEEDED 이지만 partial 이다 — 화면이 '완료' 로만 읽으면 안 된다")
	void partialIsDistinguishedFromComplete() {
		List<String> ids = siblings(BUSINESS, 2);
		succeed(ids.get(0), COMPLETE_PROGRESS);
		succeed(ids.get(1), PARTIAL_PROGRESS);

		SyncJobStatusView view = service.find(BUSINESS, ids.get(0));

		assertThat(view.status()).isEqualTo(SyncJobStatus.SUCCEEDED);
		assertThat(view.partial()).isTrue();
		assertThat(view.sources()).extracting(SyncJobStatusView.SourceProgress::partial)
				.containsExactly(false, true);
	}

	@Test
	@DisplayName("하나가 진행 중이면 RUNNING — 실패한 형제가 있어도 그렇다")
	void runningWinsOverFailed() {
		List<String> ids = siblings(BUSINESS, 2);
		fail(ids.get(0), "EXTERNAL_AUTH_FAILED");
		run(ids.get(1));

		SyncJobStatusView view = service.find(BUSINESS, ids.get(0));

		// 여기서 FAILED 를 내면 프런트가 종료로 보고 폴링을 멈추는데 남은 형제는 계속 수집한다.
		assertThat(view.status()).isEqualTo(SyncJobStatus.RUNNING);
		assertThat(view.completedAt()).as("안 끝났으면 완료 시각이 없다").isNull();
	}

	@Test
	@DisplayName("전부 종료됐고 하나가 실패면 FAILED")
	void failedWhenAnyFailedAfterAllTerminated() {
		List<String> ids = siblings(BUSINESS, 2);
		succeed(ids.get(0), COMPLETE_PROGRESS);
		fail(ids.get(1), "EXTERNAL_PROVIDER_UNAVAILABLE");

		assertThat(service.find(BUSINESS, ids.get(0)).status()).isEqualTo(SyncJobStatus.FAILED);
	}

	@Test
	@DisplayName("전부 실패해도 소스별 사유가 남는다")
	void allFailedKeepsPerSourceReason() {
		List<String> ids = siblings(BUSINESS, 2);
		fail(ids.get(0), "EXTERNAL_AUTH_FAILED");
		fail(ids.get(1), "EXTERNAL_AUTH_FAILED");

		SyncJobStatusView view = service.find(BUSINESS, ids.get(0));

		assertThat(view.status()).isEqualTo(SyncJobStatus.FAILED);
		assertThat(view.sources()).extracting(SyncJobStatusView.SourceProgress::errorCode)
				.containsOnly("EXTERNAL_AUTH_FAILED");
	}

	@Test
	@DisplayName("접수 직후 전부 QUEUED 면 QUEUED 다 — RUNNING 으로 보이지 않는다")
	void allQueuedStaysQueued() {
		List<String> ids = siblings(BUSINESS, 2);

		assertThat(service.find(BUSINESS, ids.get(0)).status()).isEqualTo(SyncJobStatus.QUEUED);
	}

	// ─────────────────────────────────────────────────────────
	// 조회 경로
	// ─────────────────────────────────────────────────────────

	@Test
	@DisplayName("비대표 형제의 jobId 로 물어도 같은 집합이 나온다")
	void anySiblingIdResolvesTheWholeSet() {
		List<String> ids = siblings(BUSINESS, 3);

		SyncJobStatusView byLast = service.find(BUSINESS, ids.get(2));

		assertThat(byLast.sources()).hasSize(3);
		assertThat(byLast.requestedJobId()).isEqualTo(ids.get(2));
		assertThat(byLast.jobId()).as("대표는 data_source_id 오름차순 첫 행이다")
				.isEqualTo(ids.get(0));
	}

	@Test
	@DisplayName("소스 식별자는 공개 ID 다 — 내부 PK 가 나가지 않는다")
	void exposesPublicDataSourceId() {
		List<String> ids = siblings(BUSINESS, 1);

		assertThat(service.find(BUSINESS, ids.get(0)).sources())
				.allSatisfy(source -> assertThat(source.dataSourceId()).startsWith("ds_"));
	}

	@Test
	@DisplayName("다른 사업장의 jobId 는 404 다 — 존재 여부도 숨긴다")
	void otherBusinessJobIsNotFound() {
		List<String> mine = siblings(OTHER_BUSINESS, 1);

		assertThatThrownBy(() -> service.find(BUSINESS, mine.get(0)))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.JOB_NOT_FOUND);
	}

	@Test
	@DisplayName("모양이 어긋난 stage_progress 는 500 이 아니라 '부분 아님' 으로 답한다")
	void unreadableStageProgressDoesNotBreakTheQuery() {
		List<String> ids = siblings(BUSINESS, 1);
		// 컬럼이 jsonb 라 깨진 텍스트는 애초에 저장되지 않는다. 실제 위험은 스키마가
		// 어긋나는 쪽이다 — 여기서는 NOT NULL 인 필드가 비어 도메인 검증에 걸린다.
		succeed(ids.get(0), """
				{"stage":"ACCOUNT_FETCH","slices":[{"externalAccountId":null,
				"requestedFrom":"2023-09-14","requestedTo":"2026-09-14","declaredCount":0,
				"receivedCount":0,"complete":false,"failure":null}]}""");

		SyncJobStatusView view = service.find(BUSINESS, ids.get(0));

		assertThat(view.status()).isEqualTo(SyncJobStatus.SUCCEEDED);
		assertThat(view.partial()).as("모르는 것을 '덜 받았다' 로 단정하지 않는다").isFalse();
	}

	// ─────────────────────────────────────────────────────────
	// 보조
	// ─────────────────────────────────────────────────────────

	/** 같은 키를 공유하는 형제 Job 을 소스 수만큼 만든다. */
	private List<String> siblings(long businessId, int count) {
		SyncRequestHash hash = SyncRequestHash.of(SyncType.INITIAL,
				List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE)));
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			String sourcePublicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
			long sourceId = insertDataSource(businessId, sourcePublicId);
			SyncJobWriteEntity job = SyncJobWriteEntity.queued(
					PublicId.generate(PublicId.Prefix.JOB).value(), businessId, sourceId, null,
					SyncType.INITIAL, SyncTrigger.USER,
					OperationScope.of(SyncType.INITIAL, new PublicId(sourcePublicId)),
					key, hash, "req-" + key,
					CollectionRange.initial(LocalDate.now()), Instant.now());
			ids.add(transaction.execute(status -> jobs.save(job)).publicId());
		}
		return ids;
	}

	private long insertDataSource(long businessId, String publicId) {
		jdbc.update("""
				INSERT INTO financial.data_source
				  (business_id, source_type, connection_status, is_mock, public_id,
				   provides_item_level_sales, provider, created_at, updated_at)
				VALUES (?, 'BANK_ACCOUNT', 'CONNECTED', true, ?, false, 'MOCK', now(), now())
				""", businessId, publicId);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	private void run(String jobId) {
		jdbc.update("UPDATE financial.sync_job SET status = 'RUNNING', worker_id = 'w',"
				+ " attempt_no = 1 WHERE public_id = ?", jobId);
	}

	private void succeed(String jobId, String stageProgress) {
		jdbc.update("UPDATE financial.sync_job SET status = 'SUCCEEDED', completed_at = now(),"
				+ " stage_progress = ?::jsonb, processed_count = 10 WHERE public_id = ?",
				stageProgress, jobId);
	}

	private void fail(String jobId, String errorCode) {
		jdbc.update("UPDATE financial.sync_job SET status = 'FAILED', completed_at = now(),"
				+ " error_code = ?, attempt_no = max_retries WHERE public_id = ?", errorCode, jobId);
	}
}
