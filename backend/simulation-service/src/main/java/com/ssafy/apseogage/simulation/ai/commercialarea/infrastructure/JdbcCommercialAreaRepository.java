package com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.BusinessCommercialProfile;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaDataset;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 상권 참조 자료와 사업장 상권 프로필의 저장소 (Spec §DB 영향).
 *
 * <p>세 테이블 모두 {@code simulation} 스키마 소유다. 다른 서비스의 스키마를 읽지 않는다
 * (CLAUDE.md §6).
 *
 * <p>JPA 를 쓰지 않는다. 이 자료는 참조 테이블이라 도메인 상태 전이가 없고, 조회는
 * "행정동 × 업종의 최신 분기 한 행" 하나뿐이다 — {@code JdbcBacktestRunRepository} 와 같은 방식이다.
 */
@Repository
public class JdbcCommercialAreaRepository {

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcCommercialAreaRepository(DataSource dataSource) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	// ── 상권 집계 조회 ───────────────────────────────────────────────────────

	/**
	 * 행정동 × 업종의 <b>가장 최신 분기</b> 집계.
	 *
	 * <p>0건은 오류가 아니다. 서울 밖 사업장·자료 미적재·해당 업종 없음이 모두 여기로
	 * 모이고, 호출자가 빈 결과를 {@code NO_DATA_AVAILABLE} 경고로 바꾼다.
	 *
	 * <p>{@code base_year_quarter} 는 자리수 고정 문자열이라 사전순 = 시간순이다
	 * ({@link YearQuarter}). 그래서 {@code ORDER BY ... DESC LIMIT 1} 이 최신을 준다.
	 */
	public Optional<CommercialAreaStat> findLatest(String adminDongCode, String serviceIndustryCode) {
		List<CommercialAreaStat> rows = jdbc.query(
				"""
				SELECT s.admin_dong_code, s.admin_dong_name,
				       s.service_industry_code, s.service_industry_name,
				       s.base_year_quarter, s.total_sales_amount, s.total_sales_count,
				       s.store_count, s.store_count_base_year_quarter, s.source_updated_at,
				       d.provider, d.dataset_name, d.dataset_url, d.license
				  FROM simulation.commercial_area_stat s
				  JOIN simulation.commercial_area_dataset d
				    ON d.commercial_area_dataset_id = s.commercial_area_dataset_id
				 WHERE s.admin_dong_code = :adminDongCode
				   AND s.service_industry_code = :serviceIndustryCode
				 ORDER BY s.base_year_quarter DESC
				 LIMIT 1
				""",
				new MapSqlParameterSource()
						.addValue("adminDongCode", adminDongCode)
						.addValue("serviceIndustryCode", serviceIndustryCode),
				(rs, rowNum) -> stat(rs));

		return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
	}

	/** 조회 공통 SELECT. {@link #stat} 이 읽는 컬럼과 같다. */
	private static final String SELECT_STAT = """
			SELECT s.admin_dong_code, s.admin_dong_name,
			       s.service_industry_code, s.service_industry_name,
			       s.base_year_quarter, s.total_sales_amount, s.total_sales_count,
			       s.store_count, s.store_count_base_year_quarter, s.source_updated_at,
			       d.provider, d.dataset_name, d.dataset_url, d.license
			  FROM simulation.commercial_area_stat s
			  JOIN simulation.commercial_area_dataset d
			    ON d.commercial_area_dataset_id = s.commercial_area_dataset_id
			""";

	/**
	 * 한 업종·한 분기에서 행정동 코드가 {@code dongPrefix} 로 시작하는 동 전체
	 * (Spec 2026-09-27-chat-agent-and-area-insights — 순위는 구 코드 5자리, 2호점은 서울 {@code "11"}).
	 *
	 * <p>읽기 전용이다. 한 업종·한 분기는 서울 전체여도 수백 행이다.
	 */
	public List<CommercialAreaStat> findByIndustryAndQuarter(
			String serviceIndustryCode, YearQuarter quarter, String dongPrefix) {
		return jdbc.query(
				SELECT_STAT + """
				 WHERE s.service_industry_code = :serviceIndustryCode
				   AND s.base_year_quarter = :quarter
				   AND s.admin_dong_code LIKE :prefix
				 ORDER BY s.admin_dong_code
				""",
				new MapSqlParameterSource()
						.addValue("serviceIndustryCode", serviceIndustryCode)
						.addValue("quarter", quarter.code())
						.addValue("prefix", dongPrefix + "%"),
				(rs, rowNum) -> stat(rs));
	}

	/**
	 * 행정동 × 업종의 최근 {@code limit} 개 분기. <b>오래된 분기부터</b> 돌려준다 (Spec — 추세).
	 */
	public List<CommercialAreaStat> findHistory(String adminDongCode, String serviceIndustryCode, int limit) {
		List<CommercialAreaStat> rows = new java.util.ArrayList<>(jdbc.query(
				SELECT_STAT + """
				 WHERE s.admin_dong_code = :adminDongCode
				   AND s.service_industry_code = :serviceIndustryCode
				 ORDER BY s.base_year_quarter DESC
				 LIMIT :limit
				""",
				new MapSqlParameterSource()
						.addValue("adminDongCode", adminDongCode)
						.addValue("serviceIndustryCode", serviceIndustryCode)
						.addValue("limit", limit),
				(rs, rowNum) -> stat(rs)));
		java.util.Collections.reverse(rows);
		return rows;
	}

