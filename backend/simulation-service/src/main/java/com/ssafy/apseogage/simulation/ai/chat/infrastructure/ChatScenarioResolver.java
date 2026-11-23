package com.ssafy.apseogage.simulation.ai.chat.infrastructure;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 공개 계획 ID 를 내부 PK 와 버전으로 바꾼다.
 *
 * <p><b>사업장·매장 조건이 SQL 에 함께 들어간다.</b> {@code public_id} 만으로 조회하면
 * 다른 사업장의 계획도 나온다. DB 계정 권한은 스키마 단위라 그걸 막지 못한다 —
 * 격리는 이 WHERE 절이 한다 ({@code FR-AI-016}, {@code NFR-007}).
 *
 * <p>{@code simulation} 스키마는 이 서비스가 소유하므로 직접 조회가 정상 경로다
 * (CLAUDE.md §6).
 */
@Component
public class ChatScenarioResolver {

	/**
	 * 최신 계획 버전을 함께 읽는다.
	 *
	 * <p>Tool 은 {@code scenario_version.version_no} 로 조회하므로 버전 번호가 필요하다.
	 * 여기서 고정해 두면 요청 처리 중에 새 버전이 저장돼도 답변의 근거가 흔들리지 않는다
	 * ({@code FR-AI-014}).
	 *
	 * <p><b>{@code MAX(version_no)} + {@code GROUP BY} 를 쓰지 않는다.</b> 그러면 최신
	 * 버전 <i>번호</i> 는 얻지만 <b>그 행의 다른 컬럼</b>({@code base_twin_version_id} ·
	 * {@code created_at})은 얻을 수 없다 — 집계에 묶이지 않은 컬럼이라 어느 행의 값인지
	 * 정해지지 않는다. {@code AI-14} 가 {@code stale} 을 판정하려면 <b>최신 버전이 딛고 선
	 * Twin</b> 이어야 하므로 행 자체를 골라야 한다.
	 */
	private static final String SQL = """
			SELECT s.scenario_id           AS scenario_id,
			       s.public_id             AS public_id,
			       s.name                  AS scenario_name,
			       sv.version_no           AS version_no,
			       sv.base_twin_version_id AS base_twin_version_id,
			       sv.created_at           AS created_at
			  FROM simulation.scenario s
			  JOIN simulation.scenario_version sv
			    ON sv.scenario_id = s.scenario_id
			 WHERE s.public_id   = :publicId
			   AND s.business_id = :businessId
			   AND s.store_id    = :storeId
			   AND s.deleted_at IS NULL
			 ORDER BY sv.version_no DESC
			 LIMIT 1
			""";

