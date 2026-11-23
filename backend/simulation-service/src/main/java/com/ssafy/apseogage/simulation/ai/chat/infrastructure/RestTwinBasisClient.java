package com.ssafy.apseogage.simulation.ai.chat.infrastructure;

import com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * {@code FIN-I04} 소비자.
 *
 * <p>{@code StoreFinancialReadTool}({@code FIN-I02})과 같은 규약을 쓴다 — 3초 타임아웃,
 * 문맥 헤더 5종, {@code exchange()} 로 상태를 먼저 보고 성공일 때만 본문을 읽는다.
 *
 * <p><b>{@code FIN-I02} 와 실패 처리가 다르다.</b> 저쪽은 {@code 409}·타임아웃을 삼켜
 * "그 Tool 만 비가용" 으로 바꾸고 나머지 답변을 계속 만든다. 여기서는 그럴 수 없다 —
 * 기준 버전이 없으면 화면이 질문을 보낼 수 없으므로 <b>부분 성공이 없다</b>.
 * 그래서 실패를 예외로 올리고 호출자가 {@code 409}/{@code 503} 으로 옮긴다.
 *
 * <p><b>{@code @ConditionalOnProperty} 를 쓰지 않는다.</b> 그 조건은 값이 빈 문자열이면
 * "설정됨" 으로 본다 — 미연동 환경에서 빈이 만들어져 매 요청이 연결 실패에 시간을 쓴다.
 */
@Component
@ConditionalOnExpression("!'${apseogage.financial.base-url:}'.isBlank()")
public class RestTwinBasisClient implements TwinBasisPort {

	/** 공통규약 §13.5 의 Simulation → Financial 상한. {@code FIN-I02} 와 같다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(3);

	private final RestClient restClient;
	private final String baseUrl;

	public RestTwinBasisClient(@Value("${apseogage.financial.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;

		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(1));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public Basis fetch(long userId, long businessId, long storeId, Long baseTwinVersionId) {
		Response body;
		try {
			body = restClient.get()
					.uri(uri(storeId, baseTwinVersionId))
					// 범위는 헤더가 정본이다 (OQ-013). 경로의 storeId 는 자원 식별자다.
					.header("X-User-Id", String.valueOf(userId))
					.header("X-Business-Id", String.valueOf(businessId))
					.header("X-Store-Id", String.valueOf(storeId))
					.header(RequestIdFilter.HEADER, currentRequestId())
					.header("X-Internal-Caller", "simulation")
					.exchange((request, response) -> {
						HttpStatusCode status = response.getStatusCode();
						if (status.value() == 409) {
							throw new TwinNotReadyException("확정 Twin 이 없다");
						}
						if (status.value() == 404) {
							// 경로/헤더 불일치이거나 versionId 가 이 매장 것이 아니다.
							// 후자는 정상 경로에서 일어날 수 있다 — 계획이 참조하는 Twin 이
							// 지워졌거나 다른 매장으로 옮겨진 경우다. 그때는 stale 을
							// 판정하지 못할 뿐 조회 자체는 계속한다.
							return null;
						}
						if (!status.is2xxSuccessful()) {
							throw new TwinBasisUnavailableException(
									"Twin 기준 조회 실패: HTTP " + status.value());
						}
						return response.bodyTo(Response.class);
					});
		} catch (TwinNotReadyException | TwinBasisUnavailableException e) {
			throw e;
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 (NFR-034).
			throw new TwinBasisUnavailableException(
					"Twin 기준 조회 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null) {
			// 선택한 계획의 과거 PK 가 없다고 최신 Twin 까지 없는 것은 아니다.
			// 같은 사업장·매장 헤더로 최신 기준만 한 번 확인한다. 범위 불일치나
			// 실제 Twin 부재는 두 번째 조회에서도 실패하므로 격리를 우회하지 않는다.
			if (baseTwinVersionId != null) {
				Basis latest = fetch(userId, businessId, storeId, null);
				return new Basis(latest.twinVersion(), latest.asOf(), null);
			}
			throw new TwinNotReadyException("Twin 기준을 확인할 수 없다");
		}
		if (body.latest() == null) {
			throw new TwinBasisUnavailableException("Twin 기준 응답에 latest 가 없다");
		}

		return new Basis(
				body.latest().twinVersion(),
				body.latest().asOf(),
				body.requested() == null ? null : body.requested().twinVersion());
	}

	private String uri(long storeId, Long baseTwinVersionId) {
		String path = baseUrl + "/internal/stores/" + storeId + "/twin-basis";
		return baseTwinVersionId == null ? path : path + "?versionId=" + baseTwinVersionId;
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/**
	 * {@code FIN-I04} 응답.
	 *
	 * <p>계약이 준 것을 그대로 통과시키지 않고 {@link Basis} 로 옮긴다 — Financial 이
	 * 필드를 늘려도 이 서비스의 도메인이 따라 흔들리지 않는다.
	 */
	private record Response(Version latest, Version requested) {
	}

	private record Version(long twinVersion, OffsetDateTime asOf, OffsetDateTime sourceSyncedAt) {
	}
}
