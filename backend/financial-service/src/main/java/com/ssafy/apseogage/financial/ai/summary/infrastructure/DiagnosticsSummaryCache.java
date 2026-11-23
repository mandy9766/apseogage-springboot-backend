package com.ssafy.apseogage.financial.ai.summary.infrastructure;

import com.ssafy.apseogage.financial.ai.summary.domain.SummaryPeriod;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.financial.ai.summary.presentation.DiagnosticsSummaryResponse;
import java.time.YearMonth;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code AI-15} 응답 캐시 (Spec 2026-09-26-ai-chat-demo-upgrade §A·§B).
 *
 * <p><b>키에 Twin 버전이 있다.</b> 같은 버전이면 근거 숫자가 같으므로 요약도 같아야 하고
 * (명세 §6), 새 버전이 확정되면 키가 달라져 자연히 새로 만든다 — 오래된 요약이 새 Twin 에
 * 붙지 않는다. 그래서 만료 시각이 필요 없다. 쓸 때 같은 매장의 이전 버전 행을 지워 크기를 묶는다.
 *
 * <p><b>{@code UNAVAILABLE} 은 담지 않는다.</b> AI 장애는 일시적이다 — 담으면 장애가 끝나도
 * 그 버전 동안 요약이 영영 나오지 않는다. {@code DISCARDED} 는 담는다: 같은 근거로 다시 만들어도
 * 같은 검증을 받고, 매번 LLM 을 부르면 달을 바꿀 때마다 기다린다.
 *
 * <p><b>Redis 가 아니라 financial 스키마다.</b> NFR-019 가 Redis 용도를 제한한다. 캐시이므로
 * 이 테이블을 비워도 업무 데이터는 잃지 않는다.
 *
 * <p><b>캐시 장애는 요청을 막지 않는다.</b> 읽기 실패는 미스, 쓰기 실패는 버린다 —
 * 요약은 다시 만들 수 있고 수치는 이미 손에 있다 (FR-AI-013).
 */
@Component
public class DiagnosticsSummaryCache {

	private static final Logger log = LoggerFactory.getLogger(DiagnosticsSummaryCache.class);

	/**
	 * 요약 문장 형식 버전. <b>프롬프트·지표를 바꿔 문장 모양이 달라지면 올린다.</b>
	 *
	 * <p>키에 Twin 버전만 있으면 프롬프트를 고쳐도 같은 Twin 동안 옛 문장이 계속 나간다
	 * (Spec 2026-09-26-ai-answer-polish 5). 표시를 {@code response_json} 안의 별도 키로 두고
	 * 읽을 때 떼어 낸다 — 테이블·응답 계약을 바꾸지 않는다. 표시가 다른 행은 미스이고,
	 * 새로 만든 요약이 같은 키로 덮는다.
	 */
	static final String SUMMARY_FORMAT = "2026-09-26";

	private final JdbcClient jdbc;
	private final ObjectMapper mapper;

	public DiagnosticsSummaryCache(JdbcClient jdbc, ObjectMapper mapper) {
		this.jdbc = jdbc;
		this.mapper = mapper;
	}

	/** @param month {@code YEAR} 이면 {@code null} */
	public Optional<DiagnosticsSummaryResponse> find(
			long businessId, long storeId, long twinVersion, SummaryPeriod period, YearMonth month) {
		try {
			return jdbc.sql("""
							SELECT (response_json - 'summaryFormat')::text FROM financial.diagnostics_summary_cache
							 WHERE business_id = :business AND store_id = :store
							   AND twin_version_no = :version AND period = :period
							   AND summary_month IS NOT DISTINCT FROM CAST(:month AS VARCHAR)
							   AND response_json ->> 'summaryFormat' = :format
							""")
					.param("business", businessId).param("store", storeId).param("version", twinVersion)
					.param("period", period.name()).param("month", month == null ? null : month.toString())
					.param("format", SUMMARY_FORMAT)
					.query(String.class).optional()
					.map(json -> mapper.readValue(json, DiagnosticsSummaryResponse.class));
		} catch (RuntimeException e) {
			// 값·본문을 남기지 않는다 (명세 §6). 종류만.
			log.warn("진단 요약 캐시 읽기 실패. 새로 만든다. cause={}", e.getClass().getSimpleName());
			return Optional.empty();
		}
	}

	/**
	 * {@code UNAVAILABLE} 이면 아무것도 하지 않는다.
	 *
	 * <p>같은 키가 있으면 덮는다 — 읽지 못한 행(응답 형식이 바뀐 옛 행)이 매 요청 LLM 을 부르게 두지 않는다.
	 */
	public void save(
			long businessId, long storeId, long twinVersion, SummaryPeriod period, YearMonth month,
			DiagnosticsSummaryResponse response) {
		if (response.summaryStatus() == SummaryStatus.UNAVAILABLE) {
			return;
		}
		try {
			jdbc.sql("""
							DELETE FROM financial.diagnostics_summary_cache
							 WHERE business_id = :business AND store_id = :store AND twin_version_no < :version
							""")
					.param("business", businessId).param("store", storeId).param("version", twinVersion)
					.update();
			jdbc.sql("""
							INSERT INTO financial.diagnostics_summary_cache
							  (business_id, store_id, twin_version_no, period, summary_month, response_json)
							VALUES (:business, :store, :version, :period, :month,
							        CAST(:json AS JSONB) || jsonb_build_object('summaryFormat', CAST(:format AS TEXT)))
							ON CONFLICT ON CONSTRAINT diagnostics_summary_cache_key
							DO UPDATE SET response_json = EXCLUDED.response_json, created_at = CURRENT_TIMESTAMP
							""")
					.param("business", businessId).param("store", storeId).param("version", twinVersion)
					.param("period", period.name()).param("month", month == null ? null : month.toString())
					.param("json", mapper.writeValueAsString(response))
					.param("format", SUMMARY_FORMAT)
					.update();
		} catch (RuntimeException e) {
			log.warn("진단 요약 캐시 쓰기 실패. 다음 요청이 다시 만든다. cause={}", e.getClass().getSimpleName());
		}
	}
}
