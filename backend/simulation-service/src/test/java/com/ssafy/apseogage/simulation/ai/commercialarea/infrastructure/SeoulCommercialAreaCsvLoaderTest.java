package com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 서울시 상권 CSV → OpenAPI 필드 행 → 참조 행 (Spec 2026-09-26 D).
 *
 * <p>픽스처는 실제 제공 파일과 같이 <b>cp949</b> 로 쓴다. UTF-8 로 쓰면 인코딩 처리가
 * 틀려도 테스트가 통과한다.
 */
class SeoulCommercialAreaCsvLoaderTest {

	static final Charset CP949 = Charset.forName("MS949");

	static final String STORE_CSV = """
			기준_년분기_코드,행정동_코드,행정동_코드_명,서비스_업종_코드,서비스_업종_코드_명,점포_수,유사_업종_점포_수,개업_율,개업_점포_수,폐업_률,폐업_점포_수,프랜차이즈_점포_수
			20252,11680640,역삼1동,CS100001,한식음식점,280,300,2,6,3,9,20
			20252,11680640,역삼1동,CS100002,중식음식점,40,45,0,0,0,0,5
			20251,11680640,역삼1동,CS100001,한식음식점,270,290,1,3,2,6,20
			""";

	static final String SALES_CSV = """
			기준_년분기_코드,행정동_코드,행정동_코드_명,서비스_업종_코드,서비스_업종_코드_명,당월_매출_금액,당월_매출_건수,주중_매출_금액
			20252,11680640,역삼1동,CS100001,한식음식점,27000000000,900000,20000000000
			"20252","11680640","역삼1동","CS100002","중식음식점","2700000000.7","90000","1"
			20251,11680640,역삼1동,CS100001,한식음식점,25000000000,800000,19000000000
			""";

	private static final OffsetDateTime NOW =
			OffsetDateTime.of(2026, 9, 26, 10, 0, 0, 0, ZoneOffset.ofHours(9));

	static void write(Path dir, String name, String body, Charset charset) throws IOException {
		Files.write(dir.resolve(name), body.getBytes(charset));
	}

	private static Map<String, List<String>> salesColumns() {
		return Map.of("STDR_YYQU_CD", List.of("기준_년분기_코드"), "ADSTRD_CD", List.of("행정동_코드"),
				"ADSTRD_CD_NM", List.of("행정동_코드_명"), "SVC_INDUTY_CD", List.of("서비스_업종_코드"),
				"SVC_INDUTY_CD_NM", List.of("서비스_업종_코드_명"),
				"THSMON_SELNG_AMT", List.of("당월_매출_금액"), "THSMON_SELNG_CO", List.of("당월_매출_건수"));
	}

	@Test
	@DisplayName("cp949 CSV 를 OpenAPI 필드 이름으로 읽고 요청 분기 행만 남긴다 — 따옴표 칸도 읽는다")
	void readsCp949AndFiltersQuarter(@TempDir Path dir) throws IOException {
		write(dir, SeoulCommercialAreaCsvLoader.SALES_FILE, SALES_CSV, CP949);

		List<JsonNode> rows = SeoulCommercialAreaCsvLoader.read(
				dir.resolve(SeoulCommercialAreaCsvLoader.SALES_FILE), YearQuarter.parse("20252"),
				salesColumns());

		assertThat(rows).hasSize(2);
		assertThat(rows.get(0).path("ADSTRD_CD_NM").asText()).isEqualTo("역삼1동");
		assertThat(rows.get(0).path("SVC_INDUTY_CD_NM").asText()).isEqualTo("한식음식점");
		assertThat(rows.get(1).path("SVC_INDUTY_CD").asText()).isEqualTo("CS100002");
		assertThat(rows.get(0).has("주중_매출_금액")).isFalse();
	}

	@Test
	@DisplayName("UTF-8 BOM 판본도 읽는다 — 첫 열 이름에 BOM 이 붙어 '열이 없다' 가 되지 않는다")
	void readsUtf8Bom(@TempDir Path dir) throws IOException {
		write(dir, SeoulCommercialAreaCsvLoader.SALES_FILE, "﻿" + SALES_CSV, StandardCharsets.UTF_8);

		assertThat(SeoulCommercialAreaCsvLoader.read(
				dir.resolve(SeoulCommercialAreaCsvLoader.SALES_FILE), YearQuarter.parse("20251"),
				salesColumns())).singleElement()
				.satisfies(r -> assertThat(r.path("ADSTRD_CD_NM").asText()).isEqualTo("역삼1동"));
	}

