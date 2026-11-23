package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 내 가게 금융 데이터를 읽는다 — Financial 의 {@code FIN-I02} 를 부른다.
 *
 * <p><b>이 Tool 이 챗봇의 금융 질문을 담당한다.</b> "8월 매출이 얼마야", "재료비가 왜
 * 올랐어" 가 여기로 온다.
 *
 * <p><b>{@code financial} 스키마를 직접 조회하지 않는다.</b> 그건 Financial 의 소유이고,
 * 편의를 위한 직접 조회는 금지다 (CLAUDE.md §6). Internal REST 가 정상 경로다.
 *
 * <p>{@code apseogage.financial.base-url} 이 비어 있으면 이 빈을 만들지 않는다. 그러면
 * {@code ToolRegistry} 에서 비어 있음이 드러나 게이트가
 * {@code CAPABILITY_NOT_INTEGRATED} 로 안내한다 — 주소 없이 등록하면 매 요청이
 * 연결 실패로 타임아웃을 소모하고, 사용자에게는 {@code NO_DATA_AVAILABLE}
 * ("데이터가 없다")로 보인다. 미연동과 데이터 없음은 사용자가 할 수 있는 행동이 다르다.
 *
 * <p><b>{@code @ConditionalOnProperty} 를 쓰지 않는다.</b> 그 조건은 값이 빈 문자열이면
 * "설정됐다"로 판정한다.
 */
@Component
@ConditionalOnExpression("!'${apseogage.financial.base-url:}'.isBlank()")
public class StoreFinancialReadTool implements ReadOnlyTool {

	private static final Logger log = LoggerFactory.getLogger(StoreFinancialReadTool.class);

	/** 공통규약 §13.5 가 정한 Simulation → Financial 상한. 호출자가 타임아웃을 소유한다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(3);

	/** 계약이 정한 조회 상한. 서버도 검사하지만 왕복을 아낀다. */
	private static final int MAX_MONTHS = 12;

	private final RestClient restClient;
	private final String baseUrl;

	public StoreFinancialReadTool(@Value("${apseogage.financial.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;

		org.springframework.http.client.SimpleClientHttpRequestFactory factory =
				new org.springframework.http.client.SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(1));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public ToolCode code() {
		return ToolCode.STORE_FINANCIAL_READ;
	}

	/**
	 * 기간의 금융 Safe Context 를 읽는다.
	 *
	 * <p><b>범위는 {@code params} 에서 오지 않는다.</b> {@code businessId}·{@code storeId} 는
	 * 예약 이름이라 이미 걷혀 있고, 헤더로만 보낸다 (FR-AI-016, NFR-007).
	 *
	 * <p>기간은 LLM 이 고른다 — 그래서 여기서 한 번, 서버에서 다시 검사한다.
	 * 형식은 {@code ToolCode.ParamRule.ISO_LOCAL_DATE} 가 이미 봤으므로 여기서는
	 * <b>파라미터 사이의 의미 규칙</b>(순서·길이)만 본다.
	 *
	 * @return 조회 결과. 데이터가 없거나 Twin 이 없으면 <b>빈 Map</b> —
	 *         게이트가 {@code NO_DATA_AVAILABLE} 경고로 바꾼다
	 */
	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		LocalDate from = date(params.get("from"));
		LocalDate to = date(params.get("to"));

		// 기간이 뒤집혔거나 너무 길면 조회하지 않는다. 오류로 올리지 않는 이유는,
		// 모델이 기간을 잘못 고른 것이 사용자 질문의 실패는 아니기 때문이다 —
		// 이 Tool 만 UNAVAILABLE 이 되고 나머지 답변은 계속 만든다 (FR-AI-017, FR-AI-018).
		if (from == null || to == null || from.isAfter(to) || months(from, to) > MAX_MONTHS) {
			log.debug("금융 조회 기간이 유효하지 않다. 조회를 건너뛴다");
			return Map.of();
		}

		Response body;
		try {
			body = restClient.get()
					.uri(baseUrl + "/internal/stores/{storeId}/financial-context?from={from}&to={to}",
							context.storeId(), from.toString(), to.toString())
					.header("X-User-Id", String.valueOf(context.userId()))
					.header("X-Business-Id", String.valueOf(context.businessId()))
					.header("X-Store-Id", String.valueOf(context.storeId()))
					.header(RequestIdFilter.HEADER, currentRequestId())
					.header("X-Internal-Caller", "simulation")
					// retrieve() 가 아니라 exchange() 다. 상태를 먼저 보고 <b>성공일 때만</b>
					// 본문을 읽는다 — 오류 본문은 이 응답 모양이 아니므로 읽으려 하면
					// 역직렬화가 실패하고, 데이터 없음이 장애로 뒤바뀐다.
					.exchange((request, response) -> {
						HttpStatusCode status = response.getStatusCode();
						// 409(확정 Twin 없음)·404 는 "데이터가 없다"다. 예외로 올리면
						// 게이트가 FAILED 로 격리해 사용자에게 장애로 보인다.
						if (isNoData(status)) {
							return null;
						}
						if (!status.is2xxSuccessful()) {
							throw new IllegalStateException(
									"금융 데이터 조회 실패: HTTP " + status.value());
						}
						return response.bodyTo(Response.class);
					});
		} catch (IllegalStateException e) {
			throw e;
		} catch (RuntimeException e) {
			// 타임아웃·연결 실패는 게이트가 FAILED 로 격리한다 (FIN-I02 §4).
			// 응답 본문을 메시지에 담지 않는다 — 금융 수치가 로그로 흘러간다.
			throw new IllegalStateException(
					"금융 데이터 조회 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null || body.basis() == null) {
			return Map.of();
		}

		return payload(body);
	}

	/** {@code 404}·{@code 409} 는 장애가 아니라 데이터 없음이다. */
	private static boolean isNoData(HttpStatusCode status) {
		return status.value() == 404 || status.value() == 409;
	}

	/**
	 * Safe Context 로 옮긴다.
	 *
	 * <p><b>계약 응답을 그대로 통과시키지 않는다.</b> Financial 이 필드를 늘리면 그것이
	 * 검증 없이 프롬프트로 나간다 — 여기서 고른 필드만 나간다 (NFR-034).
	 *
	 * <p>{@code twinVersionId}(내부 PK)는 담지 않는다. 답변 출처에는 버전 번호만 쓴다
	 * (API 공통규약 §5).
	 */
	private static Map<String, Object> payload(Response body) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("from", body.period().from());
		payload.put("to", body.period().to());
		payload.put("twinVersion", body.basis().versionNo());
		payload.put("asOf", body.basis().asOf());
		payload.put("currentCashBalance", body.currentCashBalance());
		payload.put("monthly", body.monthly() == null ? List.of() : body.monthly().stream()
				.map(StoreFinancialReadTool::monthly)
				.toList());
		// 0이어도 담는다. 감추면 답변이 거짓이 된다 — 미분류 거래가 40건인데
		// 순현금흐름만 말하면 사용자는 완전한 수치로 믿는다.
		payload.put("unclassifiedTransactionCount",
				body.coverage() == null ? 0 : body.coverage().unclassifiedTransactionCount());
		payload.put("unmatchedSettlementCount",
				body.coverage() == null ? 0 : body.coverage().unmatchedSettlementCount());
		return payload;
	}

