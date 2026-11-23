package com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaDataset;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 서울시 상권분석서비스 원자료 행 → 참조 테이블 (Spec 2026-09-16 §핵심 설계 2·4).
 *
 * <p><b>OpenAPI 와 CSV 가 같은 매핑을 쓴다</b> (Spec 2026-09-26 D). 두 경로의 입력을 모두
 * OpenAPI 필드 이름({@code ADSTRD_CD}·{@code THSMON_SELNG_AMT}…)의 행으로 맞춰 여기로
 * 보낸다. 매핑이 두 벌이면 같은 분기를 API 로 넣었을 때와 CSV 로 넣었을 때 값이 달라질 수
 * 있고, 사장님이 보는 "우리 동네 평균" 이 적재 경로에 따라 바뀐다.
 *
 * <p>인증키와 무관하므로 항상 빈이 있다. 키가 없어도 CSV 로 적재할 수 있어야 한다.
 *
 * <pre>
 * 점포-행정동    → 동종업종 점포수 (평균의 분모)   SIMILR_INDUTY_STOR_CO
 * 추정매출-행정동 → 분기 총매출·매출건수           THSMON_SELNG_AMT · THSMON_SELNG_CO
 * </pre>
 */
@Component
public class CommercialAreaIngestor {

	private static final Logger log = LoggerFactory.getLogger(CommercialAreaIngestor.class);

	/** 출처. 적재 경로와 무관하게 같은 자료이므로 하나다 — 답변의 {@code sources[]} 가 된다. */
	static final CommercialAreaDataset DATASET = new CommercialAreaDataset(
			"서울열린데이터광장",
			"서울시 상권분석서비스(추정매출-행정동)",
			"https://data.seoul.go.kr/dataList/OA-22175/S/1/datasetView.do",
			"공공누리 1유형");

	private final JdbcCommercialAreaRepository repository;
	private final Clock clock;

