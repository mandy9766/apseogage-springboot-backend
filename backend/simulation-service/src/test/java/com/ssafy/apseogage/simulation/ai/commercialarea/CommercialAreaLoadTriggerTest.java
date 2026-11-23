package com.ssafy.apseogage.simulation.ai.commercialarea;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.commercialarea.application.CommercialAreaProfileService;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.SeoulCommercialAreaCsvLoader;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 상권 적재 트리거 {@code POST /internal/commercial-area/loads} (Spec 2026-09-26 D) — 실제 PostgreSQL.
 *
 * <p>테스트 설정에는 인증키가 없다. 그래서 API 적재 빈이 없고, 그래도 CSV 는 적재돼야 한다 —
 * 운영에서 키 발급 전에 쓰는 경로가 바로 이것이다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "api"})
@Import(PostgresTestSupport.class)
@TestPropertySource(properties = "apseogage.commercial-area.csv-dir=build/tmp/commercial-area-trigger-test")
class CommercialAreaLoadTriggerTest {

	private static final Path DIR = Path.of("build", "tmp", "commercial-area-trigger-test");
	private static final String YEOKSAM1 = "11680640";
	private static final String KOREAN_FOOD = "CS100001";
	private static final long BUSINESS_ID = 5L;

	@Autowired private MockMvc mvc;
	@Autowired private JdbcClient jdbc;
	@Autowired private JdbcCommercialAreaRepository repository;
	@Autowired private CommercialAreaProfileService profiles;

	@BeforeEach
	void files() throws IOException {
		clean();
		Files.createDirectories(DIR);
		Charset cp949 = Charset.forName("MS949");
		Files.write(DIR.resolve(SeoulCommercialAreaCsvLoader.STORE_FILE), """
				기준_년분기_코드,행정동_코드,행정동_코드_명,서비스_업종_코드,서비스_업종_코드_명,점포_수,유사_업종_점포_수
				20252,11680640,역삼1동,CS100001,한식음식점,280,300
				20252,11680640,역삼1동,CS100002,중식음식점,40,45
				""".getBytes(cp949));
		Files.write(DIR.resolve(SeoulCommercialAreaCsvLoader.SALES_FILE), """
				기준_년분기_코드,행정동_코드,행정동_코드_명,서비스_업종_코드,서비스_업종_코드_명,당월_매출_금액,당월_매출_건수
				20252,11680640,역삼1동,CS100001,한식음식점,27000000000,900000
				20252,11680640,역삼1동,CS100002,중식음식점,2700000000,90000
				20251,11680640,역삼1동,CS100001,한식음식점,25000000000,800000
				""".getBytes(cp949));
	}

	@AfterEach
	void clean() {
		jdbc.sql("DELETE FROM simulation.business_commercial_profile").update();
		jdbc.sql("DELETE FROM simulation.commercial_area_stat").update();
		jdbc.sql("DELETE FROM simulation.commercial_area_dataset").update();
	}

	private org.springframework.test.web.servlet.ResultActions trigger(String body) throws Exception {
		return mvc.perform(post("/internal/commercial-area/loads")
				.header("X-Internal-Caller", "operator")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body));
	}

	private long rows() {
		return jdbc.sql("SELECT COUNT(*) FROM simulation.commercial_area_stat").query(Long.class).single();
	}

	@Test
	@DisplayName("CSV 로 한 분기를 적재하고, 두 번 불러도 행이 늘지 않는다")
	void csvLoadIsIdempotent() throws Exception {
		trigger("{\"yearQuarter\":\"20252\",\"source\":\"CSV\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.applied").value(2))
				.andExpect(jsonPath("$.source").value("CSV"));
		trigger("{\"yearQuarter\":\"20252\",\"source\":\"CSV\"}").andExpect(status().isOk());

		assertThat(rows()).isEqualTo(2);
		assertThat(repository.findLatest(YEOKSAM1, KOREAN_FOOD)).get().satisfies(s -> {
			assertThat(s.adminDongName()).isEqualTo("역삼1동");
			assertThat(s.serviceIndustryName()).isEqualTo("한식음식점");
			assertThat(s.storeCount()).isEqualTo(300);
			assertThat(s.baseYearQuarter().code()).isEqualTo("20252");
		});
	}

	@Test
	@DisplayName("적재 후 시연 사업장 프로필(역삼1동·한식음식점)을 설정하면 상권 자료가 있는 사업장이 된다")
	void profileAfterLoad() throws Exception {
		assertThat(profiles.hasStats(BUSINESS_ID)).isFalse();
		trigger("{\"yearQuarter\":\"20252\",\"source\":\"CSV\"}").andExpect(status().isOk());

		mvc.perform(put("/internal/businesses/{id}/commercial-profile", BUSINESS_ID)
						.header("X-User-Id", "6").header("X-Business-Id", String.valueOf(BUSINESS_ID))
						.header("X-Internal-Caller", "operator")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"adminDongCode\":\"11680640\",\"serviceIndustryCode\":\"CS100001\"}"))
				.andExpect(status().isOk());

		assertThat(profiles.hasStats(BUSINESS_ID)).isTrue();
		assertThat(profiles.hasStats(BUSINESS_ID + 1)).as("다른 사업장은 여전히 없다").isFalse();
	}

	@Test
	@DisplayName("인증키가 없으면 API 적재는 503 — CSV 로 하라고 안내한다")
	void apiWithoutKey() throws Exception {
		trigger("{\"yearQuarter\":\"20252\"}")
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("CSV")));
		assertThat(rows()).isZero();
	}

	@Test
	@DisplayName("분기 형식이 틀리면 400, 호출자 헤더가 없으면 401")
	void rejectsBadRequests() throws Exception {
		trigger("{\"yearQuarter\":\"2025Q2\",\"source\":\"CSV\"}").andExpect(status().isBadRequest());
		trigger("{\"yearQuarter\":\"20252\",\"source\":\"FTP\"}").andExpect(status().isBadRequest());
		mvc.perform(post("/internal/commercial-area/loads")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"yearQuarter\":\"20252\",\"source\":\"CSV\"}"))
				.andExpect(status().isUnauthorized());
		assertThat(rows()).isZero();
	}
}
