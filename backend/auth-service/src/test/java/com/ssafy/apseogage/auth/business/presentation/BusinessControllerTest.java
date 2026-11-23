package com.ssafy.apseogage.auth.business.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.auth.business.application.BusinessCreation;
import com.ssafy.apseogage.auth.business.application.BusinessService;
import com.ssafy.apseogage.auth.business.application.BusinessSummary;
import com.ssafy.apseogage.auth.business.application.BusinessView;
import com.ssafy.apseogage.auth.business.domain.Industry;
import com.ssafy.apseogage.auth.business.domain.MemberRole;
import com.ssafy.apseogage.auth.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 사업장 Controller 의 요청 검증 (BIZ-01~04).
 *
 * <p>{@code BusinessPersistenceTest} 는 Service 를 직접 불러 이 계층을 지나친다 —
 * {@code If-Match} 파싱과 페이지 파라미터 검증은 거기서 검증되지 않는다.
 */
class BusinessControllerTest {

	private static final String BIZ = "biz_01JAV8Q3M7XKPZ9WY2RTBCDEF";
	private static final String KEY = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";

	private BusinessService businessService;
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		businessService = mock(BusinessService.class);
		mvc = MockMvcBuilders.standaloneSetup(new BusinessController(businessService))
				.setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(
						Instant.parse("2026-09-11T00:00:00Z"), ZoneOffset.UTC)))
				.addFilters(new RequestIdFilter())
				.build();
	}

	/** 계약(BIZ-01 §2)이 요구하는 헤더다. 없으면 클라이언트가 자원 URI 를 조립해야 한다. */
	@Test
	@DisplayName("생성은 Location 헤더를 준다")
	void createReturnsLocation() throws Exception {
		when(businessService.create(anyLong(), any(), any(), any(), any(), any()))
				.thenReturn(new BusinessCreation(view(), true));

		mvc.perform(post("/internal/businesses")
						.header("X-User-Id", "42")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isCreated())
				.andExpect(header().string("Location", "/api/v1/businesses/" + BIZ))
				.andExpect(header().string("ETag", "\"3\""));
	}

	@Test
	@DisplayName("같은 키 재요청은 200 이고 Location 도 같다")
	void replayReturnsOk() throws Exception {
		when(businessService.create(anyLong(), any(), any(), any(), any(), any()))
				.thenReturn(new BusinessCreation(view(), false));

		mvc.perform(post("/internal/businesses")
						.header("X-User-Id", "42")
						.header("Idempotency-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isOk())
				.andExpect(header().string("Location", "/api/v1/businesses/" + BIZ));
	}

	/** 계약(BIZ-03 §2)이 요구하는 필드다. 없으면 변경 반영 시점을 알 수 없다. */
	@Test
	@DisplayName("수정 응답은 appliedFrom 과 updatedAt 을 준다")
	void updateReturnsAppliedFromAndUpdatedAt() throws Exception {
		when(businessService.update(anyLong(), eq(BIZ), eq(3L), any(), any(), any()))
				.thenReturn(view());

		mvc.perform(patch("/internal/businesses/" + BIZ)
						.header("X-User-Id", "42")
						.header("If-Match", "\"3\"")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.appliedFrom").value("NEXT_SIMULATION"))
				.andExpect(jsonPath("$.updatedAt").exists())
				// BIZ-01·02 전용 필드는 이 응답에 없다.
				.andExpect(jsonPath("$.createdAt").doesNotExist())
				.andExpect(jsonPath("$.twinVersion").doesNotExist());
	}

	@Test
	@DisplayName("W/ 약한 ETag 도 받는다")
	void acceptsWeakETag() throws Exception {
		when(businessService.update(anyLong(), eq(BIZ), eq(3L), any(), any(), any()))
				.thenReturn(view());

		mvc.perform(patch("/internal/businesses/" + BIZ)
						.header("X-User-Id", "42")
						.header("If-Match", "W/\"3\"")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isOk());
	}

	/**
	 * 형식 오류는 <b>불일치가 아니라</b> 400 이다.
	 *
	 * <p>409 를 주면 클라이언트가 "누가 먼저 바꿨다"로 읽고 재조회 후 같은 잘못된 값을
	 * 다시 보낸다.
	 */
	@ParameterizedTest
	@ValueSource(strings = {"not-a-version", "*", "abc"})
	@DisplayName("If-Match 형식 오류는 400 이고 서비스를 부르지 않는다")
	void malformedIfMatchIsValidationError(String ifMatch) throws Exception {
		mvc.perform(patch("/internal/businesses/" + BIZ)
						.header("X-User-Id", "42")
						.header("If-Match", ifMatch)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(businessService, never())
				.update(anyLong(), anyString(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("목록 기본값은 page=0 size=20 이다")
	void listUsesContractDefaults() throws Exception {
		when(businessService.list(anyLong(), any())).thenReturn(page());

		mvc.perform(get("/internal/businesses").header("X-User-Id", "42"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.number").value(0))
				.andExpect(jsonPath("$.page.size").value(20))
				.andExpect(jsonPath("$.content[0].role").value("OWNER"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"page=-1", "size=0", "size=101"})
	@DisplayName("page/size 범위 위반은 400 이고 서비스를 부르지 않는다")
	void pageParametersOutOfRangeAreRejected(String query) throws Exception {
		mvc.perform(get("/internal/businesses?" + query).header("X-User-Id", "42"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		verify(businessService, never()).list(anyLong(), any());
	}

	@Test
	@DisplayName("size 경계값 100 은 통과한다")
	void maximumPageSizeIsAccepted() throws Exception {
		when(businessService.list(anyLong(), any())).thenReturn(page());

		mvc.perform(get("/internal/businesses?size=100").header("X-User-Id", "42"))
				.andExpect(status().isOk());
	}

	private static BusinessView view() {
		return new BusinessView(
				BIZ,
				"로컬카페 역삼점",
				Industry.CAFE,
				4_000_000L,
				LocalDate.of(2024, 3, 2),
				null,
				Instant.parse("2026-09-11T01:00:00Z"),
				Instant.parse("2026-09-11T02:00:00Z"),
				3L);
	}

	private static Page<BusinessSummary> page() {
		return new PageImpl<>(
				List.of(new BusinessSummary(BIZ, "로컬카페 역삼점", MemberRole.OWNER, null)),
				PageRequest.of(0, 20),
				1);
	}
}