	public CommercialAreaIngestor(JdbcCommercialAreaRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/**
	 * 한 분기를 적재한다.
	 *
	 * <p>같은 분기를 두 번 적재해도 행이 중복되지 않는다 —
	 * {@code commercial_area_stat_uk} 가 충돌 대상이고 UPDATE 로 떨어진다.
	 *
	 * <p><b>점포수가 없는 행도 적재한다.</b> 빼면 "그 동네 매출 자료가 아예 없다" 가 되는데
	 * 사실은 "평균을 낼 분모가 없다" 다. 총매출은 답할 수 있다.
	 *
	 * @param quarter   요청한 기준 분기. 점포수의 기준 분기로 기록된다
	 * @param storeRows 점포-행정동 행
	 * @param salesRows 추정매출-행정동 행
	 * @param via       적재 경로 ({@code API}/{@code CSV}). 로그용
	 * @return 반영된 행 수
	 */
	public int ingest(YearQuarter quarter, Iterable<JsonNode> storeRows,
			Iterable<JsonNode> salesRows, String via) {

		OffsetDateTime now = OffsetDateTime.now(clock);

		Map<String, Integer> storeCounts = storeCounts(storeRows);
		List<CommercialAreaStat> stats = stats(quarter, salesRows, storeCounts, now);

		if (stats.isEmpty()) {
			log.warn("ai.commercial_area.load via={} quarter={} rows=0 — 해당 분기 자료가 없다",
					via, quarter.code());
			return 0;
		}

		long datasetId = repository.upsertDataset(DATASET, now);
		int applied = repository.upsertStats(datasetId, stats, now);

		log.info("ai.commercial_area.load via={} quarter={} fetched={} applied={} storeCountRows={}",
				via, quarter.code(), stats.size(), applied, storeCounts.size());
		return applied;
	}

	/**
	 * 점포수를 먼저 통째로 읽어 둔다.
	 *
	 * <p>키는 {@code 행정동코드|업종코드} 다.
	 */
	static Map<String, Integer> storeCounts(Iterable<JsonNode> rows) {
		Map<String, Integer> out = new LinkedHashMap<>();
		for (JsonNode row : rows) {
			String key = key(text(row, "ADSTRD_CD"), text(row, "SVC_INDUTY_CD"));
			Integer count = integer(row, "SIMILR_INDUTY_STOR_CO");
			if (key != null && count != null) {
				out.put(key, count);
			}
		}
		return out;
	}

	static List<CommercialAreaStat> stats(YearQuarter quarter, Iterable<JsonNode> rows,
			Map<String, Integer> storeCounts, OffsetDateTime sourceUpdatedAt) {

		List<CommercialAreaStat> out = new ArrayList<>();

		for (JsonNode row : rows) {
			String dongCode = text(row, "ADSTRD_CD");
			String industryCode = text(row, "SVC_INDUTY_CD");
			Long amount = number(row, "THSMON_SELNG_AMT");
			if (dongCode == null || industryCode == null || amount == null) {
				// 원자료 한 행이 깨졌다고 적재 전체를 멈출 이유가 없다. 그 행만 건너뛴다.
				continue;
			}

			// 원자료의 기준 분기를 그대로 쓴다. 요청한 분기와 다를 수 있고, 그때 요청값으로
			// 덮어쓰면 DB 의 기준 기간이 실제 자료와 어긋난다 (BR-045 "기준 기간 표시").
			YearQuarter rowQuarter = YearQuarter.parse(text(row, "STDR_YYQU_CD"));
			if (rowQuarter == null) {
				continue;
			}

			Integer storeCount = storeCounts.get(key(dongCode, industryCode));

			out.add(new CommercialAreaStat(
					dongCode,
					textOrEmpty(row, "ADSTRD_CD_NM"),
					industryCode,
					textOrEmpty(row, "SVC_INDUTY_CD_NM"),
					rowQuarter,
					amount,
					numberOrZero(row, "THSMON_SELNG_CO"),
					storeCount,
					// 두 자료를 같은 분기로 맞춰 읽었으므로 점포수의 기준도 그 분기다.
					// 제공 기관이 한쪽만 갱신하면 여기가 달라지고, 그 사실이 답변의
					// limitations 로 나간다 (Spec §핵심 설계 4).
					storeCount == null ? null : quarter,
					sourceUpdatedAt,
					DATASET));
		}

		return out;
	}

	private static String key(String dongCode, String industryCode) {
		return dongCode == null || industryCode == null ? null : dongCode + "|" + industryCode;
	}

	private static String text(JsonNode row, String field) {
		JsonNode node = row.path(field);
		if (node.isMissingNode() || node.isNull()) {
			return null;
		}
		String value = node.asText().trim();
		// CSV 의 빈 칸은 "" 로 온다. 없는 값이다.
		return value.isEmpty() ? null : value;
	}

	private static String textOrEmpty(JsonNode row, String field) {
		String value = text(row, field);
		return value == null ? "" : value;
	}

	/**
	 * 금액·건수를 읽는다.
	 *
	 * <p>원자료는 금액을 문자열로 줄 때가 있고 소수점이 붙기도 한다. <b>원 단위 정수로
	 * 내린다</b> (CLAUDE.md §14) — 반올림하면 합계가 실제보다 커진다.
	 */
	private static Long number(JsonNode row, String field) {
		JsonNode node = row.path(field);
		if (node.isMissingNode() || node.isNull()) {
			return null;
		}
		if (node.isNumber()) {
			return node.longValue();
		}
		String raw = node.asText().trim();
		if (raw.isEmpty()) {
			return null;
		}
		try {
			return new java.math.BigDecimal(raw).setScale(0, java.math.RoundingMode.DOWN)
					.longValueExact();
		} catch (NumberFormatException | ArithmeticException e) {
			return null;
		}
	}

	private static long numberOrZero(JsonNode row, String field) {
		Long value = number(row, field);
		return value == null ? 0L : value;
	}

	private static Integer integer(JsonNode row, String field) {
		Long value = number(row, field);
		return value == null ? null : Math.toIntExact(value);
	}
}