	@Test
	@DisplayName("필요한 열이 없으면 거절한다 — 조용히 0행 적재하지 않는다")
	void missingColumnFails(@TempDir Path dir) throws IOException {
		write(dir, SeoulCommercialAreaCsvLoader.SALES_FILE,
				"기준_년분기_코드,행정동_코드\n20252,11680640\n", CP949);

		assertThatThrownBy(() -> SeoulCommercialAreaCsvLoader.read(
				dir.resolve(SeoulCommercialAreaCsvLoader.SALES_FILE), YearQuarter.parse("20252"),
				salesColumns()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("열이 없습니다");
	}

	@Test
	@DisplayName("파일이 없으면 거절한다")
	void missingFileFails(@TempDir Path dir) {
		assertThatThrownBy(() -> SeoulCommercialAreaCsvLoader.read(
				dir.resolve("없는.csv"), YearQuarter.parse("20252"), salesColumns()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("파일이 없습니다");
	}

	@Test
	@DisplayName("CSV 와 OpenAPI 가 같은 행을 같은 참조 행으로 만든다 — 매핑이 하나다")
	void csvAndApiMapIdentically(@TempDir Path dir) throws IOException {
		write(dir, SeoulCommercialAreaCsvLoader.STORE_FILE, STORE_CSV, CP949);
		write(dir, SeoulCommercialAreaCsvLoader.SALES_FILE, SALES_CSV, CP949);
		YearQuarter quarter = YearQuarter.parse("20252");

		Map<String, List<String>> storeColumns = Map.of("STDR_YYQU_CD", List.of("기준_년분기_코드"),
				"ADSTRD_CD", List.of("행정동_코드"), "ADSTRD_CD_NM", List.of("행정동_코드_명"),
				"SVC_INDUTY_CD", List.of("서비스_업종_코드"), "SVC_INDUTY_CD_NM", List.of("서비스_업종_코드_명"),
				"SIMILR_INDUTY_STOR_CO", List.of("유사_업종_점포_수", "전체_점포_수"));
		List<JsonNode> csvStores = SeoulCommercialAreaCsvLoader.read(
				dir.resolve(SeoulCommercialAreaCsvLoader.STORE_FILE), quarter, storeColumns);
		List<JsonNode> csvSales = SeoulCommercialAreaCsvLoader.read(
				dir.resolve(SeoulCommercialAreaCsvLoader.SALES_FILE), quarter, salesColumns());

		// OpenAPI 응답의 row 모양 — 숫자는 JSON 숫자로 온다.
		ObjectMapper json = new ObjectMapper();
		List<JsonNode> apiStores = List.of(json.readTree("""
				{"STDR_YYQU_CD":"20252","ADSTRD_CD":"11680640","ADSTRD_CD_NM":"역삼1동",
				 "SVC_INDUTY_CD":"CS100001","SVC_INDUTY_CD_NM":"한식음식점","STOR_CO":280,"SIMILR_INDUTY_STOR_CO":300}"""),
				json.readTree("""
				{"STDR_YYQU_CD":"20252","ADSTRD_CD":"11680640","ADSTRD_CD_NM":"역삼1동",
				 "SVC_INDUTY_CD":"CS100002","SVC_INDUTY_CD_NM":"중식음식점","STOR_CO":40,"SIMILR_INDUTY_STOR_CO":45}"""));
		List<JsonNode> apiSales = List.of(json.readTree("""
				{"STDR_YYQU_CD":"20252","ADSTRD_CD":"11680640","ADSTRD_CD_NM":"역삼1동",
				 "SVC_INDUTY_CD":"CS100001","SVC_INDUTY_CD_NM":"한식음식점",
				 "THSMON_SELNG_AMT":27000000000,"THSMON_SELNG_CO":900000}"""),
				json.readTree("""
				{"STDR_YYQU_CD":"20252","ADSTRD_CD":"11680640","ADSTRD_CD_NM":"역삼1동",
				 "SVC_INDUTY_CD":"CS100002","SVC_INDUTY_CD_NM":"중식음식점",
				 "THSMON_SELNG_AMT":2700000000.7,"THSMON_SELNG_CO":90000}"""));

		List<CommercialAreaStat> fromCsv = CommercialAreaIngestor.stats(quarter, csvSales,
				CommercialAreaIngestor.storeCounts(csvStores), NOW);
		List<CommercialAreaStat> fromApi = CommercialAreaIngestor.stats(quarter, apiSales,
				CommercialAreaIngestor.storeCounts(apiStores), NOW);

		assertThat(fromCsv).isEqualTo(fromApi);
		assertThat(fromCsv.get(0).storeCount()).as("분모는 유사업종 점포수다 — 점포_수(280)가 아니다")
				.isEqualTo(300);
		assertThat(fromCsv.get(0).averageMonthlySales()).isEqualTo(27_000_000_000L / 300 / 3);
		assertThat(fromCsv.get(1).totalSalesAmount()).as("소수점은 내린다").isEqualTo(2_700_000_000L);
	}

	@Test
	@DisplayName("점포수 열이 '전체_점포_수' 인 판본도 같은 분모로 읽는다")
	void storeCountAlias(@TempDir Path dir) throws IOException {
		write(dir, SeoulCommercialAreaCsvLoader.STORE_FILE, """
				기준_년분기_코드,행정동_코드,행정동_코드_명,서비스_업종_코드,서비스_업종_코드_명,점포_수,전체_점포_수
				20252,11680640,역삼1동,CS100001,한식음식점,280,300
				""", CP949);

		List<JsonNode> rows = SeoulCommercialAreaCsvLoader.read(
				dir.resolve(SeoulCommercialAreaCsvLoader.STORE_FILE), YearQuarter.parse("20252"),
				Map.of("STDR_YYQU_CD", List.of("기준_년분기_코드"), "ADSTRD_CD", List.of("행정동_코드"),
						"SVC_INDUTY_CD", List.of("서비스_업종_코드"),
						"SIMILR_INDUTY_STOR_CO", List.of("유사_업종_점포_수", "전체_점포_수")));

		assertThat(CommercialAreaIngestor.storeCounts(rows)).containsEntry("11680640|CS100001", 300);
	}
}