	/**
	 * 행정동·업종 코드가 참조 테이블에 실재하는가.
	 *
	 * <p>프로필 설정 시 검증한다. 없는 코드를 넣어 두면 조회가 영구히 0건이고 사용자는
	 * 이유를 알 수 없다 (Spec §예외 상황).
	 */
	public boolean existsCode(String adminDongCode, String serviceIndustryCode) {
		Integer count = jdbc.queryForObject(
				"""
				SELECT COUNT(*) FROM simulation.commercial_area_stat
				 WHERE admin_dong_code = :adminDongCode
				   AND service_industry_code = :serviceIndustryCode
				""",
				new MapSqlParameterSource()
						.addValue("adminDongCode", adminDongCode)
						.addValue("serviceIndustryCode", serviceIndustryCode),
				Integer.class);
		return count != null && count > 0;
	}

	// ── 사업장 상권 프로필 ───────────────────────────────────────────────────

	public Optional<BusinessCommercialProfile> findProfile(long businessId) {
		List<BusinessCommercialProfile> rows = jdbc.query(
				"""
				SELECT business_id, admin_dong_code, service_industry_code,
				       confirmed_by_user_id, confirmed_at
				  FROM simulation.business_commercial_profile
				 WHERE business_id = :businessId
				""",
				new MapSqlParameterSource().addValue("businessId", businessId),
				(rs, rowNum) -> new BusinessCommercialProfile(
						rs.getLong("business_id"),
						rs.getString("admin_dong_code"),
						rs.getString("service_industry_code"),
						rs.getLong("confirmed_by_user_id"),
						rs.getObject("confirmed_at", OffsetDateTime.class)));

		return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
	}

	/**
	 * 프로필을 설정한다. 같은 사업장에 두 번 넣어도 행은 하나다.
	 *
	 * <p>{@code business_commercial_profile_uk}(UNIQUE business_id)가 충돌 대상이다.
	 * 조회 후 분기하지 않는 이유는 그 사이에 다른 요청이 넣으면 유니크 위반으로 500 이 되기 때문이다.
	 */
	public void upsertProfile(BusinessCommercialProfile profile, OffsetDateTime now) {
		jdbc.update(
				"""
				INSERT INTO simulation.business_commercial_profile
				  (business_id, admin_dong_code, service_industry_code,
				   confirmed_by_user_id, confirmed_at, created_at, updated_at)
				VALUES
				  (:businessId, :adminDongCode, :serviceIndustryCode,
				   :confirmedByUserId, :confirmedAt, :now, :now)
				ON CONFLICT (business_id) DO UPDATE SET
				  admin_dong_code       = EXCLUDED.admin_dong_code,
				  service_industry_code = EXCLUDED.service_industry_code,
				  confirmed_by_user_id  = EXCLUDED.confirmed_by_user_id,
				  confirmed_at          = EXCLUDED.confirmed_at,
				  updated_at            = EXCLUDED.updated_at
				""",
				new MapSqlParameterSource()
						.addValue("businessId", profile.businessId())
						.addValue("adminDongCode", profile.adminDongCode())
						.addValue("serviceIndustryCode", profile.serviceIndustryCode())
						.addValue("confirmedByUserId", profile.confirmedByUserId())
						.addValue("confirmedAt", profile.confirmedAt())
						.addValue("now", now));
	}

	// ── 적재 ────────────────────────────────────────────────────────────────

	/** 출처를 등록하고 id 를 돌려준다. 같은 (provider, name) 이면 기존 행을 쓴다. */
	public long upsertDataset(CommercialAreaDataset dataset, OffsetDateTime loadedAt) {
		jdbc.update(
				"""
				INSERT INTO simulation.commercial_area_dataset
				  (provider, dataset_name, dataset_url, license, loaded_at)
				VALUES (:provider, :name, :url, :license, :loadedAt)
				ON CONFLICT (provider, dataset_name) DO UPDATE SET
				  dataset_url = EXCLUDED.dataset_url,
				  license     = EXCLUDED.license,
				  loaded_at   = EXCLUDED.loaded_at
				""",
				new MapSqlParameterSource()
						.addValue("provider", dataset.provider())
						.addValue("name", dataset.name())
						.addValue("url", dataset.url())
						.addValue("license", dataset.license())
						.addValue("loadedAt", loadedAt));

		Long id = jdbc.queryForObject(
				"""
				SELECT commercial_area_dataset_id FROM simulation.commercial_area_dataset
				 WHERE provider = :provider AND dataset_name = :name
				""",
				new MapSqlParameterSource()
						.addValue("provider", dataset.provider())
						.addValue("name", dataset.name()),
				Long.class);
		if (id == null) {
			throw new IllegalStateException("출처를 등록했는데 조회되지 않는다");
		}
		return id;
	}

