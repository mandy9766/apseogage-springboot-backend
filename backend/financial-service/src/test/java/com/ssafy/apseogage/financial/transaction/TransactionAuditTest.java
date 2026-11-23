package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.transaction.application.CashFlowEventWriter;
import com.ssafy.apseogage.financial.transaction.application.CashFlowWriteResult;
import com.ssafy.apseogage.financial.transaction.application.TransactionAuditService;
import com.ssafy.apseogage.financial.transaction.domain.BankTransactionNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.NormalizationRule;
import com.ssafy.apseogage.financial.transaction.domain.PosDailySales;
import com.ssafy.apseogage.financial.transaction.domain.PosSaleNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordRef;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordType;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionAuditResponse;
import java.time.LocalDate;
import tools.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 원본 출처·신뢰도·정규화 감사 추적 (BE-014 · TX-10 · FR-NORM-001·008·011).
 *
 * <p>변환 실패 상태 전이는 {@code CashFlowEventWriterTest} 가 본다. 여기서는 조회 계약과
 * 얼려진 감사 축을 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TransactionAuditTest {

	private static final long BUSINESS = 9640L;
	private static final long OTHER_BUSINESS = 9641L;
	private static final long STORE = 9642L;
	private static final long OTHER_STORE = 9643L;

	@Autowired
	private TransactionAuditService audit;

	@Autowired
	private ObjectMapper json;

	@Autowired
	private CashFlowEventWriter writer;

	@Autowired
	private BankTransactionNormalizer bankNormalizer;

	@Autowired
	private PosSaleNormalizer posNormalizer;

	@Autowired
	private JdbcTemplate jdbc;

	private long dataSourceId;

	@BeforeEach
	void setUp() {
		// 순서가 있다. financial_twin_cash_flow 가 cash_flow_event 를 FK 로 잡고 있고,
		// 격리 테스트가 남의 Twin 에 우리 이벤트를 넣으므로 사업장별로 지우면 안 된다 —
		// 한쪽을 지울 때 다른 쪽 버전이 아직 그 이벤트를 가리킨다.
		jdbc.update("""
				DELETE FROM financial.financial_twin_cash_flow f
				 USING financial.cash_flow_event e
				 WHERE f.source_cash_flow_event_id = e.cash_flow_event_id
				   AND e.business_id IN (?, ?)
				""", BUSINESS, OTHER_BUSINESS);
		jdbc.update("""
				DELETE FROM financial.financial_twin_cash_flow f
				 USING financial.financial_twin_version v, financial.financial_twin t
				 WHERE f.twin_version_id = v.twin_version_id
				   AND v.financial_twin_id = t.financial_twin_id
				   AND t.business_id IN (?, ?)
				""", BUSINESS, OTHER_BUSINESS);
		jdbc.update("""
				DELETE FROM financial.financial_twin_version v
				 USING financial.financial_twin t
				 WHERE v.financial_twin_id = t.financial_twin_id
				   AND t.business_id IN (?, ?)
				""", BUSINESS, OTHER_BUSINESS);
		for (long business : new long[] {BUSINESS, OTHER_BUSINESS}) {
			jdbc.update("DELETE FROM financial.financial_twin WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", business);
			jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", business);
		}
		dataSourceId = insertDataSource(BUSINESS);
	}

	@Test
	@DisplayName("변환 규칙과 판이 이벤트에 남는다 — 계좌 (field-mapping §0.2)")
	void bankEventCarriesItsRule() {
		String eventId = normalizedBankEvent();

		var found = audit.read(BUSINESS, STORE, eventId);

		assertThat(found.transformation()).isNotNull();
		assertThat(found.transformation().normalizerId())
				.isEqualTo(NormalizationRule.BANK_TRANSACTION.name());
		assertThat(found.transformation().mappingVersion()).isEqualTo(2);
	}

	@Test
	@DisplayName("판이 변환기가 넣은 부가 정보를 밀어내지 않는다 — POS")
	void posEventKeepsBothRuleAndItsOwnMetadata() {
		long recordId = insertRecord(BUSINESS, dataSourceId, "POS_SALE", "pos-1");
		writer.write(posNormalizer, posRef(recordId), posSales(120_000L));
		String eventId = publicIdOf(recordId);

		var found = audit.read(BUSINESS, STORE, eventId);

		assertThat(found.transformation().normalizerId())
				.isEqualTo(NormalizationRule.POS_SALE.name());
		// §7.1 이 남기라고 한 값이 그대로 있어야 한다.
		assertThat(found.transformation().derivedOccurredAt()).isTrue();
		assertThat(jdbc.queryForObject("SELECT event_metadata->>'paymentMethod'"
				+ " FROM financial.cash_flow_event WHERE public_id = ?", String.class, eventId))
				.isEqualTo("CARD");
	}

	@Test
	@DisplayName("BE-014 이전에 변환된 행은 transformation 이 통째로 빠진다")
	void olderRowHasNoTransformation() {
		String eventId = normalizedBankEvent();
		// 이 티켓 이전 상태를 만든다. backfill 하지 않기로 했으므로 실제로 이런 행이 남는다.
		jdbc.update("UPDATE financial.cash_flow_event SET event_metadata = NULL"
				+ " WHERE public_id = ?", eventId);

		// 빈 객체를 내면 "판을 모른다" 와 "판이 없다" 가 섞인다.
		assertThat(audit.read(BUSINESS, STORE, eventId).transformation()).isNull();
	}

	@Test
	@DisplayName("원본 소스·행·거래를 역추적할 수 있다 (FR-NORM-001 인수조건)")
	void originIsTraceable() {
		String eventId = normalizedBankEvent();

		var origin = audit.read(BUSINESS, STORE, eventId).origin();

		assertThat(origin).isNotNull();
		assertThat(origin.recordType()).isEqualTo("BANK_TRANSACTION");
		assertThat(origin.externalRecordId()).isEqualTo("ext-1");
		assertThat(origin.dedupBasis()).isEqualTo("EXTERNAL_RECORD_ID");
		assertThat(origin.payloadLocation()).isEqualTo("raw/ext-1.json");
		assertThat(origin.payloadHash()).isEqualTo("hash-1");
		assertThat(origin.recordStatus()).isEqualTo("NORMALIZED");
		// 연결은 공개 ID 로 나간다. 내부 PK 를 내지 않는다.
		assertThat(origin.dataSourceId()).startsWith("ds_");
	}

	@Test
	@DisplayName("제공자 식별자가 없으면 지문으로 판정했다고 낸다 (field-mapping §1.2)")
	void fingerprintBasisIsReported() {
		long recordId = insertFingerprintRecord(BUSINESS, dataSourceId);
		writer.write(bankNormalizer, bankRef(recordId), transaction());

		var origin = audit.read(BUSINESS, STORE, publicIdOf(recordId)).origin();

		assertThat(origin.externalRecordId()).isNull();
		assertThat(origin.dedupBasis()).isEqualTo("FINGERPRINT");
	}

	@Test
	@DisplayName("원본 없는 이벤트는 origin 이 통째로 빠진다 (BE-011 예정)")
	void eventWithoutOriginHasNoOriginBlock() {
		String eventId = insertUserPlannedEvent();

		var found = audit.read(BUSINESS, STORE, eventId);

		assertThat(found.origin()).isNull();
		assertThat(found.flowStatus()).isEqualTo("PLANNED");
	}

	@Test
	@DisplayName("사용자 확인 여부와 추정 신뢰도를 낸다 (FR-NORM-008 · 011)")
	void classificationEvidenceIsReported() {
		String eventId = normalizedBankEvent();
		// AI-007 이 값을 채우기 전까지 신뢰도는 NULL 이다. 채워졌을 때 나가는지를 본다.
		jdbc.update("UPDATE financial.cash_flow_event"
				+ " SET classification_confidence = 0.9100, user_confirmed = true,"
				+ "     classification_source = 'USER_INPUT', classification_version = 3"
				+ " WHERE public_id = ?", eventId);

		var classification = audit.read(BUSINESS, STORE, eventId).classification();

		assertThat(classification.confidence()).isEqualByComparingTo("0.9100");
		assertThat(classification.userConfirmed()).isTrue();
		assertThat(classification.source()).isEqualTo("USER_INPUT");
		assertThat(classification.version()).isEqualTo(3L);
	}

	@Test
	@DisplayName("분류하지 않은 거래의 신뢰도는 지어내지 않는다 (G1 · FR-NORM-009)")
	void unclassifiedHasNoConfidence() {
		var classification = audit.read(BUSINESS, STORE, normalizedBankEvent()).classification();

		assertThat(classification.source()).isEqualTo("UNCLASSIFIED");
		assertThat(classification.confidence()).isNull();
		assertThat(classification.category()).isEqualTo("UNKNOWN");
	}

	@Test
	@DisplayName("Twin 버전에 감사 축이 얼려진다 (V17·V19 · FR-TWIN-004)")
	void snapshotFreezesTheAuditAxis() {
		String eventId = normalizedBankEvent();
		long eventPk = eventPkOf(eventId);
		long versionId = insertTwinVersion(BUSINESS, 18L);
		copyIntoVersion(versionId, eventPk);

		// 버전을 만든 뒤 분류가 바뀐다. 얼려진 값은 그대로여야 한다.
		jdbc.update("UPDATE financial.cash_flow_event"
				+ " SET classification_source = 'USER_INPUT', user_confirmed = true"
				+ " WHERE public_id = ?", eventId);

		var found = audit.read(BUSINESS, STORE, eventId);

		assertThat(found.classification().source()).isEqualTo("USER_INPUT");
		assertThat(found.snapshots()).hasSize(1);
		var snapshot = found.snapshots().get(0);
		assertThat(snapshot.versionNo()).isEqualTo(18L);
		assertThat(snapshot.classificationSource())
				.as("버전을 만들 때의 값이지 오늘의 값이 아니다").isEqualTo("UNCLASSIFIED");
		assertThat(snapshot.userConfirmed()).isFalse();
		// 버전의 공개 식별자는 SNAPSHOT 접두어다 (TwinVersionWriter).
		assertThat(snapshot.twinVersionId()).startsWith("snp_");
	}

	@Test
	@DisplayName("컬럼이 생기기 전 버전의 감사 축은 NULL 이고 false 로 내지 않는다")
	void olderSnapshotKeepsNullApart() {
		String eventId = normalizedBankEvent();
		long eventPk = eventPkOf(eventId);
		long versionId = insertTwinVersion(BUSINESS, 7L);
		copyIntoVersion(versionId, eventPk);
		// backfill 하지 않기로 했으므로 실제로 이런 행이 남는다.
		jdbc.update("UPDATE financial.financial_twin_cash_flow"
				+ " SET classification_source = NULL, user_confirmed = NULL, source_record_id = NULL"
				+ " WHERE twin_version_id = ?", versionId);

		var snapshot = audit.read(BUSINESS, STORE, eventId).snapshots().get(0);

		// 원시 boolean 이면 미기록이 "확정하지 않았다" 와 섞인다.
		assertThat(snapshot.userConfirmed()).isNull();
		assertThat(snapshot.classificationSource()).isNull();
	}

	@Test
	@DisplayName("스냅샷은 최근 버전부터 20건까지만 낸다")
	void snapshotsAreCapped() {
		String eventId = normalizedBankEvent();
		long eventPk = eventPkOf(eventId);
		for (long versionNo = 1; versionNo <= 25; versionNo++) {
			copyIntoVersion(insertTwinVersion(BUSINESS, versionNo), eventPk);
		}

		var snapshots = audit.read(BUSINESS, STORE, eventId).snapshots();

		assertThat(snapshots).hasSize(20);
		assertThat(snapshots.get(0).versionNo()).as("최근 것부터다").isEqualTo(25L);
	}

	@Test
	@DisplayName("타 사업장 이벤트는 404 다 — 403 이 아니다 (NFR-007)")
	void otherBusinessIsNotFound() {
		long theirDataSource = insertDataSource(OTHER_BUSINESS);
		long theirRecord = insertRecord(OTHER_BUSINESS, theirDataSource, "BANK_TRANSACTION", "ext-x");
		writer.write(bankNormalizer,
				new SourceRecordRef(OTHER_BUSINESS, null, theirRecord, SourceRecordType.BANK_TRANSACTION),
				transaction(OTHER_BUSINESS));
		String theirEvent = publicIdOf(theirRecord);

		assertThatThrownBy(() -> audit.read(BUSINESS, STORE, theirEvent))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
	}

	@Test
	@DisplayName("같은 사업장이라도 다른 매장 이벤트는 404 다 (NFR-007)")
	void otherStoreInSameBusinessIsNotFound() {
		String eventId = normalizedBankEvent();
		// 경로의 매장을 범위 조건으로 쓰지 않으면 이 조회가 통과한다 — 그것이 리뷰가 잡은 결함이다.
		jdbc.update("UPDATE financial.cash_flow_event SET store_id = ? WHERE public_id = ?",
				OTHER_STORE, eventId);

		assertThatThrownBy(() -> audit.read(BUSINESS, STORE, eventId))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));

		// 자기 매장 경로로는 보인다 — 숨기는 것이 아니라 범위를 거는 것이다.
		assertThat(audit.read(BUSINESS, OTHER_STORE, eventId).eventId()).isEqualTo(eventId);
	}

	@Test
	@DisplayName("사업장 공용 이벤트는 매장 경로에서도 보인다 — 매장 화면에서 사라지면 안 된다")
	void businessWideEventIsVisibleFromAnyStore() {
		String eventId = normalizedBankEvent();
		jdbc.update("UPDATE financial.cash_flow_event SET store_id = NULL WHERE public_id = ?", eventId);

		// IS NOT DISTINCT FROM 으로 정확히 일치만 보면 여기서 404 가 된다.
		assertThat(audit.read(BUSINESS, STORE, eventId).eventId()).isEqualTo(eventId);
		assertThat(audit.read(BUSINESS, OTHER_STORE, eventId).eventId()).isEqualTo(eventId);
	}

	@Test
	@DisplayName("같은 사업장 다른 매장 Twin 의 스냅샷은 섞이지 않는다")
	void snapshotsFromAnotherStoreTwinAreExcluded() {
		String eventId = normalizedBankEvent();
		long eventPk = eventPkOf(eventId);
		// 공용 이벤트는 여러 매장 Twin 에 복사된다. 매장을 안 걸면 남의 매장 버전 공개 ID 가 샌다.
		copyIntoVersion(insertTwinVersionForStore(BUSINESS, OTHER_STORE, 7L), eventPk);

		assertThat(audit.read(BUSINESS, STORE, eventId).snapshots()).isEmpty();
		assertThat(audit.read(BUSINESS, OTHER_STORE, eventId).snapshots())
				.as("자기 매장 Twin 에서는 보인다").hasSize(1);
	}

	@Test
	@DisplayName("타 사업장 Twin 의 스냅샷은 섞이지 않는다")
	void snapshotsAreIsolated() {
		String eventId = normalizedBankEvent();
		long eventPk = eventPkOf(eventId);
		// 남의 Twin 이 우리 이벤트를 가리키는 상태를 만든다. 조회에 나오면 안 된다.
		copyIntoVersion(insertTwinVersion(OTHER_BUSINESS, 3L), eventPk);

		assertThat(audit.read(BUSINESS, STORE, eventId).snapshots()).isEmpty();
	}

	@Test
	@DisplayName("origin·transformation 이 없어도 키가 남고 값이 null 이다 (tx.md §6 · 449)")
	void absentObjectsKeepTheirKeysAsNull() {
		// 원본 없는 이벤트를 만든다. 사용자 등록 예정(BE-011)과 시나리오가 이 모양이다.
		String eventId = normalizedBankEvent();
		jdbc.update("UPDATE financial.cash_flow_event SET source_record_id = NULL,"
				+ " event_metadata = NULL WHERE public_id = ?", eventId);

		var response = TransactionAuditResponse.from(audit.read(BUSINESS, STORE, eventId));
		assertThat(response.origin()).isNull();
		assertThat(response.transformation()).isNull();

		// 전역 non_null 설정이라 @JsonInclude(ALWAYS) 가 없으면 키째 빠진다.
		String body = json.writeValueAsString(response);
		assertThat(body).contains("\"origin\":null").contains("\"transformation\":null");
		// 빈 객체를 내지 않는다는 원래 규칙도 함께 본다.
		assertThat(body).doesNotContain("\"origin\":{}").doesNotContain("\"transformation\":{}");
	}

	@Test
	@DisplayName("부가 정보가 지도가 아니어도 원본 조회가 막히지 않는다 — 역직렬화가 던지는 쪽")
	void brokenMetadataDoesNotBreakTheTrail() {
		String eventId = normalizedBankEvent();
		// JSONB 는 배열도 받는다. 지도로 읽으면 실패한다.
		jdbc.update("UPDATE financial.cash_flow_event SET event_metadata = '[1,2]'::jsonb"
				+ " WHERE public_id = ?", eventId);

		var found = audit.read(BUSINESS, STORE, eventId);

		assertThat(found.transformation()).isNull();
		assertThat(found.origin()).as("정작 필요한 원본이 나와야 한다").isNotNull();
	}

	@Test
	@DisplayName("부가 정보가 JSON 널이어도 원본 조회가 막히지 않는다 — 역직렬화가 안 던지는 쪽")
	void jsonNullMetadataDoesNotBreakTheTrail() {
		String eventId = normalizedBankEvent();
		// 위 테스트와 걸리는 자리가 다르다. '[1,2]' 는 readValue 가 던져 catch 가 잡지만,
		// 'null' 은 던지지 않고 Java null 을 준다 — catch 를 통과하므로 대입 뒤에 따로 본다.
		// 지금 쓰기 경로로는 이 값이 안 들어간다(serialize 가 빈 맵에 SQL NULL 을 낸다).
		// 그래도 고정하는 이유는 "깨져 있어도 던지지 않는다" 를 계약으로 적어 뒀기 때문이다.
		jdbc.update("UPDATE financial.cash_flow_event SET event_metadata = 'null'::jsonb"
				+ " WHERE public_id = ?", eventId);

		var found = audit.read(BUSINESS, STORE, eventId);

		assertThat(found.transformation()).isNull();
		assertThat(found.origin()).as("정작 필요한 원본이 나와야 한다").isNotNull();
	}

	// ── 보조 ────────────────────────────────────────────────────

	private String normalizedBankEvent() {
		long recordId = insertRecord(BUSINESS, dataSourceId, "BANK_TRANSACTION", "ext-1");
		assertThat(writer.write(bankNormalizer, bankRef(recordId), transaction()))
				.isEqualTo(CashFlowWriteResult.CREATED);
		return publicIdOf(recordId);
	}

	private SourceRecordRef bankRef(long recordId) {
		return new SourceRecordRef(BUSINESS, null, recordId, SourceRecordType.BANK_TRANSACTION);
	}

	private SourceRecordRef posRef(long recordId) {
		return new SourceRecordRef(BUSINESS, STORE, recordId, SourceRecordType.POS_SALE);
	}

	private NormalizedTransaction transaction() {
		return transaction(BUSINESS);
	}

	private NormalizedTransaction transaction(long businessId) {
		return new NormalizedTransaction(businessId, ProviderCode.SSAFY_FINANCE, "acct-token",
				"ext-1", OffsetDateTime.now(ZoneOffset.UTC), Direction.OUT, 2_500_000L, null,
				"이체", null, Map.of());
	}

	private static PosDailySales posSales(long net) {
		return new PosDailySales(LocalDate.of(2026, 9, 5), "CARD", net + 5_000L, 3_000L, 2_000L,
				net, 41, true);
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

	private long insertRecord(long businessId, long sourceId, String recordType, String externalId) {
		jdbc.update("""
				INSERT INTO financial.source_record
				  (data_source_id, business_id, external_record_id, record_type, received_at,
				   payload_location, payload_hash, record_status, created_at, updated_at, store_id)
				VALUES (?, ?, ?, ?, now(), ?, 'hash-1', 'RECEIVED', now(), now(), ?)
				""", sourceId, businessId, externalId, recordType, "raw/" + externalId + ".json",
				"POS_SALE".equals(recordType) ? STORE : null);
		return jdbc.queryForObject("SELECT source_record_id FROM financial.source_record"
				+ " WHERE data_source_id = ? AND external_record_id = ?", Long.class,
				sourceId, externalId);
	}

	private long insertFingerprintRecord(long businessId, long sourceId) {
		jdbc.update("""
				INSERT INTO financial.source_record
				  (data_source_id, business_id, source_fingerprint, record_type, received_at,
				   payload_location, payload_hash, record_status, created_at, updated_at)
				VALUES (?, ?, 'fp-1', 'BANK_TRANSACTION', now(), 'raw/fp-1.json', 'hash-2',
				        'RECEIVED', now(), now())
				""", sourceId, businessId);
		return jdbc.queryForObject("SELECT source_record_id FROM financial.source_record"
				+ " WHERE data_source_id = ? AND source_fingerprint = 'fp-1'", Long.class, sourceId);
	}

	private String insertUserPlannedEvent() {
		String publicId = PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
		jdbc.update("""
				INSERT INTO financial.cash_flow_event
				  (business_id, source_record_id, event_type, direction, amount, flow_status,
				   expected_at, category, source_type, affects_cash_balance, is_excluded,
				   is_one_time, classification_source, user_confirmed, review_status,
				   public_id, created_at, updated_at)
				VALUES (?, NULL, 'USER_PLANNED', 'OUT', 2200000, 'PLANNED', now(), 'FIXED_OPEX',
				        'USER', true, false, true, 'USER_INPUT', true, 'NONE', ?, now(), now())
				""", BUSINESS, publicId);
		return publicId;
	}

	private String publicIdOf(long recordId) {
		return jdbc.queryForObject("SELECT public_id FROM financial.cash_flow_event"
				+ " WHERE source_record_id = ?", String.class, recordId);
	}

	private long eventPkOf(String publicId) {
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Long.class, publicId);
	}

	/** 매장을 지정한 Twin 버전. 공용 이벤트가 여러 매장 Twin 에 복사되는 상황을 만든다. */
	private long insertTwinVersionForStore(long businessId, long storeId, long versionNo) {
		jdbc.update("INSERT INTO financial.financial_twin (business_id, store_id, created_at,"
				+ " updated_at) VALUES (?, ?, now(), now())", businessId, storeId);
		Long twinId = jdbc.queryForObject("SELECT financial_twin_id FROM financial.financial_twin"
				+ " WHERE business_id = ? AND store_id = ?", Long.class, businessId, storeId);
		String publicId = PublicId.generate(PublicId.Prefix.SNAPSHOT).value();
		jdbc.update("""
				INSERT INTO financial.financial_twin_version
				  (financial_twin_id, version_no, as_of_at, current_cash_balance,
				   generation_reason, created_at, unclassified_transaction_count,
				   unmatched_settlement_count, public_id)
				VALUES (?, ?, now(), 0, 'INITIAL_SYNC', now(), 0, 0, ?)
				""", twinId, versionNo, publicId);
		return jdbc.queryForObject("SELECT twin_version_id FROM financial.financial_twin_version"
				+ " WHERE financial_twin_id = ? AND version_no = ?", Long.class, twinId, versionNo);
	}

	private long insertTwinVersion(long businessId, long versionNo) {
		Long twinId = jdbc.query("SELECT financial_twin_id FROM financial.financial_twin"
						+ " WHERE business_id = ?",
				rs -> rs.next() ? rs.getLong(1) : null, businessId);
		if (twinId == null) {
			jdbc.update("INSERT INTO financial.financial_twin (business_id, store_id, created_at,"
					+ " updated_at) VALUES (?, ?, now(), now())", businessId, STORE);
			twinId = jdbc.queryForObject("SELECT financial_twin_id FROM financial.financial_twin"
					+ " WHERE business_id = ?", Long.class, businessId);
		}
		String publicId = PublicId.generate(PublicId.Prefix.SNAPSHOT).value();
		jdbc.update("""
				INSERT INTO financial.financial_twin_version
				  (financial_twin_id, version_no, as_of_at, current_cash_balance,
				   generation_reason, created_at, unclassified_transaction_count,
				   unmatched_settlement_count, public_id)
				VALUES (?, ?, now(), 0, 'INITIAL_SYNC', now(), 0, 0, ?)
				""", twinId, versionNo, publicId);
		return jdbc.queryForObject("SELECT twin_version_id FROM financial.financial_twin_version"
				+ " WHERE public_id = ?", Long.class, publicId);
	}

	/** {@code TwinRepository.copyCashFlows} 와 같은 컬럼을 복사한다. */
	private void copyIntoVersion(long versionId, long eventPk) {
		jdbc.update("""
				INSERT INTO financial.financial_twin_cash_flow (
				    twin_version_id, source_cash_flow_event_id, event_type, direction, amount,
				    flow_status, category, occurred_at, expected_at, affects_cash_balance,
				    created_at, source_type, source_record_id, classification_source,
				    classification_confidence, user_confirmed)
				SELECT ?, e.cash_flow_event_id, e.event_type, e.direction, e.amount,
				       e.flow_status, e.category, e.occurred_at, e.expected_at,
				       e.affects_cash_balance, now(), e.source_type, e.source_record_id,
				       e.classification_source, e.classification_confidence, e.user_confirmed
				  FROM financial.cash_flow_event e
				 WHERE e.cash_flow_event_id = ?
				""", versionId, eventPk);
	}
}
