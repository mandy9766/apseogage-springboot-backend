package com.ssafy.apseogage.financial.transaction;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.transaction.application.TransactionAuditService;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionAuditController;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * TX-10 의 매장 범위 중 <b>헤더와 경로가 어긋난 호출</b>을 보는 테스트 (BE-014 · NFR-007).
 *
 * <p>{@link TransactionAuditTest} 와 보는 것이 다르다. 그쪽은 서비스를 직접 불러
 * <b>범위에 없는 이벤트</b>가 안 나오는 것을 보고, 여기는 컨트롤러가 <b>요청 자체</b>를
 * 막는 것을 본다. 조회 조건은 경로의 {@code storeId} 를 쓰므로, 헤더가 다른 매장이어도
 * 서비스까지 내려가면 경로 매장의 데이터가 정상으로 조회된다 — 서비스 테스트로는 이 구멍이
 * 잡히지 않는다.
 *
 * <p>{@code SettlementExplanationControllerTest} 와 같은 형태다. DB 가 필요 없어
 * standalone 으로 세운다.
 */
class TransactionAuditControllerTest {

	private static final String PATH = "/internal/stores/42/transactions/cfe_abc/audit";

	private final TransactionAuditService service = mock(TransactionAuditService.class);
	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.standaloneSetup(new TransactionAuditController(service))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).build();
	}

	@Test
	@DisplayName("헤더 매장과 경로 매장이 다르면 404 다 — 403 이 아니다 (NFR-007)")
	void storeMismatchIsNotFound() throws Exception {
		mvc.perform(get(PATH)
						.header("X-User-Id", 1)
						.header("X-Business-Id", 7)
						.header("X-Store-Id", 43)
						.header(InternalContextResolver.CALLER, "gateway"))
				.andExpect(status().isNotFound());

		// 서비스까지 내려갔다면 경로 매장(42)의 데이터를 읽어 200 이 나갔을 것이다.
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("헤더 매장과 경로 매장이 같으면 조회된다 — 위 404 가 다른 이유로 난 것이 아니다")
	void matchingStoreIsServed() throws Exception {
		when(service.read(anyLong(), anyLong(), anyString())).thenReturn(audit());

		mvc.perform(get(PATH)
						.header("X-User-Id", 1)
						.header("X-Business-Id", 7)
						.header("X-Store-Id", 42)
						.header(InternalContextResolver.CALLER, "gateway"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.eventId").value("cfe_abc"));
	}

	private static TransactionAuditService.Audit audit() {
		return new TransactionAuditService.Audit(
				"cfe_abc", "TRANSACTION", "SETTLED", "INFLOW", 1_000L,
				Instant.parse("2026-01-02T00:00:00Z"), null,
				Instant.parse("2026-01-02T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z"),
				null, null,
				new TransactionAuditService.Classification(null, null, "UNCLASSIFIED", false,
						"NONE", 0L),
				List.of());
	}
}
