package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.card.application.CardPresetService;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.card.presentation.InternalCardPresetController;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CARD-01 HTTP 경계 (S15P21A308-300). 실제 정적 카탈로그를 쓴다 — 목으로 바꾸면 계약 필드명 매핑
 * ({@code directInputSchema ← directInputDefinition} 등)이 검증되지 않는다.
 */
class InternalCardPresetControllerTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String PATH = "/internal/card-presets";

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.standaloneSetup(
						new InternalCardPresetController(new CardPresetService(new StaticCardPresetCatalog())))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@Test
	@DisplayName("호출자·사용자 헤더가 없으면 401 이다 — 사업장 범위는 없지만 Gateway 를 거쳤다는 증거는 필요하다")
	void missingInternalHeadersAreUnauthorized() throws Exception {
		mvc.perform(get(PATH).header(InternalContextResolver.USER_ID, "7"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		mvc.perform(get(PATH).header(InternalContextResolver.CALLER, "gateway-api"))
				.andExpect(status().isUnauthorized());
		mvc.perform(get(PATH).header(InternalContextResolver.CALLER, "gateway-api").header(InternalContextResolver.USER_ID, "0"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("기본 호출은 카탈로그 전체를 계약 필드명으로 내보내고, 계약에 없는 필드는 감춘다")
	void listsCatalogWithContractFieldNames() throws Exception {
		JsonNode body = JSON.readTree(mvc.perform(scoped(get(PATH)).param("size", "100"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isArray())
				.andExpect(jsonPath("$.content[0].presetId").exists())
				.andExpect(jsonPath("$.content[0].directInputSchema").exists())
				.andExpect(jsonPath("$.content[0].effectSchemas").isArray())
				.andExpect(jsonPath("$.content[0].scheduleSchema").exists())
				.andExpect(jsonPath("$.content[0].guidance").doesNotExist())
				.andExpect(jsonPath("$.content[0].reviewReasons").doesNotExist())
				.andExpect(jsonPath("$.content[0].industries").doesNotExist())
				.andReturn().getResponse().getContentAsString());

		assertThat(body.path("content").size()).isGreaterThan(0);
		assertThat(body.path("page").path("totalElements").asInt()).isEqualTo(body.path("content").size());
		assertThat(body.path("page").path("number").asInt()).isZero();
	}

	@Test
	@DisplayName("category 로 걸러지고, ALL 과 생략은 전체다")
	void filtersByCategory() throws Exception {
		JsonNode all = JSON.readTree(mvc.perform(scoped(get(PATH)).param("category", "ALL").param("size", "100"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
		JsonNode staff = JSON.readTree(mvc.perform(scoped(get(PATH)).param("category", "STAFF").param("size", "100"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

		assertThat(staff.path("content").size()).isLessThanOrEqualTo(all.path("content").size());
		for (JsonNode item : staff.path("content")) {
			assertThat(item.path("category").asString()).isEqualTo("STAFF");
		}
	}

	@Test
	void canonicalActionTypeIsProvidedForHiringAndOutsourcing() throws Exception {
		mvc.perform(scoped(get(PATH)).param("category", "STAFF"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].actionType").value("EMPLOYEE_HIRING"));
		mvc.perform(scoped(get(PATH)).param("category", "STAFF"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[4].presetId").value("use-outsourcing"))
				.andExpect(jsonPath("$.content[4].actionType").value("COST_STRUCTURE_CHANGE"));
	}

	@Test
	@DisplayName("모르는 category, 음수 page, 0 size 는 400 이다")
	void malformedQueryIsBadRequest() throws Exception {
		mvc.perform(scoped(get(PATH)).param("category", "NOPE")).andExpect(status().isBadRequest());
		mvc.perform(scoped(get(PATH)).param("page", "-1")).andExpect(status().isBadRequest());
		mvc.perform(scoped(get(PATH)).param("size", "0")).andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("size 만큼 자르고, 페이지 정보는 전체 기준이다")
	void pagesTheCatalog() throws Exception {
		JsonNode page = JSON.readTree(mvc.perform(scoped(get(PATH)).param("page", "0").param("size", "1"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

		assertThat(page.path("content").size()).isEqualTo(1);
		assertThat(page.path("page").path("size").asInt()).isEqualTo(1);
		assertThat(page.path("page").path("totalElements").asInt()).isGreaterThanOrEqualTo(1);
		assertThat(page.path("page").path("totalPages").asInt()).isEqualTo(page.path("page").path("totalElements").asInt());
	}

	private static MockHttpServletRequestBuilder scoped(MockHttpServletRequestBuilder request) {
		return request
				.header(InternalContextResolver.USER_ID, "7")
				.header(InternalContextResolver.CALLER, "gateway-api");
	}

	@Test
	@DisplayName("중첩 입력 Schema도 공개 어휘를 사용하며 미입력 기본값은 null이다")
	void nestedSchemasUsePublicVocabulary() throws Exception {
		mvc.perform(scoped(get(PATH)).param("category", "STAFF"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].directInputSchema.effectType").value("RECURRING_EXPENSE"))
				.andExpect(jsonPath("$.content[0].directInputSchema.valueUnit").value("KRW"))
				.andExpect(jsonPath("$.content[0].directInputSchema.amountBasis").value("MONTHLY"))
				.andExpect(jsonPath("$.content[0].directInputSchema.min").value(0))
				.andExpect(jsonPath("$.content[0].directInputSchema.max").value(1000000000000L))
				.andExpect(jsonPath("$.content[0].effectSchemas[0].effectRole").value("DIRECT"))
				.andExpect(jsonPath("$.content[0].effectSchemas[0].effectType").value("RECURRING_EXPENSE"))
				.andExpect(jsonPath("$.content[0].effectSchemas[0].valueUnit").value("KRW"))
				.andExpect(jsonPath("$.content[0].effectSchemas[0].valueModes[0]").value("DIRECT"))
				.andExpect(jsonPath("$.content[0].directInputSchema.effectMeaning").doesNotExist())
				.andExpect(jsonPath("$.content[0].effectSchemas[0].role").doesNotExist());
		JsonNode body = JSON.readTree(mvc.perform(scoped(get(PATH))).andReturn().getResponse().getContentAsString());
		JsonNode direct = body.path("content").get(0).path("directInputSchema");
		assertThat(direct.has("defaultValue")).isTrue();
		assertThat(direct.get("defaultValue").isNull()).isTrue();
	}

	@Test
	@DisplayName("기간 Schema는 YYYY-MM과 runDurationMonths 범위를 제공한다")
	void scheduleUsesPublicDurationBounds() throws Exception {
		mvc.perform(scoped(get(PATH)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].scheduleSchema.monthFormat").value("YYYY-MM"))
				.andExpect(jsonPath("$.content[0].scheduleSchema.runDurationMonths.min").value(1))
				.andExpect(jsonPath("$.content[0].scheduleSchema.runDurationMonths.max").value(12))
				.andExpect(jsonPath("$.content[0].scheduleSchema.minimumDurationMonths").doesNotExist());
	}

	@Test
	@DisplayName("NON_NULL 설정에서도 미합의 의미와 null 기본값·범위를 보존한다")
	void preservesUnresolvedMeaningsAndExplicitNulls() throws Exception {
		JsonMapper nonNull = JsonMapper.builder().changeDefaultPropertyInclusion(v ->
				JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, JsonInclude.Include.NON_NULL)).build();
		// Read through the actual HTTP DTO, then serialize with the application inclusion policy.
		String raw = mvc.perform(scoped(get(PATH)).param("size", "100"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		var dto = JSON.readValue(raw, com.ssafy.apseogage.simulation.card.presentation.CardPresetResponse.class);
		JsonNode content = JSON.readTree(nonNull.writeValueAsString(dto)).path("content");
		assertThat(dto.content()).extracting(item -> item.presetId())
				.contains("settlement-delay", "buy-coffee-machine", "renegotiate-rent");
		for (JsonNode item : content) {
			assertThat(item.path("directInputSchema").has("defaultValue")).isTrue();
			assertThat(item.path("directInputSchema").get("defaultValue").isNull()).isTrue();
			// 아직 매핑이 합의되지 않은 카드에서도 직렬화가 값을 지어내지 않는다.
			// join-delivery-app 은 2026-09-22 에 입력 기준이 확정됐다
			// (Spec docs/specs/2026-09-22-card-input-and-preview.md §C).
			if (item.path("presetId").asString().equals("settlement-delay")) {
				JsonNode direct = item.path("directInputSchema");
				assertThat(direct.path("effectType").asString()).isEqualTo("SETTLEMENT_DELAY");
				assertThat(direct.path("amountBasis").asString()).isEqualTo("PER_EXECUTION");
				// 원 단위가 아니라 상한이 없다. 0 으로 채우지 않는다.
				assertThat(direct.get("max").isNull()).isTrue();
			}
			if (item.path("presetId").asString().equals("buy-coffee-machine"))
				assertThat(item.path("directInputSchema").path("amountBasis").asString()).isEqualTo("TOTAL");
			if (item.path("presetId").asString().equals("renegotiate-rent"))
				assertThat(item.path("directInputSchema").path("direction").asString()).isEqualTo("DECREASE");
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 20, 100, Integer.MAX_VALUE})
	@DisplayName("큰 양수 페이지는 곱셈 오버플로우 없이 빈 목록을 반환한다")
	void highPagesAreEmpty(int size) throws Exception {
		mvc.perform(scoped(get(PATH)).param("page", Integer.toString(Integer.MAX_VALUE)).param("size", Integer.toString(size)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty())
				.andExpect(jsonPath("$.page.number").value(Integer.MAX_VALUE))
				.andExpect(jsonPath("$.page.size").value(Math.min(size, 100)));
	}
}
