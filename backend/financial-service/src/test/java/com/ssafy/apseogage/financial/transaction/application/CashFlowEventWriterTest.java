package com.ssafy.apseogage.financial.transaction.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.transaction.domain.BankTransactionNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordRef;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordType;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

/**
 * 적재와 상태 전이가 <b>DB 에서</b> 무엇을 보장하는가.
 *
 * <p>워커를 통한 왕복은 {@code SyncJobWorkerTest} 가 본다. 여기서는 그 경로로는 만들기
 * 어려운 상태 — 타 사업장 원본, 변환 실패, 이벤트만 있고 원본은 {@code RECEIVED} 인 중간
 * 상태 — 를 직접 만들어 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class CashFlowEventWriterTest {

	private static final long BUSINESS = 9600L;
	private static final long OTHER_BUSINESS = 9601L;

	@Autowired
	private CashFlowEventWriter writer;

	@Autowired
	private BankTransactionNormalizer normalizer;

	@Autowired
	private JdbcTemplate jdbc;

	private long dataSourceId;

	@BeforeEach
	void setUp() {
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", business);
		}
		dataSourceId = insertDataSource(BUSINESS);
	}

	@Test
	@DisplayName("이벤트를 만들고 원본을 NORMALIZED 로 올린다")
	void createsEventAndMovesStatus() {
		long recordId = insertRecord(BUSINESS, dataSourceId);

		assertThat(writer.write(normalizer, ref(BUSINESS, recordId), transaction()))
				.isEqualTo(CashFlowWriteResult.CREATED);

		assertThat(events(BUSINESS)).isEqualTo(1);
		assertThat(statusOf(recordId)).isEqualTo("NORMALIZED");
	}

	@Test
	@DisplayName("같은 원본을 두 번 넣어도 이벤트가 늘지 않는다 (FR-NORM-001)")
	void secondCallIsAlreadyPresent() {
		long recordId = insertRecord(BUSINESS, dataSourceId);
		writer.write(normalizer, ref(BUSINESS, recordId), transaction());

		assertThat(writer.write(normalizer, ref(BUSINESS, recordId), transaction()))
				.as("예외가 아니라 판정 결과다").isEqualTo(CashFlowWriteResult.ALREADY_PRESENT);
		assertThat(events(BUSINESS)).isEqualTo(1);
	}

	@Test
	@DisplayName("이벤트만 있고 원본이 RECEIVED 인 중간 상태를 다음 호출이 정리한다")
	void repairsHalfDoneTransition() {
		long recordId = insertRecord(BUSINESS, dataSourceId);
		writer.write(normalizer, ref(BUSINESS, recordId), transaction());
		// 이전 실행이 전이 직전에 죽은 상태를 만든다.
		jdbc.update("UPDATE financial.source_record SET record_status = 'RECEIVED'"
				+ " WHERE source_record_id = ?", recordId);

		assertThat(writer.write(normalizer, ref(BUSINESS, recordId), transaction()))
				.isEqualTo(CashFlowWriteResult.ALREADY_PRESENT);

		assertThat(statusOf(recordId)).as("이벤트가 있으면 원본도 따라가야 한다").isEqualTo("NORMALIZED");
		assertThat(events(BUSINESS)).isEqualTo(1);
	}

	@Test
	@DisplayName("변환하지 못한 원본은 FAILED 로 남고 이벤트가 생기지 않는다 (BE-014)")
	void failedNormalizationMarksTheRecord() {
		long recordId = insertRecord(BUSINESS, dataSourceId);
		// 발생 시각 없는 OBSERVED 는 완료 기준을 어긴다 (FR-NORM-001).
		NormalizedTransaction undated = new NormalizedTransaction(BUSINESS,
				ProviderCode.SSAFY_FINANCE, "acct-token", "rec-1", null, Direction.OUT, 100L,
				null, "이체", null, Map.of());

		assertThat(writer.write(normalizer, ref(BUSINESS, recordId), undated))
				.isEqualTo(CashFlowWriteResult.FAILED);

		assertThat(events(BUSINESS)).isZero();
		// BE-013 은 여기서 RECEIVED 로 뒀다. 티켓의 "변환 실패 원본은 오류 상태로 보존한다"
		// 를 만족시키려면 상태로 남아야 한다. 재시도는 막히지 않는다 — 다음 테스트가 본다.
		assertThat(statusOf(recordId)).isEqualTo("FAILED");
	}

	@Test
	@DisplayName("FAILED 여도 다시 시도할 수 있고 성공하면 NORMALIZED 로 올라간다 (BE-014)")
	void failedRecordIsStillRetryable() {
		long recordId = insertRecord(BUSINESS, dataSourceId);
		NormalizedTransaction undated = new NormalizedTransaction(BUSINESS,
				ProviderCode.SSAFY_FINANCE, "acct-token", "rec-1", null, Direction.OUT, 100L,
				null, "이체", null, Map.of());
		writer.write(normalizer, ref(BUSINESS, recordId), undated);
		assertThat(statusOf(recordId)).isEqualTo("FAILED");

		assertThat(writer.write(normalizer, ref(BUSINESS, recordId), transaction()))
				.as("FAILED 가 재시도를 막지 않는다").isEqualTo(CashFlowWriteResult.CREATED);
		assertThat(statusOf(recordId)).isEqualTo("NORMALIZED");
	}

	@Test
	@DisplayName("타 사업장 원본으로 이벤트나 멱등 키를 선점하지 못한다 (NFR-007)")
	void otherBusinessRecordIsUntouched() {
		long theirDataSource = insertDataSource(OTHER_BUSINESS);
		long theirRecord = insertRecord(OTHER_BUSINESS, theirDataSource);

		// 우리 사업장 번호로 남의 원본을 전이시키려 한다.
		assertThat(writer.write(normalizer, ref(BUSINESS, theirRecord), transaction()))
				.isEqualTo(CashFlowWriteResult.FAILED);

		assertThat(events(BUSINESS)).isZero();
		assertThat(events(OTHER_BUSINESS)).isZero();
		assertThat(statusOf(theirRecord)).isEqualTo("RECEIVED");

		assertThat(writer.write(normalizer, ref(OTHER_BUSINESS, theirRecord), transaction(OTHER_BUSINESS)))
				.as("잘못된 호출이 정당한 소유자의 생성을 막지 않는다")
				.isEqualTo(CashFlowWriteResult.CREATED);
		assertThat(events(OTHER_BUSINESS)).isEqualTo(1);
		assertThat(statusOf(theirRecord)).isEqualTo("NORMALIZED");
	}

	@Test
	@DisplayName("DB 원본 종류와 참조 종류가 다르면 적재하지 않는다")
	void rejectsMismatchedSourceType() {
		long recordId = insertRecord(BUSINESS, dataSourceId);
		jdbc.update("UPDATE financial.source_record SET record_type = 'POS_SALE'"
				+ " WHERE source_record_id = ?", recordId);

		assertThat(writer.write(normalizer, ref(BUSINESS, recordId), transaction()))
				.isEqualTo(CashFlowWriteResult.FAILED);
		assertThat(events(BUSINESS)).isZero();
		assertThat(statusOf(recordId)).isEqualTo("RECEIVED");
	}

	@Test
	@DisplayName("삭제되거나 없는 원본은 DB 오류나 정상 중복으로 처리하지 않는다")
	void rejectsMissingSource() {
		long recordId = insertRecord(BUSINESS, dataSourceId);
		jdbc.update("DELETE FROM financial.source_record WHERE source_record_id = ?", recordId);

		assertThat(writer.write(normalizer, ref(BUSINESS, recordId), transaction()))
				.isEqualTo(CashFlowWriteResult.FAILED);
		assertThat(events(BUSINESS)).isZero();
	}

	@Test
	@DisplayName("변환기가 준 부가 정보가 없어도 변환 규칙의 판은 남는다 (BE-014)")
	void metadataCarriesTheRuleEvenWhenNormalizerAddsNothing() {
		long recordId = insertRecord(BUSINESS, dataSourceId);
		writer.write(normalizer, ref(BUSINESS, recordId), transaction());

		// BE-013 은 여기서 컬럼이 NULL 이었다. 빈 객체 {} 를 넣지 않는다는 규칙은 그대로이고,
		// 바뀐 것은 이제 언제나 넣을 값이 둘 있다는 것이다 (field-mapping §0.2).
		assertThat(jdbc.queryForObject("SELECT event_metadata->>'normalizerId'"
				+ " FROM financial.cash_flow_event WHERE source_record_id = ?",
				String.class, recordId)).isEqualTo("BANK_TRANSACTION");
		assertThat(jdbc.queryForObject("SELECT (event_metadata->>'mappingVersion')::int"
				+ " FROM financial.cash_flow_event WHERE source_record_id = ?",
				Integer.class, recordId)).isEqualTo(2);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private SourceRecordRef ref(long businessId, long recordId) {
		return new SourceRecordRef(businessId, null, recordId, SourceRecordType.BANK_TRANSACTION);
	}

	private NormalizedTransaction transaction() {
		return transaction(BUSINESS);
	}

	private NormalizedTransaction transaction(long businessId) {
		return new NormalizedTransaction(businessId, ProviderCode.SSAFY_FINANCE, "acct-token",
				"rec-1", OffsetDateTime.now(ZoneOffset.UTC), Direction.OUT, 2_500_000L, null,
				"이체", null, Map.of());
	}

	private long insertDataSource(long businessId) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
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

	private long insertRecord(long businessId, long sourceId) {
		String external = "ext-" + UUID.randomUUID();
		jdbc.update("""
				INSERT INTO financial.source_record
				  (data_source_id, business_id, external_record_id, record_type, occurred_at,
				   received_at, record_status, created_at, updated_at)
				VALUES (?, ?, ?, 'BANK_TRANSACTION', now(), now(), 'RECEIVED', now(), now())
				""", sourceId, businessId, external);
		return jdbc.queryForObject(
				"SELECT source_record_id FROM financial.source_record WHERE external_record_id = ?",
				Long.class, external);
	}

	private int events(long businessId) {
		return jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event"
				+ " WHERE business_id = ?", Integer.class, businessId);
	}

	private String statusOf(long recordId) {
		return jdbc.queryForObject("SELECT record_status FROM financial.source_record"
				+ " WHERE source_record_id = ?", String.class, recordId);
	}
}
