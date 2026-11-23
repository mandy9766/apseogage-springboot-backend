package com.ssafy.apseogage.financial.sync.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 * 수집 결과 반영이 <b>구조로</b> 막는 것들.
 *
 * <p>{@code recordPartialCollection} 의 SET 절에 {@code collection_end_at} 이 없다는 것,
 * WHERE 가 워터마크 후퇴와 해제된 소스를 막는다는 것을 실제 SQL 로 확인한다 —
 * javadoc 에 적어두는 것만으로는 다음 사람이 SET 절에 컬럼 하나를 더할 수 있다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class DataSourceCollectionRepositoryTest {

	private static final long BUSINESS = 9500L;
	private static final long OTHER_BUSINESS = 9501L;

	@Autowired
	private DataSourceCollectionRepository repository;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	private long dataSourceId;
	private Instant now;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.data_source WHERE business_id IN (?, ?)",
				BUSINESS, OTHER_BUSINESS);
		dataSourceId = insertDataSource(BUSINESS, "CONNECTED");
		now = Instant.now();
	}

	@Test
	@DisplayName("완전 수집은 수집 지점을 전진시킨다")
	void completeAdvancesTheWatermark() {
		Instant to = now;

		assertThat(record(() -> repository.recordCompleteCollection(
				BUSINESS, dataSourceId, now.minus(1095, ChronoUnit.DAYS), to, now))).isEqualTo(1);

		assertThat(collectionEndAt()).isNotNull();
		assertThat(status()).isEqualTo("CONNECTED");
	}

	@Test
	@DisplayName("부분 수집은 collection_end_at 을 건드리지 않는다 (OI-024)")
	void partialLeavesTheWatermarkAlone() {
		record(() -> repository.recordCompleteCollection(
				BUSINESS, dataSourceId, now.minus(1095, ChronoUnit.DAYS), now, now));
		Instant before = collectionEndAt();

		assertThat(record(() -> repository.recordPartialCollection(
				BUSINESS, dataSourceId, now.minus(1095, ChronoUnit.DAYS), now.plusSeconds(60))))
				.isEqualTo(1);

		// 전진시키면 다음 증분이 빠진 구간을 건너뛰고 그 거래를 다시 가져올 기회가 사라진다.
		assertThat(collectionEndAt()).isEqualTo(before);
		assertThat(status()).isEqualTo("PARTIAL");
		assertThat(lastSuccessAt()).as("수집은 실제로 돌았다 — 화면이 '며칠째 안 된다' 로 읽으면 안 된다")
				.isNotNull();
	}

	@Test
	@DisplayName("수집할 계좌가 없으면 수집 지점을 둘 다 두고 CONNECTED 로 남긴다")
	void emptyCollectionLeavesBothPointsAlone() {
		assertThat(record(() -> repository.recordEmptyCollection(BUSINESS, dataSourceId, now)))
				.isEqualTo(1);

		// 물어본 계좌가 없으면 확보한 구간도 없다. 여기서 전진시키면 DS-01 이
		// "36개월 전부 확보, 거래 0건" 으로 읽는다 (BR-045).
		assertThat(collectionEndAt()).isNull();
		assertThat(jdbc.queryForObject("SELECT collection_start_at FROM financial.data_source"
				+ " WHERE data_source_id = ?", Instant.class, dataSourceId)).isNull();
		assertThat(status()).isEqualTo("CONNECTED");
		assertThat(lastSuccessAt()).isNotNull();
	}

	@Test
	@DisplayName("늦게 끝난 옛 Job 이 수집 지점을 뒤로 당기지 못한다")
	void watermarkNeverMovesBackwards() {
		record(() -> repository.recordCompleteCollection(
				BUSINESS, dataSourceId, now.minus(1095, ChronoUnit.DAYS), now, now));
		Instant advanced = collectionEndAt();

		int updated = record(() -> repository.recordCompleteCollection(
				BUSINESS, dataSourceId, now.minus(1095, ChronoUnit.DAYS),
				now.minus(10, ChronoUnit.DAYS), now));

		assertThat(updated).as("0 이 정상이다 — 이미 더 앞선 지점이 기록됐다").isZero();
		assertThat(collectionEndAt()).isEqualTo(advanced);
	}

	@Test
	@DisplayName("해제된 소스는 수집이 되살리지 못한다")
	void disconnectedSourceIsNeverRevived() {
		long disconnected = insertDataSource(BUSINESS, "DISCONNECTED");

		assertThat(record(() -> repository.recordCompleteCollection(
				BUSINESS, disconnected, now.minus(1095, ChronoUnit.DAYS), now, now))).isZero();
		assertThat(record(() -> repository.recordPartialCollection(
				BUSINESS, disconnected, now.minus(1095, ChronoUnit.DAYS), now))).isZero();
		assertThat(record(() -> repository.recordEmptyCollection(BUSINESS, disconnected, now)))
				.isZero();

		assertThat(jdbc.queryForObject("SELECT connection_status FROM financial.data_source"
				+ " WHERE data_source_id = ?", String.class, disconnected))
				.isEqualTo("DISCONNECTED");
	}

	@Test
	@DisplayName("타 사업장 소스는 건드리지 못한다")
	void otherBusinessSourceIsUntouched() {
		long theirs = insertDataSource(OTHER_BUSINESS, "CONNECTED");

		assertThat(record(() -> repository.recordCompleteCollection(
				BUSINESS, theirs, now.minus(1095, ChronoUnit.DAYS), now, now))).isZero();
	}

	// ── 보조 ────────────────────────────────────────────────────

	private int record(java.util.function.IntSupplier call) {
		return transaction.execute(status -> call.getAsInt());
	}

	private long insertDataSource(long businessId, String connectionStatus) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("""
				INSERT INTO financial.data_source
				  (business_id, source_type, connection_status, is_mock, public_id,
				   provides_item_level_sales, provider, created_at, updated_at)
				VALUES (?, 'BANK_ACCOUNT', ?, true, ?, false, 'MOCK', now(), now())
				""", businessId, connectionStatus, publicId);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	private Instant collectionEndAt() {
		return jdbc.queryForObject("SELECT collection_end_at FROM financial.data_source"
				+ " WHERE data_source_id = ?", Instant.class, dataSourceId);
	}

	private Instant lastSuccessAt() {
		return jdbc.queryForObject("SELECT last_success_at FROM financial.data_source"
				+ " WHERE data_source_id = ?", Instant.class, dataSourceId);
	}

	private String status() {
		return jdbc.queryForObject("SELECT connection_status FROM financial.data_source"
				+ " WHERE data_source_id = ?", String.class, dataSourceId);
	}
}
