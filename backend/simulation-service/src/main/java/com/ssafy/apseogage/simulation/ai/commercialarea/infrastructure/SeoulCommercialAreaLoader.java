package com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 서울시 상권분석서비스 OpenAPI 를 참조 테이블로 적재한다 (Spec §핵심 설계 2).
 *
 * <p><b>런타임 조회 경로가 아니다.</b> 챗봇이 질문마다 부르는 것은
 * {@code CommercialAreaReadTool} 이고 그쪽은 우리 테이블만 읽는다. 분기 갱신 자료를
 * 질문마다 외부로 부르면 제공 기관의 응답 시간이 챗봇의 40초 예산 안으로 들어오고,
 * 인증키가 사용자 요청 경로에 놓인다.
 *
 * <p>두 자료를 같은 기준 분기로 읽어 {@link CommercialAreaIngestor} 에 넘긴다. 매핑은
 * 그쪽이 가진다 — CSV 경로와 같은 매핑을 쓰기 위해서다 (Spec 2026-09-26 D).
 *
 * <pre>
 * VwsmAdstrdSelngW  추정매출-행정동  → 분기 총매출·매출건수
 * VwsmAdstrdStorW   점포-행정동      → 동종업종 점포수 (평균의 분모)
 * </pre>
 *
 * <p><b>인증키가 없으면 이 빈은 만들어지지 않는다.</b> 그래도 Tool 과 조회는 동작한다 —
 * 자료가 비어 있을 뿐이고 그건 {@code NO_DATA_AVAILABLE} 이다. 키를 코드·설정에 넣지
 * 않는다 (CLAUDE.md §9). {@code @ConditionalOnProperty} 를 쓰지 않는 이유는 그 조건이
 * 빈 문자열을 "설정됨" 으로 보기 때문이다.
 *
 * <p>원자료는 공공누리 1유형(출처표시, 상업적 이용·변경 가능)이라 재배포·가공에 제약이
 * 없다. 출처는 {@code commercial_area_dataset} 에 남고 답변의 {@code sources[]} 로 나간다.
 */
@Component
@ConditionalOnExpression("!'${apseogage.commercial-area.seoul-api-key:}'.isBlank()")
public class SeoulCommercialAreaLoader {

	/** 추정매출-행정동. */
	private static final String SALES_SERVICE = "VwsmAdstrdSelngW";

	/** 점포-행정동. */
	private static final String STORE_SERVICE = "VwsmAdstrdStorW";

	/** 제공 기관이 정한 1회 최대 건수. 넘기면 {@code ERROR-336} 이다. */
	private static final int PAGE_SIZE = 1000;

	/**
	 * 한 번의 적재가 읽을 최대 페이지.
	 *
	 * <p>행정동 약 425개 × 업종 약 100개 = 4만여 행이라 50페이지면 한 분기를 덮는다.
	 * 상한을 두는 이유는 제공 기관이 페이징 끝을 잘못 알려줄 때 무한히 도는 것을
	 * 막기 위해서다.
	 */
	private static final int MAX_PAGES = 60;

	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	private final CommercialAreaIngestor ingestor;
	private final RestClient restClient;
	private final String apiKey;
	private final String baseUrl;

	public SeoulCommercialAreaLoader(
			CommercialAreaIngestor ingestor,
			@Value("${apseogage.commercial-area.seoul-api-key}") String apiKey,
			@Value("${apseogage.commercial-area.seoul-base-url:http://openapi.seoul.go.kr:8088}")
			String baseUrl) {

		this.ingestor = ingestor;
		this.apiKey = apiKey;
		this.baseUrl = baseUrl;

		org.springframework.http.client.SimpleClientHttpRequestFactory factory =
				new org.springframework.http.client.SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(3));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	/**
	 * 한 분기를 적재한다. 같은 분기를 두 번 적재해도 행이 중복되지 않는다.
	 *
	 * <p>점포수를 먼저 통째로 읽는다. 매출 행마다 점포 API 를 부르면 4만 번 호출이 된다.
	 *
	 * @return 반영된 행 수
	 */
	public int load(YearQuarter quarter) {
		List<JsonNode> stores = rows(STORE_SERVICE, quarter);
		List<JsonNode> sales = rows(SALES_SERVICE, quarter);
		return ingestor.ingest(quarter, stores, sales, "API");
	}

	/** 페이징을 끝까지 돈다. {@code list_total_count} 를 믿되 {@link #MAX_PAGES} 로 막는다. */
	private List<JsonNode> rows(String service, YearQuarter quarter) {
		List<JsonNode> out = new ArrayList<>();

		for (int page = 0; page < MAX_PAGES; page++) {
			int start = page * PAGE_SIZE + 1;
			int end = start + PAGE_SIZE - 1;

			JsonNode body = get(service, start, end, quarter);
			JsonNode envelope = body == null ? null : body.path(service);
			JsonNode rows = envelope == null ? null : envelope.path("row");

			if (rows == null || !rows.isArray() || rows.isEmpty()) {
				break;
			}
			rows.forEach(out::add);

			int total = envelope.path("list_total_count").asInt(0);
			if (total > 0 && end >= total) {
				break;
			}
		}

		return out;
	}

	private JsonNode get(String service, int start, int end, YearQuarter quarter) {
		try {
			// 인증키는 경로 변수로 넘긴다 — 문자열 연결로 URL 을 만들면 로그·예외 메시지에
			// 그대로 찍힐 수 있다. 예외 메시지에도 URL 을 담지 않는다 (CLAUDE.md §9).
			return restClient.get()
					.uri(baseUrl + "/{key}/json/{service}/{start}/{end}/{quarter}/",
							apiKey, service, start, end, quarter.code())
					.retrieve()
					.body(JsonNode.class);
		} catch (RuntimeException e) {
			throw new IllegalStateException(
					"서울시 상권 자료 조회 실패: " + service + " " + e.getClass().getSimpleName(), e);
		}
	}
}