	/**
	 * 화면이 계획을 지목하지 않았을 때 쓸 <b>기준 계획</b> ({@code S15P21A308-451}).
	 *
	 * <p><b>왜 기본값이 필요한가.</b> {@code AI-14} 가 계획을 범위에 넣으려면 호출자가
	 * {@code scenarioId} 를 알아야 하는데, 시나리오 목록 공개 경로({@code SCN-01})가 아직
	 * 없어 화면이 그 값을 구할 방법이 없다. 그래서 계획 질문이 구조적으로 불가능했다.
	 *
	 * <p><b>왜 {@code ACTIVE} 인가.</b> {@code scenario_one_active_uq} 가 사업장마다
	 * {@code ACTIVE} 를 최대 하나로 강제한다 — 사용자가 "지금 가고 있는 계획" 으로 고른
	 * 바로 그것이다. 고를 여지가 없으므로 엉뚱한 계획을 집을 수 없다.
	 *
	 * <p><b>{@code SAVED} 로 내려가는 이유.</b> 아직 활성화하지 않고 저장만 해 둔 사용자가
	 * 계획 질문을 아예 못 하게 되는 편이 더 나쁘다. 대신 가장 최근에 손댄 것 하나만
	 * 고르고, 호출자가 {@code AI-14} 응답의 {@code scenario.name} 으로 <b>어느 계획을
	 * 기준으로 답하는지 사용자에게 보여 준다</b> — 보이지 않는 채 고르지 않는다.
	 *
	 * <p>{@code DRAFT} 는 제외한다. 입력이 덜 찬 초안의 계산 결과를 근거로 답할 수 없다.
	 * {@code ARCHIVED} 도 제외한다 — 사용자가 치워 둔 계획이다.
	 */
	private static final String DEFAULT_SQL = """
			SELECT s.scenario_id           AS scenario_id,
			       s.public_id             AS public_id,
			       s.name                  AS scenario_name,
			       sv.version_no           AS version_no,
			       sv.base_twin_version_id AS base_twin_version_id,
			       sv.created_at           AS created_at
			  FROM simulation.scenario s
			  JOIN simulation.scenario_version sv
			    ON sv.scenario_id = s.scenario_id
			 WHERE s.business_id = :businessId
			   AND s.store_id    = :storeId
			   AND s.deleted_at IS NULL
			   AND s.status IN ('ACTIVE', 'SAVED')
			 ORDER BY CASE WHEN s.status = 'ACTIVE' THEN 0 ELSE 1 END,
			          s.updated_at DESC,
			          s.scenario_id DESC,
			          sv.version_no DESC
			 LIMIT 1
			""";

	private final JdbcClient jdbcClient;

	public ChatScenarioResolver(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/**
	 * 계획을 찾는다.
	 *
	 * @return 없거나 이 사업장·매장의 것이 아니면 {@link Optional#empty()}.
	 *         호출자가 {@code 404} 로 바꾼다 — {@code 403} 을 쓰지 않는다
	 */
	public Optional<Resolved> resolve(long businessId, long storeId, String publicId) {
		if (publicId == null || publicId.isBlank()) {
			return Optional.empty();
		}

		return jdbcClient.sql(SQL)
				.param("publicId", publicId.trim())
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query(ChatScenarioResolver::map)
				.optional();
	}

	/**
	 * 화면이 계획을 지목하지 않았을 때 쓸 기준 계획을 고른다 ({@code S15P21A308-451}).
	 *
	 * @return 쓸 만한 계획이 하나도 없으면 {@link Optional#empty()}. 오류가 아니다 —
	 *         계획 없이 가게 데이터만으로 답한다
	 */
	public Optional<Resolved> resolveDefault(long businessId, long storeId) {
		return jdbcClient.sql(DEFAULT_SQL)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query(ChatScenarioResolver::map)
				.optional();
	}

	private static Resolved map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
		return new Resolved(
				rs.getLong("scenario_id"),
				rs.getString("public_id"),
				rs.getString("scenario_name"),
				rs.getLong("version_no"),
				(Long) rs.getObject("base_twin_version_id"),
				rs.getObject("created_at", OffsetDateTime.class));
	}

	/**
	 * 찾은 계획.
	 *
	 * @param scenarioId        내부 PK. <b>응답에 담지 않는다</b> (API 공통규약 §5)
	 * @param publicId          공개 계획 ID. 기본 선택({@link #resolveDefault})일 때는
	 *                          호출자가 모르는 값이므로 여기서 함께 돌려준다
	 * @param name              계획 이름. {@code AI-14} 가 화면에 보여 준다
	 * @param versionNo         최신 버전 번호
	 * @param baseTwinVersionId 그 버전이 계산에 쓴 Twin 의 <b>내부 PK</b>.
	 *                          번호가 아니라 PK 인 것이 {@code OQ-014} 의 잔여물이다 —
	 *                          {@code FIN-I04} 가 번호로 바꿔 준다
	 * @param createdAt         버전 생성 시각. {@code capabilities[].asOf}(PLAN)로 쓴다
	 */
	public record Resolved(
			long scenarioId,
			String publicId,
			String name,
			long versionNo,
			Long baseTwinVersionId,
			OffsetDateTime createdAt) {
	}
}
