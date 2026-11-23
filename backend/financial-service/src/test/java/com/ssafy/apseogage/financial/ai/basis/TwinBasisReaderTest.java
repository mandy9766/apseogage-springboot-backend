package com.ssafy.apseogage.financial.ai.basis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.ai.basis.infrastructure.TwinBasisReader;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.TwinVersionResolver;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code FIN-I04} 조회를 실제 PostgreSQL 로 검증한다.
 *
 * <p><b>이 값이 챗봇 전체의 기준이 된다.</b> {@code AI-14} 가 여기서 받은 버전을
 * 화면에 주고, 화면이 {@code AI-11} 에 그대로 넘기며, {@code AI-11} 은 조회 후 그 값과
 * 대조해 다르면 {@code 409} 를 낸다 ({@code OQ-020}). 여기서 틀린 버전이 나오면
 * 정상 화면이 계속 {@code 409} 를 받거나, 오래된 화면이 조용히 통과한다.
 *
 * <p>격리를 특히 본다 — DB 계정 권한은 스키마 단위라 사업장을 구분하지 못한다.
 * 격리는 WHERE 절이 한다 ({@code NFR-007}).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class TwinBasisReaderTest {

	private static final long BUSINESS_ID = 81L;
	private static final long OTHER_BUSINESS_ID = 82L;
	private static final long STORE_ID = 71L;
	private static final long OTHER_STORE_ID = 72L;

	private static final long TWIN_ID = 3200L;
	private static final long OTHER_TWIN_ID = 3201L;

	private static final OffsetDateTime AS_OF =
			OffsetDateTime.of(2026, 9, 2, 10, 0, 0, 0, ZoneOffset.ofHours(9));

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private TwinBasisReader reader;

	/** FIN-I03 이 쓰는 해석기. 두 계약이 같은 버전을 가리켜야 한다. */
	@Autowired
	private TwinVersionResolver versionResolver;

	@BeforeEach
	void setUp() {
		jdbc.sql("DELETE FROM financial.financial_twin_cash_flow").update();
		jdbc.sql("DELETE FROM financial.diagnostic_snapshot").update();
		jdbc.sql("DELETE FROM financial.financial_twin_baseline").update();
		jdbc.sql("DELETE FROM financial.financial_twin_version").update();
		jdbc.sql("DELETE FROM financial.financial_twin").update();

		insertTwin(TWIN_ID, BUSINESS_ID, STORE_ID);
		insertTwin(OTHER_TWIN_ID, OTHER_BUSINESS_ID, OTHER_STORE_ID);
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("최신 확정 버전")
	class Latest {

		@Test
		@DisplayName("가장 큰 version_no 를 돌려준다")
		void picksHighestVersionNo() {
			insertVersion(4200L, TWIN_ID, 12L, AS_OF.minusDays(14));
			insertVersion(4201L, TWIN_ID, 14L, AS_OF);
			insertVersion(4202L, TWIN_ID, 13L, AS_OF.minusDays(7));

			TwinBasisReader.Version latest = reader.latest(BUSINESS_ID, STORE_ID);

			// PK 순서가 아니라 version_no 순서다. 삽입 순서에 의존하지 않는지 본다.
			assertThat(latest.versionNo()).isEqualTo(14L);
			assertThat(latest.asOf()).isEqualTo(AS_OF);
		}

		@Test
		@DisplayName("KST offset 으로 돌려준다 — UTC 로 주면 9시간 이른 시각으로 읽힌다")
		void returnsKst() {
			insertVersion(4200L, TWIN_ID, 14L, AS_OF);

			assertThat(reader.latest(BUSINESS_ID, STORE_ID).asOf().getOffset())
					.isEqualTo(ZoneOffset.ofHours(9));
		}

		@Test
		@DisplayName("source_synced_at 이 null 이어도 조회된다")
		void nullSyncedAt() {
			insertVersion(4200L, TWIN_ID, 14L, AS_OF, null);

			TwinBasisReader.Version latest = reader.latest(BUSINESS_ID, STORE_ID);

			assertThat(latest.versionNo()).isEqualTo(14L);
			assertThat(latest.sourceSyncedAt()).isNull();
		}

		@Test
		@DisplayName("확정 Twin 이 없으면 TWIN_NOT_READY 다 — 0번 버전을 지어내지 않는다")
		void twinNotReady() {
			assertThatThrownBy(() -> reader.latest(BUSINESS_ID, STORE_ID))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.TWIN_NOT_READY);
		}

		@Test
		@DisplayName("다른 사업장의 Twin 을 보지 않는다 (NFR-007)")
		void isolatesByBusiness() {
			insertVersion(4300L, OTHER_TWIN_ID, 99L, AS_OF);

			assertThatThrownBy(() -> reader.latest(BUSINESS_ID, STORE_ID))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("맞는 매장 + 남의 사업장 조합도 막는다")
		void isolatesByBusinessEvenWithMatchingStore() {
			insertVersion(4200L, TWIN_ID, 14L, AS_OF);

			// storeId 는 맞지만 businessId 가 다르다 — 두 조건이 함께 걸려야 막힌다.
			assertThatThrownBy(() -> reader.latest(OTHER_BUSINESS_ID, STORE_ID))
					.isInstanceOf(BusinessException.class);
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("지정한 버전의 번호 (OQ-014 변환)")
	class ById {

		@Test
		@DisplayName("내부 PK 를 버전 번호로 바꿔 준다")
		void translatesPkToVersionNo() {
			insertVersion(4200L, TWIN_ID, 12L, AS_OF.minusDays(14));
			insertVersion(4201L, TWIN_ID, 14L, AS_OF);

			// Simulation 의 scenario_version.base_twin_version_id 가 이 PK 다.
			assertThat(reader.byId(BUSINESS_ID, STORE_ID, 4200L))
					.get()
					.satisfies(v -> {
						assertThat(v.versionNo()).isEqualTo(12L);
						assertThat(v.asOf()).isEqualTo(AS_OF.minusDays(14));
					});
		}

		@Test
		@DisplayName("없는 PK 는 비어 있다 — 호출자가 404 로 바꾼다")
		void unknownPkEmpty() {
			insertVersion(4200L, TWIN_ID, 14L, AS_OF);

			assertThat(reader.byId(BUSINESS_ID, STORE_ID, 999_999L)).isEmpty();
		}

		@Test
		@DisplayName("남의 매장 PK 는 비어 있다 — 존재 여부를 알려주지 않는다")
		void foreignPkEmpty() {
			insertVersion(4300L, OTHER_TWIN_ID, 99L, AS_OF);

			assertThat(reader.byId(BUSINESS_ID, STORE_ID, 4300L)).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("FIN-I03 과 같은 버전을 가리킨다 — 두 계약이 갈라지면 화면이 다른 시점을 말한다")
	void agreesWithDiagnosticsResolver() {
		insertVersion(4200L, TWIN_ID, 12L, AS_OF.minusDays(14));
		insertVersion(4201L, TWIN_ID, 14L, AS_OF);

		// AI-14(FIN-I04)와 AI-15(FIN-I03)는 같은 화면에서 나란히 쓰인다.
		// 둘이 서로 다른 "최신" 을 고르면 사용자는 같은 가게의 두 시점을 보게 된다.
		assertThat(reader.latest(BUSINESS_ID, STORE_ID).versionNo())
				.isEqualTo(versionResolver.latestVersionNo(BUSINESS_ID, STORE_ID).orElseThrow());
	}

	@Test
	@DisplayName("반복 조회해도 행이 늘지 않는다 — 조회 전용이다 (FR-AI-021)")
	void readOnly() {
		insertVersion(4200L, TWIN_ID, 14L, AS_OF);

		long before = count();
		reader.latest(BUSINESS_ID, STORE_ID);
		reader.latest(BUSINESS_ID, STORE_ID);
		reader.byId(BUSINESS_ID, STORE_ID, 4200L);

		assertThat(count()).isEqualTo(before);
	}

	private long count() {
		return jdbc.sql("SELECT count(*) FROM financial.financial_twin_version")
				.query(Long.class).single();
	}

	// ── 픽스처 ──────────────────────────────────────────────────

	private void insertTwin(long twinId, long businessId, long storeId) {
		jdbc.sql("""
				INSERT INTO financial.financial_twin
				  (financial_twin_id, business_id, store_id, created_at, updated_at)
				VALUES (:id, :businessId, :storeId, :now, :now)
				""")
				.param("id", twinId)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("now", AS_OF)
				.update();
	}

	private void insertVersion(long versionId, long twinId, long versionNo, OffsetDateTime asOf) {
		insertVersion(versionId, twinId, versionNo, asOf, asOf.minusMinutes(5));
	}

	private void insertVersion(long versionId, long twinId, long versionNo,
			OffsetDateTime asOf, OffsetDateTime syncedAt) {

		jdbc.sql("""
				INSERT INTO financial.financial_twin_version
				  (twin_version_id, financial_twin_id, version_no, as_of_at,
				   current_cash_balance, generation_reason, source_synced_at, created_at,
				   unclassified_transaction_count, unmatched_settlement_count,
				   confidence_level, data_coverage_days, public_id)
				VALUES (:id, :twinId, :versionNo, :asOf, 8700000, 'SCHEDULED_SYNC',
				        :syncedAt, :asOf, 0, 0, 'HIGH', 92, :publicId)
				""")
				.param("id", versionId)
				.param("twinId", twinId)
				.param("versionNo", versionNo)
				.param("asOf", asOf)
				.param("syncedAt", syncedAt)
				.param("publicId", "snp_basis-" + versionId)
				.update();
	}
}
