package com.ssafy.apseogage.financial.ai.basis.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@code FIN-I04} — Twin 버전의 <b>번호와 시각만</b> 읽는다.
 *
 * <p><b>왜 별도 계약인가.</b> Simulation 은 {@code financial} 스키마를 읽을 수 없는데
 * ({@code CLAUDE.md} §6) {@code AI-14}(질의 가능 범위 조회)가 최신 확정 Twin 의 버전
 * 번호를 응답에 담아야 한다 ({@code OQ-026}). 기존 계약으로는 안 된다:
 *
 * <ul>
 *   <li>{@code FIN-I01} — 계약상 {@code latest} 를 허용하지만 돌려주는 것이 반복 흐름·
 *       예정 흐름·잔액까지 담은 <b>계산 입력 전체</b>다. 그리고 <b>제공자가 없다</b>
 *       ({@code financial/twin} 이 빈 패키지, {@code TWIN-01~06})
 *   <li>{@code FIN-I02} — 버전을 돌려주지만 월별 집계를 함께 계산한다. 그리고
 *       {@code from}·{@code to} 를 요구하는데, 버전만 알고 싶은 호출이 기간을 지어내면
 *       그 값이 감사 로그에 남아 설명되지 않는다
 * </ul>
 *
 * <p><b>금액을 하나도 읽지 않는다.</b> 잔액·매출을 담으면 {@code FIN-I01}(계산 입력) ·
 * {@code FIN-I02}(설명 근거)와 책임이 겹치고, "어느 계약으로 무엇을 받는가"가 다시
 * 흐려진다.
 *
 * <p>{@code business_id} 와 {@code store_id} 를 조건에 함께 넣는다. DB 계정 권한은
 * 스키마 단위라 사업장을 구분하지 못한다 — 격리는 이 WHERE 절이 한다 ({@code NFR-007}).
 *
 * <p><b>{@code IS NOT DISTINCT FROM} 인 이유</b> — {@code financial_twin.store_id} 가
 * V12 부터 NULL 을 허용한다 (OI-040). 매장 없는 사업장의 공용 Twin 이 그 값이다.
 * {@code = :storeId} 로 두면 {@code NULL = NULL} 이 참이 아니라 공용 Twin 을 조용히
 * 못 찾는다. 범위가 정확히 일치하는 Twin 만 본다.
 */
@Component
public class TwinBasisReader {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/**
	 * 최신 확정 Twin.
	 *
	 * <p><b>"확정"의 현재 정의는 {@code MAX(version_no)} 다.</b>
	 * {@code financial_twin_version} 에 확정 상태 컬럼이 없다.
	 * {@code TwinVersionResolver}({@code FIN-I03})와 같은 기준을 쓴다 — 두 계약이 서로
	 * 다른 버전을 가리키면 {@code AI-14} 와 {@code AI-15} 가 같은 화면에서 다른 시점을
	 * 말하게 된다.
	 */
	private static final String LATEST_SQL = """
			SELECT v.version_no       AS version_no,
			       v.as_of_at         AS as_of_at,
			       v.source_synced_at AS source_synced_at
			  FROM financial.financial_twin t
			  JOIN financial.financial_twin_version v
			    ON v.financial_twin_id = t.financial_twin_id
			 WHERE t.business_id = :businessId
			   AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
			 ORDER BY v.version_no DESC
			 LIMIT 1
			""";

	/**
	 * 지정한 내부 PK 의 버전 번호.
	 *
	 * <p><b>{@code OQ-014} 의 잔여물을 여기서 해소한다.</b>
	 * {@code simulation.scenario_version.base_twin_version_id} 는 버전 <i>번호</i> 가
	 * 아니라 PK 를 들고 있어서, Simulation 은 "이 계획이 최신 Twin 기반인가"를 스스로
	 * 판정할 수 없다.
	 *
	 * <p>범위 조건이 {@code LATEST_SQL} 과 같다 — 남의 매장 PK 를 주면 행이 없고
	 * 호출자가 {@code 404} 로 바꾼다.
	 */
	private static final String BY_ID_SQL = """
			SELECT v.version_no AS version_no,
			       v.as_of_at   AS as_of_at
			  FROM financial.financial_twin t
			  JOIN financial.financial_twin_version v
			    ON v.financial_twin_id = t.financial_twin_id
			 WHERE t.business_id     = :businessId
			   AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
			   AND v.twin_version_id = :versionId
			""";

	private final JdbcClient jdbcClient;

	public TwinBasisReader(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/**
	 * 최신 확정 Twin 의 기준.
	 *
	 * @throws BusinessException {@code TWIN_NOT_READY} — 확정 Twin 이 없다.
	 *                           <b>빈 기준으로 {@code 200} 을 주지 않는다</b> — 소비자가
	 *                           그것을 {@code AI-11} 에 넘기면 근거 없는 버전으로 답한다
	 */
	public Version latest(long businessId, long storeId) {
		return jdbcClient.sql(LATEST_SQL)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query((rs, rowNum) -> new Version(
						rs.getLong("version_no"),
						kst(rs.getObject("as_of_at", OffsetDateTime.class)),
						kst(rs.getObject("source_synced_at", OffsetDateTime.class))))
				.optional()
				.orElseThrow(() -> new BusinessException(ErrorCode.TWIN_NOT_READY));
	}

	/**
	 * 지정한 버전의 기준.
	 *
	 * @return 없거나 이 사업장·매장의 것이 아니면 {@link Optional#empty()}.
	 *         호출자가 {@code 404} 로 바꾼다 — {@code 403} 으로 "있지만 당신 것이 아니다"를
	 *         알려주지 않는다 (공통규약 §13.4)
	 */
	public Optional<Version> byId(long businessId, long storeId, long versionId) {
		return jdbcClient.sql(BY_ID_SQL)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("versionId", versionId)
				.query((rs, rowNum) -> new Version(
						rs.getLong("version_no"),
						kst(rs.getObject("as_of_at", OffsetDateTime.class)),
						null))
				.optional();
	}

	/**
	 * 한 Twin 버전의 기준.
	 *
	 * @param versionNo       계약의 {@code twinVersion} 이 이 값이다 ({@code OQ-014})
	 * @param asOf            데이터 기준 시각
	 * @param sourceSyncedAt  원천 동기화 시각. {@link #byId} 는 채우지 않는다
	 */
	public record Version(long versionNo, OffsetDateTime asOf, OffsetDateTime sourceSyncedAt) {
	}

	/**
	 * {@code TIMESTAMPTZ} 를 KST 표기로 옮긴다.
	 *
	 * <p>JDBC 는 세션 타임존(대개 UTC)으로 돌려준다. 그대로 직렬화하면 공통규약의
	 * {@code +09:00} 표기와 어긋나 사용자가 9시간 이른 시각으로 읽는다.
	 */
	private static OffsetDateTime kst(OffsetDateTime value) {
		return value == null ? null : value.atZoneSameInstant(KST).toOffsetDateTime();
	}
}
