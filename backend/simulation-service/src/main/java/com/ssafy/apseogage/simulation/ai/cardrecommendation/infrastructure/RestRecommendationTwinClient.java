package com.ssafy.apseogage.simulation.ai.cardrecommendation.infrastructure;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * {@code CARD-10} 동기 요청의 {@code FIN-I01} 소비자.
 *
 * <p><b>요청당 한 번만 부른다.</b> 버전 확인과 관찰 사실 추출이 같은 응답에서 나온다 —
 * 나눠 부르면 두 응답 사이에 Twin 이 갱신돼 {@code context} 시점과 추천 근거가 어긋난다.
 *
 * <p><b>범위는 Gateway 가 검증한 값을 그대로 전달하고 응답과 대조한다.</b> 헤더만 보내고
 * 응답 범위를 안 보면, 제공자가 다른 매장을 돌려줘도 그대로 추천 근거가 된다.
 *
 * <p><b>금융 수치는 DTO 에 담지 않는다.</b> {@link Response} 는 범위·버전·시각과 흐름의
 * <b>방향·출처·대사 상태</b>만 선언한다. 금액·분류명·계좌를 선언하지 않으면 실수로
 * 프롬프트에 실을 경로가 없다 (Spec 설계 1·2).
 *
 * <p><b>제공자 구현과 계약 문서의 기존 차이.</b> {@code FIN-I01} 문서는 범위 ID 를 공개
 * 문자열로 적지만 실제 {@code TwinSnapshotController}·{@code TwinSnapshotResponse} 는 내부
 * 숫자를 쓴다. 여기서는 제공자와 기존 {@code RestTwinSnapshotClient} 에 맞춰 내부 ID 로
 * 대조하고 공개 응답에는 내보내지 않는다. 제공자 계약 정리는 이 작업 범위가 아니다.
 *
 * <p>읽기 상한이 3초인 이유 — 이 호출 뒤에 AI 가 20초까지 걸릴 수 있고, Gateway 전체 예산이
 * 30초다. 여기서 오래 기다리면 AI 판정이 도착하기 전에 위에서 끊긴다.
 */
@Component
@ConditionalOnExpression("!'${apseogage.financial.base-url:}'.isBlank()")
public class RestRecommendationTwinClient implements TwinBasisPort {

	private static final String IN = "IN";
	private static final String OUT = "OUT";

	/** 미대사 유입의 출처. 이 둘만 정산 흐름의 근거로 본다. */
	private static final String UNMATCHED = "UNMATCHED";
	private static final List<String> SETTLEMENT_SOURCES = List.of("SETTLEMENT_FILE", "POS");

	private final RestClient client;

	public RestRecommendationTwinClient(@Value("${apseogage.financial.base-url}") String baseUrl) {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(1));
		factory.setReadTimeout(Duration.ofSeconds(3));
		this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	@Override
	public Optional<Snapshot> fetch(Scope scope, int twinVersion) {
		// 범위가 비면 부르지 않는다. 추측해서 넘기면 남의 매장 Twin 을 읽는다 — fail-closed.
		if (scope == null || scope.userId() <= 0 || scope.businessId() <= 0 || scope.storeId() <= 0) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}