	private static Map<String, Object> monthly(Monthly m) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("month", m.month());
		row.put("cashIn", m.cashIn());
		row.put("cashOut", m.cashOut());
		row.put("netCashFlow", m.netCashFlow());
		row.put("sales", m.sales());
		// POS 매출. 입금(sales)과 다른 축이다 — 합치지 않는다 (BR-001, Spec 2026-09-26 C4).
		row.put("posSales", m.posSales());
		row.put("materialCost", m.materialCost());
		row.put("laborCost", m.laborCost());
		row.put("rent", m.rent());
		// 매출 0인 달은 null 이다. 0.0 으로 바꾸지 않는다 — 근거 없는 수치가 된다.
		row.put("materialCostRatio", m.materialCostRatio());
		return row;
	}

	private static LocalDate date(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(raw.trim());
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private static long months(LocalDate from, LocalDate to) {
		return java.time.temporal.ChronoUnit.MONTHS.between(
				java.time.YearMonth.from(from), java.time.YearMonth.from(to)) + 1;
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/**
	 * {@code FIN-I02} 응답.
	 *
	 * <p>필요한 필드만 선언한다. Spring 의 기본 Jackson 변환기는 모르는 필드를 무시하므로
	 * Financial 이 필드를 늘려도 이 호출이 깨지지 않고, 동시에 그 필드가 조용히
	 * 프롬프트로 흘러가지도 않는다.
	 */
	private record Response(
			Period period,
			Basis basis,
			List<Monthly> monthly,
			long currentCashBalance,
			Coverage coverage) {
	}

	private record Period(String from, String to) {
	}

	private record Basis(long versionNo, String asOf) {
	}

	/**
	 * {@code FIN-I02} 의 월별 실적.
	 *
	 * <p><b>항목별 금액은 {@code Long} 이다</b> ({@code S15P21A308-447}). 계약이 "그 분류의
	 * 거래를 한 건도 보지 못했다" 를 {@code null} 로 표현하는데, primitive {@code long} 으로
	 * 받으면 Jackson 이 그것을 <b>0 으로 뭉갠다.</b> 그러면 분류가 없는 상태가 "매출 0원" 이
	 * 되어 확정 수치로 실리고, AI 가 그렇게 말해도 교차검증을 통과한다.
	 *
	 * <p>{@code cashIn}·{@code cashOut}·{@code netCashFlow} 는 {@code direction} 기준이라
	 * 분류와 무관하고 항상 값이 있다.
	 */
	private record Monthly(
			String month,
			long cashIn,
			long cashOut,
			long netCashFlow,
			Long sales,
			Long materialCost,
			Long laborCost,
			Long rent,
			Double materialCostRatio,
			/** POS 매출 합계. POS 자료가 없는 달은 {@code null} 이다. */
			Long posSales) {
	}

	private record Coverage(int unclassifiedTransactionCount, int unmatchedSettlementCount) {
	}
}
