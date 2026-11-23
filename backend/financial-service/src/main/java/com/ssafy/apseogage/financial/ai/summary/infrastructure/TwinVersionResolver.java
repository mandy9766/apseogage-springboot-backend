package com.ssafy.apseogage.financial.ai.summary.infrastructure;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 요청의 기준 Twin 버전을 서버가 고정한다 (FR-AI-014).
 *
 * <p><b>왜 따로 있는가.</b> {@code AI-15} 는 클라이언트가 버전을 지정하지 않는다 —
 * "이번 달 상황"을 묻는 화면이라 최신 확정본이 곧 답이다. 그런데
 * {@code AiRequestContext} 는 기준 버전 없이 만들 수 없다 (그게 재현성의 전제다).
 *
 * <p>그래서 <b>Tool 을 호출하기 전에</b> 최신 확정 버전을 한 번 읽어 고정한다.
 * 이후 그 요청의 모든 조회가 같은 버전을 본다 — 조회 도중 새 버전이 확정돼도
 * 응답의 숫자와 {@code basis.twinVersion} 이 어긋나지 않는다.
 *
 * <p>{@code AI-11}(챗봇)은 반대로 클라이언트가 버전을 고정한다. 두 경로 모두
 * "기준 버전을 먼저 정하고 그 안에서만 읽는다"는 규칙은 같고, <b>누가 정하는지만</b> 다르다.
 */
@Component
public class TwinVersionResolver {

	/**
	 * 최신 확정 Twin 버전 번호.
	 *
	 * <p>{@code version_no} 를 돌려준다 — 내부 PK({@code twin_version_id})가 아니다.
	 * 계약({@code TWIN-03}·{@code AI-11}·{@code AI-15})의 {@code twinVersion} 이 번호다
	 * ({@code OQ-014}).
	 *
	 * <p>{@code business_id} 와 {@code store_id} 를 함께 조건에 넣는다. DB 계정 권한은
	 * 스키마 단위라 사업장을 구분하지 못한다 — 격리는 이 조건이 한다 (NFR-007).
	 *
	 * <p><b>{@code IS NOT DISTINCT FROM} 인 이유</b> — {@code financial_twin.store_id} 가
	 * V12 부터 NULL 을 허용한다 (OI-040). 매장 없는 사업장의 공용 Twin 이 그 값이다.
	 * {@code = :storeId} 로 두면 PostgreSQL 에서 {@code NULL = NULL} 이 참이 아니라
	 * 공용 Twin 을 <b>조용히 못 찾는다</b> — 오류가 아니라 빈 결과라서 눈에 띄지 않는다.
	 * {@code storeId} 가 있으면 기존과 같고, {@code null} 이면 공용 Twin 을 찾는다.
	 * 범위가 정확히 일치하는 Twin 만 본다 — 매장 Twin 을 공용의 대체로 쓰지 않는다.
	 */
	private static final String SQL = """
			SELECT v.version_no
			  FROM financial.financial_twin t
			  JOIN financial.financial_twin_version v
			    ON v.financial_twin_id = t.financial_twin_id
			 WHERE t.business_id = :businessId
			   AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
			 ORDER BY v.version_no DESC
			 LIMIT 1
			""";

	private final JdbcClient jdbcClient;

	public TwinVersionResolver(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/**
	 * @return 최신 확정 버전 번호. 확정 Twin 이 없으면 비어 있다 — 오류가 아니라
	 *         "아직 준비되지 않았다"이며 상위 계층이 {@code TWIN_NOT_READY} 로 판정한다
	 */
	public Optional<Long> latestVersionNo(long businessId, long storeId) {
		return jdbcClient.sql(SQL)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query(Long.class)
				.optional();
	}
}