	/**
	 * 집계 행을 넣는다. 같은 (행정동, 업종, 분기)면 덮어쓴다.
	 *
	 * <p>재적재 멱등성이다 — 같은 원자료를 두 번 넣어도 행이 중복되지 않는다
	 * ({@code commercial_area_stat_uk}).
	 *
	 * @return 실제로 반영된 행 수. 호출자가 입력 크기와 대조해 부분 적재를 잡는다
	 */
	public int upsertStats(long datasetId, List<CommercialAreaStat> stats, OffsetDateTime now) {
		if (stats.isEmpty()) {
			return 0;
		}
		int[] counts = jdbc.batchUpdate(
				"""
				INSERT INTO simulation.commercial_area_stat
				  (commercial_area_dataset_id, admin_dong_code, admin_dong_name,
				   service_industry_code, service_industry_name, base_year_quarter,
				   period_from, period_to, total_sales_amount, total_sales_count,
				   store_count, store_count_base_year_quarter, source_updated_at, created_at)
				VALUES
				  (:datasetId, :adminDongCode, :adminDongName,
				   :serviceIndustryCode, :serviceIndustryName, :baseYearQuarter,
				   :periodFrom, :periodTo, :totalSalesAmount, :totalSalesCount,
				   :storeCount, :storeCountBaseYearQuarter, :sourceUpdatedAt, :now)
				ON CONFLICT (admin_dong_code, service_industry_code, base_year_quarter) DO UPDATE SET
				  commercial_area_dataset_id    = EXCLUDED.commercial_area_dataset_id,
				  admin_dong_name               = EXCLUDED.admin_dong_name,
				  service_industry_name         = EXCLUDED.service_industry_name,
				  total_sales_amount            = EXCLUDED.total_sales_amount,
				  total_sales_count             = EXCLUDED.total_sales_count,
				  store_count                   = EXCLUDED.store_count,
				  store_count_base_year_quarter = EXCLUDED.store_count_base_year_quarter,
				  source_updated_at             = EXCLUDED.source_updated_at
				""",
				stats.stream()
						.map(s -> new MapSqlParameterSource()
								.addValue("datasetId", datasetId)
								.addValue("adminDongCode", s.adminDongCode())
								.addValue("adminDongName", s.adminDongName())
								.addValue("serviceIndustryCode", s.serviceIndustryCode())
								.addValue("serviceIndustryName", s.serviceIndustryName())
								.addValue("baseYearQuarter", s.baseYearQuarter().code())
								.addValue("periodFrom", s.baseYearQuarter().periodFrom())
								.addValue("periodTo", s.baseYearQuarter().periodTo())
								.addValue("totalSalesAmount", s.totalSalesAmount())
								.addValue("totalSalesCount", s.totalSalesCount())
								.addValue("storeCount", s.storeCount())
								.addValue("storeCountBaseYearQuarter",
										s.storeCountBaseYearQuarter() == null
												? null : s.storeCountBaseYearQuarter().code())
								.addValue("sourceUpdatedAt", s.sourceUpdatedAt())
								.addValue("now", now))
						.toArray(MapSqlParameterSource[]::new));

		// pgjdbc 가 reWriteBatchedInserts 로 재작성하면 개별 건수 대신 SUCCESS_NO_INFO(-2) 가
		// 온다 — 그대로 더하면 정상 적재가 음수로 계산된다
		// (JdbcBacktestTimelineRepository 와 같은 방어).
		int applied = 0;
		for (int c : counts) {
			applied += (c == java.sql.Statement.SUCCESS_NO_INFO) ? 1 : c;
		}
		return applied;
	}

	private static CommercialAreaStat stat(ResultSet rs) throws SQLException {
		// wasNull() 은 "마지막으로 읽은 컬럼" 을 가리킨다. 다른 컬럼을 하나라도 읽고
		// 나서 부르면 그 컬럼의 null 여부가 나온다 — 바로 다음 줄에서 확정한다.
		int rawStoreCount = rs.getInt("store_count");
		Integer storeCount = rs.wasNull() ? null : rawStoreCount;
		String storeQuarter = rs.getString("store_count_base_year_quarter");

		return new CommercialAreaStat(
				rs.getString("admin_dong_code"),
				rs.getString("admin_dong_name"),
				rs.getString("service_industry_code"),
				rs.getString("service_industry_name"),
				YearQuarter.parse(rs.getString("base_year_quarter")),
				rs.getLong("total_sales_amount"),
				rs.getLong("total_sales_count"),
				storeCount,
				storeQuarter == null ? null : YearQuarter.parse(storeQuarter),
				rs.getObject("source_updated_at", OffsetDateTime.class),
				new CommercialAreaDataset(
						rs.getString("provider"),
						rs.getString("dataset_name"),
						rs.getString("dataset_url"),
						rs.getString("license")));
	}
}
