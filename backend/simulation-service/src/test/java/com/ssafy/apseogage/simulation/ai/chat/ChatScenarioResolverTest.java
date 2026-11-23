package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.ChatScenarioResolver;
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
 * 공개 계획 ID → 내부 PK·버전 변환을 실제 PostgreSQL 로 검증한다.
 *
 * <p><b>여기 SQL 의 {@code business_id}·{@code store_id} 조건이 유일한 격리 수단이다.</b>
 * DB 계정 권한은 스키마 단위라 사업장을 구분하지 못한다 ({@code NFR-007}). 이 클래스는
 * {@code AI-11}·{@code AI-14} 두 경로가 모두 쓰는데, 그동안 유일한 사용처에서 mock 으로
 * 대체돼 격리가 한 번도 DB 로 검증되지 않았다.
 *
 * <p><b>{@code AI-14} 가 {@code stale} 을 판정하려면 최신 버전 <i>행</i> 을 골라야 한다.</b>
 * 이전 SQL 은 {@code MAX(version_no)} + {@code GROUP BY} 라 버전 <i>번호</i> 만 얻고
 * 그 행의 {@code base_twin_version_id} 는 얻을 수 없었다 — 집계에 묶이지 않은 컬럼이라
 * 어느 행의 값인지 정해지지 않는다. 그 회귀를 여기서 막는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class ChatScenarioResolverTest {

	private static final long BUSINESS_ID = 91L;
	private static final long OTHER_BUSINESS_ID = 92L;
	private static final long STORE_ID = 81L;
	private static final long OTHER_STORE_ID = 82L;
	private static final long USER_ID = 11L;

	private static final long SCENARIO_ID = 5100L;
	private static final String PUBLIC_ID = "scn_winter-1";

	private static final OffsetDateTime NOW =
			OffsetDateTime.of(2026, 9, 1, 10, 0, 0, 0, ZoneOffset.ofHours(9));

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ChatScenarioResolver resolver;

	@BeforeEach
	void setUp() {
		jdbc.sql("DELETE FROM simulation.scenario_version").update();
		jdbc.sql("DELETE FROM simulation.scenario").update();

		insertScenario(SCENARIO_ID, BUSINESS_ID, STORE_ID, PUBLIC_ID, "겨울 확장 계획");
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("최신 버전 행을 고른다")
	class LatestVersion {

		@Test
		@DisplayName("가장 큰 version_no 의 base_twin_version_id 를 준다")
		void picksLatestRowNotJustMaxNumber() {
			// 삽입 순서와 version_no 순서를 일부러 어긋나게 둔다.
			insertVersion(6100L, 1L, 900L, NOW.minusDays(20));
			insertVersion(6101L, 3L, 902L, NOW);
			insertVersion(6102L, 2L, 901L, NOW.minusDays(10));

			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, PUBLIC_ID))
					.get()
					.satisfies(r -> {
						assertThat(r.versionNo()).isEqualTo(3L);
						// MAX(version_no) + GROUP BY 로는 이 값을 얻을 수 없다.
						assertThat(r.baseTwinVersionId()).isEqualTo(902L);
						assertThat(r.createdAt()).isEqualTo(NOW);
					});
		}

		@Test
		@DisplayName("계획 이름과 내부 PK 를 함께 준다")
		void carriesNameAndPk() {
			insertVersion(6100L, 1L, 900L, NOW);

			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, PUBLIC_ID))
					.get()
					.satisfies(r -> {
						assertThat(r.scenarioId()).isEqualTo(SCENARIO_ID);
						assertThat(r.name()).isEqualTo("겨울 확장 계획");
					});
		}

		@Test
		@DisplayName("버전이 하나면 그것을 준다")
		void singleVersion() {
			insertVersion(6100L, 1L, 900L, NOW);

			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, PUBLIC_ID))
					.get()
					.satisfies(r -> assertThat(r.versionNo()).isEqualTo(1L));
		}

		@Test
		@DisplayName("버전이 하나도 없으면 비어 있다 — JOIN 이 걸러 낸다")
		void noVersionEmpty() {
			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, PUBLIC_ID)).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("사업장·매장 격리 (NFR-007)")
	class Isolation {

		@BeforeEach
		void addVersion() {
			insertVersion(6100L, 1L, 900L, NOW);
		}

		@Test
		@DisplayName("다른 사업장에서는 보이지 않는다")
		void otherBusinessCannotSee() {
			assertThat(resolver.resolve(OTHER_BUSINESS_ID, STORE_ID, PUBLIC_ID)).isEmpty();
		}

		@Test
		@DisplayName("다른 매장에서는 보이지 않는다")
		void otherStoreCannotSee() {
			assertThat(resolver.resolve(BUSINESS_ID, OTHER_STORE_ID, PUBLIC_ID)).isEmpty();
		}

		@Test
		@DisplayName("같은 public_id 가 다른 사업장에 있어도 자기 것만 본다")
		void samePublicIdDifferentBusiness() {
			// public_id 는 전역 유일이 아닐 수 있다. 세 조건이 함께 걸려야 한다.
			insertScenario(5200L, OTHER_BUSINESS_ID, OTHER_STORE_ID, "scn_other-1", "남의 계획");
			insertVersion(6200L, 9L, 999L, NOW, 5200L);

			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, "scn_other-1")).isEmpty();
			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, PUBLIC_ID))
					.get()
					.satisfies(r -> assertThat(r.scenarioId()).isEqualTo(SCENARIO_ID));
		}

		@Test
		@DisplayName("없는 공개 ID 는 비어 있다")
		void unknownPublicId() {
			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, "scn_nope")).isEmpty();
		}

		@Test
		@DisplayName("null·공백 공개 ID 는 조회하지 않는다")
		void blankPublicId() {
			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, null)).isEmpty();
			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, "   ")).isEmpty();
		}

		@Test
		@DisplayName("앞뒤 공백은 다듬어 조회한다")
		void trimsPublicId() {
			assertThat(resolver.resolve(BUSINESS_ID, STORE_ID, "  " + PUBLIC_ID + "  "))
					.isPresent();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("기준 계획 자동 선택 (S15P21A308-451)")
	class DefaultScenario {

		@BeforeEach
		void addVersion() {
			insertVersion(6100L, 1L, 900L, NOW);
		}

		@Test
		@DisplayName("ACTIVE 가 있으면 최근에 손댄 SAVED 보다 ACTIVE 를 고른다")
		void activeWinsOverRecentSaved() {
			// 저장만 해 둔 계획을 방금 수정했더라도, 사용자가 "지금 가고 있는 계획" 으로
			// 고른 것은 ACTIVE 다. 최신순만 보면 엉뚱한 것을 집는다.
			insertScenario(5300L, BUSINESS_ID, STORE_ID, "scn_active-1", "활성 계획",
					"ACTIVE", NOW.minusDays(30));
			insertVersion(6300L, 2L, 901L, NOW.minusDays(30), 5300L);
			touch(SCENARIO_ID, NOW);

			assertThat(resolver.resolveDefault(BUSINESS_ID, STORE_ID))
					.get()
					.satisfies(r -> {
						assertThat(r.publicId()).isEqualTo("scn_active-1");
						assertThat(r.name()).isEqualTo("활성 계획");
					});
		}

		@Test
		@DisplayName("ACTIVE 가 없으면 가장 최근에 손댄 SAVED 를 고른다")
		void fallsBackToMostRecentSaved() {
			insertScenario(5300L, BUSINESS_ID, STORE_ID, "scn_newer-1", "최근 계획",
					"SAVED", NOW.plusDays(1));
			insertVersion(6300L, 2L, 901L, NOW, 5300L);

			assertThat(resolver.resolveDefault(BUSINESS_ID, STORE_ID))
					.get()
					.satisfies(r -> assertThat(r.publicId()).isEqualTo("scn_newer-1"));
		}

		@Test
		@DisplayName("DRAFT·ARCHIVED 는 고르지 않는다")
		void skipsDraftAndArchived() {
			jdbc.sql("DELETE FROM simulation.scenario_version").update();
			jdbc.sql("DELETE FROM simulation.scenario").update();

			// 입력이 덜 찬 초안과 사용자가 치워 둔 계획은 근거가 될 수 없다.
			insertScenario(5400L, BUSINESS_ID, STORE_ID, "scn_draft-1", "초안",
					"DRAFT", NOW.plusDays(2));
			insertVersion(6400L, 1L, 900L, NOW, 5400L);
			insertScenario(5500L, BUSINESS_ID, STORE_ID, "scn_arch-1", "치워 둔 계획",
					"ARCHIVED", NOW.plusDays(3));
			insertVersion(6500L, 1L, 900L, NOW, 5500L);

			assertThat(resolver.resolveDefault(BUSINESS_ID, STORE_ID)).isEmpty();
		}

		@Test
		@DisplayName("고른 계획의 최신 버전을 준다")
		void picksLatestVersionOfChosenPlan() {
			insertVersion(6101L, 7L, 907L, NOW);

			assertThat(resolver.resolveDefault(BUSINESS_ID, STORE_ID))
					.get()
					.satisfies(r -> {
						assertThat(r.versionNo()).isEqualTo(7L);
						assertThat(r.baseTwinVersionId()).isEqualTo(907L);
					});
		}

		@Test
		@DisplayName("다른 사업장 계획을 집지 않는다 (NFR-007)")
		void neverPicksOtherBusiness() {
			jdbc.sql("DELETE FROM simulation.scenario_version").update();
			jdbc.sql("DELETE FROM simulation.scenario").update();

			insertScenario(5600L, OTHER_BUSINESS_ID, OTHER_STORE_ID, "scn_theirs-1",
					"남의 활성 계획", "ACTIVE", NOW);
			insertVersion(6600L, 1L, 900L, NOW, 5600L);

			assertThat(resolver.resolveDefault(BUSINESS_ID, STORE_ID)).isEmpty();
		}

		@Test
		@DisplayName("삭제 표시된 계획은 고르지 않는다")
		void skipsDeleted() {
			jdbc.sql("UPDATE simulation.scenario SET deleted_at = :now WHERE scenario_id = :id")
					.param("now", NOW)
					.param("id", SCENARIO_ID)
					.update();

			assertThat(resolver.resolveDefault(BUSINESS_ID, STORE_ID)).isEmpty();
		}

		@Test
		@DisplayName("쓸 만한 계획이 하나도 없으면 비어 있다")
		void emptyWhenNothingUsable() {
			jdbc.sql("DELETE FROM simulation.scenario_version").update();
			jdbc.sql("DELETE FROM simulation.scenario").update();

			assertThat(resolver.resolveDefault(BUSINESS_ID, STORE_ID)).isEmpty();
		}
	}

	// ── 픽스처 ──────────────────────────────────────────────────

	private void touch(long scenarioId, OffsetDateTime updatedAt) {
		jdbc.sql("UPDATE simulation.scenario SET updated_at = :at WHERE scenario_id = :id")
				.param("at", updatedAt)
				.param("id", scenarioId)
				.update();
	}

	private void insertScenario(
			long scenarioId, long businessId, long storeId, String publicId, String name) {

		insertScenario(scenarioId, businessId, storeId, publicId, name, "SAVED", NOW);
	}

	private void insertScenario(
			long scenarioId, long businessId, long storeId, String publicId, String name,
			String status, OffsetDateTime updatedAt) {

		jdbc.sql("""
				INSERT INTO simulation.scenario
				  (scenario_id, business_id, created_by_user_id, name, status,
				   created_at, updated_at, store_id, public_id)
				VALUES (:id, :businessId, :userId, :name, :status, :now, :updatedAt,
				        :storeId, :publicId)
				""")
				.param("id", scenarioId)
				.param("businessId", businessId)
				.param("userId", USER_ID)
				.param("name", name)
				.param("status", status)
				.param("now", NOW)
				.param("updatedAt", updatedAt)
				.param("storeId", storeId)
				.param("publicId", publicId)
				.update();
	}

	private void insertVersion(
			long versionId, long versionNo, long baseTwinVersionId, OffsetDateTime createdAt) {

		insertVersion(versionId, versionNo, baseTwinVersionId, createdAt, SCENARIO_ID);
	}

	private void insertVersion(long versionId, long versionNo, long baseTwinVersionId,
			OffsetDateTime createdAt, long scenarioId) {

		jdbc.sql("""
				INSERT INTO simulation.scenario_version
				  (scenario_version_id, scenario_id, base_twin_version_id, version_no,
				   operation_mode, created_at, created_by_user_id)
				VALUES (:id, :scenarioId, :twinVersionId, :versionNo, 'BALANCED', :now, :userId)
				""")
				.param("id", versionId)
				.param("scenarioId", scenarioId)
				.param("twinVersionId", baseTwinVersionId)
				.param("versionNo", versionNo)
				.param("now", createdAt)
				.param("userId", USER_ID)
				.update();
	}
}