		try {
			return client.get()
				.uri("/internal/twins/{businessId}/versions/{version}", scope.businessId(), twinVersion)
				.header("X-User-Id", Long.toString(scope.userId()))
				.header("X-Business-Id", Long.toString(scope.businessId()))
				.header("X-Store-Id", Long.toString(scope.storeId()))
				.header("X-Internal-Caller", "simulation-service")
				.header(RequestIdFilter.HEADER, requestId())
				.exchange((request, response) ->
					interpret(response.getStatusCode().value(),
						() -> response.bodyTo(Response.class), scope, twinVersion));
		} catch (RestClientException | IllegalArgumentException e) {
			// 상류 본문·예외 메시지는 오류 응답이나 로그로 옮기지 않는다 (NFR-034).
			throw unavailable();
		}
	}

	private static String requestId() {
		return Optional.ofNullable(MDC.get(RequestIdFilter.MDC_KEY)).orElse("");
	}

	/**
	 * 상류 응답을 판정한다.
	 *
	 * <ul>
	 *   <li>{@code 404} · 다른 범위 → 비어 있음. 없는 버전과 남의 범위를 구분해 알려주지 않는다
	 *   <li>{@code 409} → 근거 시점 없는 결과. Twin 은 있지만 아직 쓸 수 없다
	 *   <li>그 밖의 비정상 · 형식 위반 → {@code 503}. 없는 값을 지어내지 않는다
	 * </ul>
	 */
	private static Optional<Snapshot> interpret(
			int status, java.util.function.Supplier<Response> body, Scope scope, int twinVersion) {

		if (status == 404) {
			return Optional.empty();
		}
		if (status == 409) {
			return Optional.of(new Snapshot(null, List.of()));
		}
		if (status != 200) {
			throw unavailable();
		}

		Response snapshot = body.get();
		if (!complete(snapshot)) {
			throw unavailable();
		}
		if (snapshot.businessId() != scope.businessId() || snapshot.storeId() != scope.storeId()) {
			// 제공자가 다른 범위를 돌려줬다. 그대로 쓰면 남의 매장이 추천 근거가 된다.
			return Optional.empty();
		}
		if (snapshot.versionNo() != twinVersion) {
			// 요청한 버전이 아니면 context 가 가리킬 시점이 없다.
			throw unavailable();
		}

		return Optional.of(new Snapshot(
			new RecommendationBasis(twinVersion, snapshot.asOf()), factsOf(snapshot)));
	}

	/** 판정에 필요한 필드가 모두 있는가. 하나라도 없으면 추측하지 않는다. */
	private static boolean complete(Response snapshot) {
		return snapshot != null
			&& snapshot.versionNo() != null
			&& snapshot.asOf() != null
			&& snapshot.businessId() != null
			&& snapshot.storeId() != null
			&& snapshot.recurringFlows() != null
			&& snapshot.expectedFlows() != null;
	}

	/**
	 * 숫자 없는 관찰 라벨.
	 *
	 * <p>세 가지뿐이다 — 반복 유입·반복 유출·정산 흐름. 라벨마다 출처 키가 하나씩 생기므로
	 * ({@code RecommendationSourceKeys}) 여기서 늘리면 AI 가 고를 수 있는 근거도 늘어난다.
	 *
	 * <p>모르는 방향이 오면 던진다. 조용히 건너뛰면 "반복 지출이 없는 가게" 와 "방향을 읽지
	 * 못한 가게" 가 같아 보인다.
	 */
	private static List<String> factsOf(Response snapshot) {
		List<String> facts = new ArrayList<>();

		for (Flow flow : snapshot.recurringFlows()) {
			if (flow == null || !(IN.equals(flow.direction()) || OUT.equals(flow.direction()))) {
				throw unavailable();
			}
			add(facts, IN.equals(flow.direction()) ? "HAS_RECURRING_INFLOW" : "HAS_RECURRING_OUTFLOW");
		}

		for (Flow flow : snapshot.expectedFlows()) {
			if (flow == null) {
				throw unavailable();
			}
			if (isSettlementEvidence(flow)) {
				add(facts, "HAS_SETTLEMENT_FLOW");
			}
		}
		return facts;
	}

	/**
	 * 정산 흐름의 근거인가.
	 *
	 * <p>대사가 끝난 유입은 근거가 아니다 — 이미 들어온 돈이고, 여기서 보려는 것은
	 * <b>정산 흐름이 돌고 있다</b>는 사실이다.
	 */
	private static boolean isSettlementEvidence(Flow flow) {
		return IN.equals(flow.direction())
			&& UNMATCHED.equals(flow.reconciliationStatus())
			&& SETTLEMENT_SOURCES.contains(flow.sourceType());
	}

	private static void add(List<String> facts, String fact) {
		if (!facts.contains(fact)) {
			facts.add(fact);
		}
	}

	private static BusinessException unavailable() {
		return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
	}

	/** 읽는 필드만 선언한다. 금액·분류명·계좌를 두지 않으면 프롬프트로 흘러갈 경로가 없다. */
	private record Response(
		Integer versionNo, Long businessId, Long storeId, Instant asOf,
		List<Flow> recurringFlows, List<Flow> expectedFlows) {
	}

	private record Flow(String direction, String sourceType, String reconciliationStatus) {
	}
}
