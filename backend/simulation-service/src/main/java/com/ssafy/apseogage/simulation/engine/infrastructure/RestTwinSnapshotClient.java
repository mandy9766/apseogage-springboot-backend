package com.ssafy.apseogage.simulation.engine.infrastructure;

import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/**
 * FIN-I01 — {@code GET /internal/twins/{businessId}/versions/{twinVersion}} 호출.
 *
 * <p>compose private-network 안의 호출이다 (규약 §13.2). 사용자 문맥은 헤더로 넘긴다 —
 * 도메인 서비스는 필수 헤더가 없으면 401 로 거절한다 (fail-closed, OQ-013).
 *
 * <p>{@link #fetchProjectionInputs}가 응답 하나를 <b>일별 30일·월별 기준월 포함 12개월</b> 두 축의
 * Engine 입력({@link com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput}·
 * {@link com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput})으로 정규화한다
 * (BE-023, 1 SimulationRun = 1 Twin Snapshot). FIN-I01 은 원문 거래를 담지 않고 집계만 주므로
 * (NFR-032) 여기서 <b>반복 흐름을 기간 안의 날짜로 펼친다</b> — 두 축의 상한·규칙이 다르다.
 * 자세한 규칙은 {@link #toDailyLedgerInput}·{@link #toMonthlyProjectionInput} 참조.
 *
 * <p>Money 는 원 단위 정수다. 응답에 소수가 오면 계약 위반이라 그대로 실패시킨다.
 */
@Component
public class RestTwinSnapshotClient implements TwinSnapshotPort {

	private static final Logger log = LoggerFactory.getLogger(RestTwinSnapshotClient.class);

	/** FIN-I01 계약이 정한 타임아웃. Snapshot 하나 읽는 데 이보다 오래 걸리면 Financial 이 아픈 것이다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(3);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	/** Parse original bytes: converting a previously decoded Double cannot restore frozen decimal identity. */
	private static final ObjectReader BASELINE_READER = new ObjectMapper()
			.readerFor(new TypeReference<Map<String, Object>>() {})
			.with(DeserializationFeature.USE_LONG_FOR_INTS)
			.with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

	/**
	 * OQ-040 결정 전 방침 — {@code minimumReserve} 가 0원이면 결과가 "설정하지 않음"과 "정말 0원"을
	 * 구분하지 못한다는 사실을 알린다 (Spec 2026-09-11-simulation-input-integrity §핵심 설계 2).
	 */
	private static final String RESERVE_NOT_SET_NOTICE = "최소 유지 잔액이 설정되지 않아 위반 판정을 하지 못했습니다";

	private final RestClient restClient;
	private final String serviceToken;

	public RestTwinSnapshotClient(String financialBaseUrl) {
		this(financialBaseUrl, "");
	}

	@org.springframework.beans.factory.annotation.Autowired
	public RestTwinSnapshotClient(
			@Value("${apseogage.financial.base-url}") String financialBaseUrl,
			@Value("${apseogage.automatic-reevaluation.service-token:}") String serviceToken) {
		this.serviceToken = serviceToken;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(TIMEOUT);
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder()
				.baseUrl(financialBaseUrl)
				.requestFactory(factory)
				.build();
	}

	@Override
	public ProjectionInputs fetchProjectionInputs(
			long businessId, long storeId, long twinVersion, Money minimumReserve, String requestId,
			Long requestedByUserId) {
		if (requestedByUserId == null || requestedByUserId <= 0) {
			throw new IllegalArgumentException("FIN-I01 requires an authenticated requesting user");
		}
		Map<String, Object> body = fetchBody(businessId, storeId, twinVersion, requestId, requestedByUserId);
		return normalize(body, businessId, storeId, twinVersion, minimumReserve);
	}

	@Override
	public ProjectionInputs fetchSystemProjectionInputs(long businessId, long storeId, long twinVersion,
			Money minimumReserve, String requestId) {
		if (serviceToken == null || serviceToken.length() < 32 || serviceToken.isBlank()
				|| businessId <= 0 || storeId <= 0 || twinVersion <= 0
				|| requestId == null || !requestId.matches("[A-Za-z0-9_-]{1,64}")) {
			throw new IllegalArgumentException("System Twin snapshot requires a configured scoped service request");
		}
		return normalize(fetchBody(businessId, storeId, twinVersion, requestId, null, false),
				businessId, storeId, twinVersion, minimumReserve);
	}

	private ProjectionInputs normalize(Map<String, Object> body, long businessId, long storeId,
			long twinVersion, Money minimumReserve) {
		if (body.get("approvedBaseline") != null || body.get("estimatedBaseline") != null) {
			var approved = ApprovedBaselineInputAdapter.adapt(body, businessId, storeId, twinVersion, minimumReserve);
			if (approved.projection().daily() == null) {
				throw new IllegalArgumentException("Approved baseline daily resolution is unavailable for this Job");
			}
			// A normal card/Optimization Job retains its own accepted actor and reserve.
			return approved.projection();
		}
		if (body.get("monthlyBaseline") != null
				&& (MonthlyBaselineInputAdapter.integer(body.get("businessId")) != businessId
				|| MonthlyBaselineInputAdapter.integer(body.get("storeId")) != storeId)) {
			throw new IllegalArgumentException("FIN-I01 snapshot scope does not match the request");
		}

		long twinVersionId;
		long versionNo;
		try {
			twinVersionId = lng(body.get("twinVersionId"));
			versionNo = lng(body.get("versionNo"));
		} catch (TwinUnavailableException malformed) {
			// malformed.getMessage() 를 그대로 옮기지 않는다 — FIN-I01 응답 원문(값)을 담을 수 있다
			// (NFR-006, NFR-032, Spec §핵심 설계 6). 필드 이름만 고정 문구로 남긴다.
			throw new IllegalArgumentException("FIN-I01 응답이 계약과 다르다 (필드: twinVersionId/versionNo)", malformed);
		}
		if (versionNo != twinVersion) {
			// 요청한 버전과 다른 것이 오면 그 결과는 이 Job 의 결과가 아니다.
			throw new TwinUnavailableException(
					"요청한 twinVersion=" + twinVersion + " 인데 versionNo=" + versionNo + " 가 왔다", null);
		}
		LocalDate baseDate;
		try {
			baseDate = OffsetDateTime.parse(str(body, "asOf")).atZoneSameInstant(KST).toLocalDate();
		} catch (TwinUnavailableException | java.time.format.DateTimeParseException malformed) {
			// malformed.getMessage() 를 그대로 옮기지 않는다 (NFR-006, NFR-032, Spec §핵심 설계 6).
			throw new IllegalArgumentException("FIN-I01 응답이 계약과 다르다 (필드: asOf)", malformed);
		}

		com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput daily =
				toDailyLedgerInput(body, storeId, twinVersion, minimumReserve, baseDate);
		if (body.get("monthlyBaseline") != null) {
			var baseline = MonthlyBaselineInputAdapter.adapt(body, storeId, twinVersion, minimumReserve, baseDate);
			return new ProjectionInputs(daily, baseline.monthly(), twinVersionId,
					baseline.revenue(), baseline.operatingExpense(), baseline.provenance());
		}
		com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput monthly =
				toMonthlyProjectionInput(body, storeId, twinVersion, minimumReserve, baseDate);

		return new ProjectionInputs(daily, monthly, twinVersionId);
	}

	/** 두 조회 메서드가 공유하는 HTTP GET — 같은 오류 분류(BR-020, fail-closed)를 그대로 쓴다. */
	public Map<String, Object> fetchBaselineBody(long businessId, long storeId, long twinVersion,
			String requestId, long requestedByUserId) {
		if (businessId <= 0 || storeId <= 0 || twinVersion <= 0 || requestedByUserId <= 0
				|| requestId == null || !requestId.matches("[A-Za-z0-9_.:-]{1,100}")) {
			throw new IllegalArgumentException("FIN-I01 requires a scoped authenticated request");
		}
		return fetchBody(businessId, storeId, twinVersion, requestId, requestedByUserId, true);
	}

	private Map<String, Object> fetchBody(long businessId, long storeId, long twinVersion, String requestId,
			long requestedByUserId) {
		return fetchBody(businessId, storeId, twinVersion, requestId, requestedByUserId, false);
	}

	private Map<String, Object> fetchBody(long businessId, long storeId, long twinVersion, String requestId,
			Long requestedByUserId, boolean frozenBaseline) {
		Map<String, Object> body;
		try {
			RestClient.RequestHeadersSpec<?> request;
			if (requestedByUserId == null) {
				request = restClient.get()
						.uri("/internal/system/twins/{businessId}/stores/{storeId}/versions/{twinVersion}",
								businessId, storeId, twinVersion)
						.header("Authorization", "Bearer " + serviceToken);
			} else {
				request = restClient.get()
						.uri("/internal/twins/{businessId}/versions/{twinVersion}", businessId, twinVersion)
						.header("X-Business-Id", Long.toString(businessId))
						.header("X-User-Id", Long.toString(requestedByUserId))
						.header("X-Store-Id", Long.toString(storeId));
			}
			var response = request
					.header(RequestIdFilter.HEADER, requestId)
					.header("X-Internal-Caller", "simulation-service")
					.retrieve();
			body = frozenBaseline ? readBaselineBody(response.body(byte[].class))
					: response.body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {});
		} catch (HttpClientErrorException e) {
			if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
				// 고정한 버전이 없다. 최신으로 몰래 대체하지 않는다 (BR-020).
				throw new TwinNotFoundException(
						"Twin 버전이 없다: businessId=" + businessId + " twinVersion=" + twinVersion);
			}
			// 409 TWIN_NOT_READY·401 등 — 지금은 못 받지만 상태가 바뀌면 받을 수 있다.
			throw new TwinUnavailableException("Twin 조회 거절 status=" + e.getStatusCode(), e);
		} catch (RestClientException e) {
			// 연결 불가·타임아웃·5xx. 재시도 대상이다.
			// e 자체를 로깅하지 않는다 — RestClientResponseException 은 HTTP 응답 본문을 메시지에
			// 담을 수 있고, FIN-I01 오류 응답에 PII 가 실려 오면 그대로 로그에 남는다
			// (NFR-006, NFR-032, Spec 2026-09-11-simulation-input-integrity §핵심 설계 6).
			log.warn("Twin 조회 실패 businessId={} twinVersion={} requestId={} causeType={}",
					businessId, twinVersion, requestId, e.getClass().getSimpleName());
			throw new TwinUnavailableException("Twin 조회 실패", e);
		}
		if (body == null) {
			throw new TwinUnavailableException("Twin 응답이 비어 있다", null);
		}
		return body;
	}

	private static Map<String, Object> readBaselineBody(byte[] json) {
		if (json == null) return null;
		try {
			return BASELINE_READER.readValue(json);
		} catch (RuntimeException malformed) {
			throw new IllegalArgumentException("FIN-I01 frozen baseline response is malformed");
		}
	}

	/**
	 * FIN-I01 응답을 {@link com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput}으로 정규화한다
	 * (BE-021, Spec 2026-09-10-daily-cashflow-engine §6).
	 *
	 * <p>{@link #toMonthlyProjectionInput}(월별 축)과 <b>다른 규칙</b>을 쓴다:
	 * <ul>
	 *   <li>{@code reconciliationStatus == MATCHED} 인 정산은 <b>버린다</b> — 실제 입금과 이미
	 *       대사돼 계좌 거래로 잔액에 반영돼 있다. 다시 더하면 이중 계산이다 (BR-002, BR-003)
	 *   <li>반복 흐름은 {@code effectiveFrom}~{@code effectiveTo} 안에서만 펼친다
	 *   <li>{@code flowId} 를 {@code eventId} 의 근간으로 쓴다 — 아래 "eventId 규칙" 참조
	 *   <li>펼치는 상한을 {@code baseDate + 29일} 로 줄인다 (기존은 13개월치를 만들어 버렸다)
	 *   <li>{@code confidenceLevel}·{@code limitations}·{@code invalidDayPolicy} 가 없거나
	 *       모르는 값이면 추정하지 않고 거부한다
	 * </ul>
	 *
	 * <p><b>eventId 규칙(Spec §6 개정).</b> Spec 초안은 "{@code flowId} 를 그대로 옮긴다,
	 * 어댑터가 새로 만들지 않는다"였다. 그런데 반복 흐름 하나가 30일 창 안에 <b>두 번</b> 나올 수
	 * 있다 — 예를 들어 {@code dayOfMonth=31}인 흐름이 1월 31일과(clamp 없이) 그 다음 펼침에서
	 * 2월 28일(clamp)로 나오면 같은 {@code flowId}가 서로 다른 날짜에 두 번 나타난다. {@code flowId}를
	 * 그대로 쓰면 {@link com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput}의 eventId
	 * 중복 검사에 걸려 Job이 통째로 거부된다.
	 *
	 * <p>그래서 <b>발생 건마다 유일해야 하는 반복 흐름</b>({@code recurringFlows})은
	 * {@code flowId + ":" + date}로 만든다. {@code date}는 이미 결정론적으로 계산된 값이라
	 * "어댑터가 만든 데이터"가 아니라 "발생 시점을 이름에 반영"한 것이다. 한 번만 나오는
	 * {@code expectedFlows}는 {@code flowId}를 그대로 쓴다 — 계약이 그 값을 이미 발생 건 단위로
	 * 발급한다(FIN-I01 §2 {@code expectedFlows[].flowId}: "Twin 버전 안에서 안정적인 흐름 ID").
	 *
	 * @param minimumReserve 접수 시 고정한 최소 유지 잔액. 출처는 OQ 미결정 — 호출자가 넘긴다
	 * @param baseDate 계산 기준일. 출처는 OQ 미결정 — 호출자가 넘긴다
	 * @throws IllegalArgumentException 응답이 계약을 어김 — 재시도해도 같은 결과다
	 */
	public static com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput toDailyLedgerInput(
			Map<String, Object> body, long storeId, long twinVersion, Money minimumReserve, LocalDate baseDate) {
		try {
			return toDailyLedgerInputOrThrow(body, storeId, twinVersion, minimumReserve, baseDate);
		} catch (TwinUnavailableException | java.time.format.DateTimeParseException | ClassCastException malformed) {
			// str()/lng() 는 "네트워크·타임아웃은 재시도 가능" 문맥(fetchBody)에서도 재사용되므로
			// TwinUnavailableException 을 던진다. DateTimeParseException(날짜 형식 오류)·
			// ClassCastException(타입이 다른 필드, 예: limitations 가 문자열)도 같은 성격이다.
			// 이 메서드는 이미 응답 본문을 받은 뒤라 재시도로 나아지지 않는다 — 필드가 없거나
			// 형식이 틀리면 그건 계약 위반이지 일시 장애가 아니다.
			// malformed.getMessage() 를 그대로 옮기지 않는다 (NFR-006, NFR-032, Spec §핵심 설계 6) —
			// DateTimeParseException 은 파싱에 실패한 원문을, ClassCastException 은 실제 필드값을
			// 메시지에 담을 수 있다. 어느 축인지만 고정 문구로 남긴다.
			throw new IllegalArgumentException("FIN-I01 응답이 계약과 다르다 (일별 축 정규화)", malformed);
		}
	}

	private static com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput toDailyLedgerInputOrThrow(
			Map<String, Object> body, long storeId, long twinVersion, Money minimumReserve, LocalDate baseDate) {

		// 알려진 한계: asOf 는 시각(OffsetDateTime)인데 여기서 날짜로 자른다. recurringFlows 는
		// dayOfMonth 만 주고 시각을 안 준다 — asOf 당일에 발생하는 반복 흐름이 asOf 이전인지
		// 이후인지 이 계약만으로는 구분할 수 없다(예: asOf=09-01T09:00, 월세 dayOfMonth=1 이
		// 이미 그날 아침 빠져나갔는지 그날 이후 나갈 예정인지). 잘못 세면 이중 계산이나 누락이
		// 생길 수 있다. FIN-I01 이 recurringFlows 에 시각을 추가하거나 "이미 반영됨" 플래그를
		// 주기 전까지는 날짜 단위로만 자르고, 그 경계값(같은 날)은 "아직 반영 안 됨"으로 본다 —
		// 원장에 포함해 최소한 누락은 만들지 않는다(이중 계산 쪽으로 치우친 보수적 선택이다).
		LocalDate balanceAsOf = OffsetDateTime.parse(str(body, "asOf")).atZoneSameInstant(KST).toLocalDate();
		String confidenceLevel = (String) body.get("confidenceLevel");
		if (!"HIGH".equals(confidenceLevel) && !"MEDIUM".equals(confidenceLevel) && !"LOW".equals(confidenceLevel)) {
			// FR-TWIN-008 — 모르는 신뢰 수준을 LOW 로 추정하지 않는다. 거부한다.
			throw new IllegalArgumentException("FIN-I01 confidenceLevel 이 없거나 알 수 없다: " + confidenceLevel);
		}
		@SuppressWarnings("unchecked")
		List<String> limitations = (List<String>) body.get("limitations");
		if (limitations == null) {
			throw new IllegalArgumentException("FIN-I01 응답에 limitations 가 없다");
		}
		limitations = withReserveAmbiguity(limitations, minimumReserve);
		// currentCashBalance 는 필수다 — lng() 가 없으면 TwinUnavailableException 을 던지고
		// 바깥 toDailyLedgerInput() 이 IllegalArgumentException 으로 다시 던진다.
		Money openingBalance = Money.of(lng(body.get("currentCashBalance")));

		LocalDate horizonEnd = baseDate.plusDays(29);
		List<CashflowEntry> entries = new ArrayList<>();

		for (Map<String, Object> flow : list(body.get("recurringFlows"))) {
			String policy = (String) flow.get("invalidDayPolicy");
			if (!"LAST_CALENDAR_DAY".equals(policy)) {
				// null 도 거부한다 — MVP 는 이 값만 정의됐다. 모르는 규칙을 추측하지 않는다.
				throw new IllegalArgumentException("지원하지 않는 invalidDayPolicy: " + policy);
			}
			Object effectiveFromRaw = flow.get("effectiveFrom");
			if (effectiveFromRaw == null) {
				throw new IllegalArgumentException("recurringFlow 에 effectiveFrom 이 없다: " + flow.get("flowId"));
			}
			LocalDate effectiveFrom = LocalDate.parse((String) effectiveFromRaw);
			Object effectiveToRaw = flow.get("effectiveTo");
			LocalDate effectiveTo = effectiveToRaw == null ? null : LocalDate.parse((String) effectiveToRaw);

			Money amount = signed(flow);
			int dayOfMonth = (int) lng(flow.get("dayOfMonth"));
			String flowId = (String) flow.get("flowId");
			YearMonth ym = YearMonth.from(baseDate.isAfter(effectiveFrom) ? baseDate : effectiveFrom);
			while (!ym.atDay(1).isAfter(horizonEnd)) {
				LocalDate date = ym.atDay(Math.min(dayOfMonth, ym.lengthOfMonth()));
				boolean inHorizon = !date.isBefore(baseDate) && !date.isAfter(horizonEnd);
				boolean inEffect = !date.isBefore(effectiveFrom) && (effectiveTo == null || !date.isAfter(effectiveTo));
				if (inHorizon && inEffect) {
					// eventId 규칙은 클래스 상단 javadoc "eventId 규칙" 참조 — 발생일을 붙여
					// 같은 flowId 가 30일 창 안에 두 번 나와도 유일성이 유지되게 한다.
					entries.add(new CashflowEntry(date, amount, CashflowEntry.Origin.PLANNED,
							flowId == null ? null : flowId + ":" + date, (String) flow.get("category"), null));
				}
				ym = ym.plusMonths(1);
			}
		}
		for (Map<String, Object> flow : list(body.get("expectedFlows"))) {
			if ("MATCHED".equals(flow.get("reconciliationStatus"))) {
				// 실제 입금과 이미 대사됐다 — 계좌 거래로 잔액에 이미 반영돼 있다 (BR-002, BR-003).
				continue;
			}
			if (!"UNMATCHED".equals(flow.get("reconciliationStatus"))) {
				throw new IllegalArgumentException("FIN-I01 expected flow reconciliation is not ready");
			}
			LocalDate date = OffsetDateTime.parse(str(flow, "expectedAt")).atZoneSameInstant(KST).toLocalDate();
			if (date.isAfter(horizonEnd)) {
				continue;
			}
			entries.add(new CashflowEntry(date, signed(flow), CashflowEntry.Origin.EXPECTED,
					(String) flow.get("flowId"), (String) flow.get("sourceType"), null));
		}

		return new com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput(
				storeId,
				twinVersion,
				baseDate,
				balanceAsOf,
				openingBalance,
				minimumReserve,
				confidenceLevel,
				limitations,
				entries);
	}

	/**
	 * FIN-I01 응답을 {@link com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput}으로
	 * 정규화한다 (BE-022, Spec 2026-09-10-monthly-projection-engine §8).
	 *
	 * <p>동결 {@code monthlyBaseline}이 있으면 정확히 12개월의 현금 준비 상태와 정합성을 검증해
	 * 잔여 현금만 월말 집계로 전달한다. 반복·예정 흐름은 다시 더하지 않는다.
	 * 아래의 레거시 규칙은 새 배열이 없을 때만 적용되며 여전히 12개월 준비 검사에서 거절된다:
	 * <ul>
	 *   <li>{@code recurringFlows}는 {@code baseMonth+11} 말일까지 펼친다 — 일별 축의
	 *       {@code baseDate + 29일} 상한과 별개의 값이다. 반복비는 규칙 기반이라 기계적으로
	 *       12개월 펼칠 수 있다
	 *   <li>{@code monthToDate}가 응답에 없으면 0원으로 채우지 않고 거부한다 (OQ-031)
	 *   <li>{@code coverageThrough}는 <b>정직하게</b> {@code baseDate + 29일}로 선언한다.
	 *       FIN-I01이 아직 12개월 전망({@code monthlyBaseline})을 주지 않아, recurringFlows를
	 *       기계적으로 12개월 펼쳐도 실제로 "완전하다"고 보장되는 범위는 확정 예정 흐름
	 *       (expectedFlows)이 미치는 근거뿐이고 그건 일별 축과 같은 한계다. 이 값을
	 *       {@code baseMonth+11} 말일로 낙관적으로 적어
	 *       {@link com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput}의
	 *       {@code coverageThrough} 검사를 통과시키지 않는다 — 그 결과 프로덕션 경로는
	 *       현재 이 검사에서 거부되고, 그 거부 자체가 OQ-031이 미결이라는 사실의 증거로 남는다
	 *   <li>{@code monthlyGoals}는 {@code null}이다 — 월별 보유 목표 산정은 BE-024 소유다
	 * </ul>
	 *
	 * @param minimumReserve 접수 시 고정한 최소 유지 잔액. 출처는 OQ 미결정 — 호출자가 넘긴다
	 * @param baseDate 계산 기준일. 출처는 OQ 미결정 — 호출자가 넘긴다
	 * @throws IllegalArgumentException 응답이 계약을 어기거나(형식 오류), 12개월 전망 입력이
	 *     없어 {@code coverageThrough} 검사에 걸림(OQ-031) — 둘 다 재시도해도 같은 결과다
	 */
	public static com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput toMonthlyProjectionInput(
			Map<String, Object> body, long storeId, long twinVersion, Money minimumReserve, LocalDate baseDate) {
		if (body.get("monthlyBaseline") != null) {
			return MonthlyBaselineInputAdapter.adapt(body, storeId, twinVersion, minimumReserve, baseDate).monthly();
		}
		try {
			return toMonthlyProjectionInputOrThrow(body, storeId, twinVersion, minimumReserve, baseDate);
		} catch (TwinUnavailableException | java.time.format.DateTimeParseException | ClassCastException malformed) {
			// malformed.getMessage() 를 그대로 옮기지 않는다 (NFR-006, NFR-032, Spec §핵심 설계 6).
			throw new IllegalArgumentException("FIN-I01 응답이 계약과 다르다 (월별 축 정규화)", malformed);
		}
	}

	private static com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput
			toMonthlyProjectionInputOrThrow(
			Map<String, Object> body, long storeId, long twinVersion, Money minimumReserve, LocalDate baseDate) {

		LocalDate balanceAsOf = OffsetDateTime.parse(str(body, "asOf")).atZoneSameInstant(KST).toLocalDate();
		String confidenceLevel = (String) body.get("confidenceLevel");
		if (!"HIGH".equals(confidenceLevel) && !"MEDIUM".equals(confidenceLevel) && !"LOW".equals(confidenceLevel)) {
			throw new IllegalArgumentException("FIN-I01 confidenceLevel 이 없거나 알 수 없다: " + confidenceLevel);
		}
		@SuppressWarnings("unchecked")
		List<String> limitations = (List<String>) body.get("limitations");
		if (limitations == null) {
			throw new IllegalArgumentException("FIN-I01 응답에 limitations 가 없다");
		}
		limitations = withReserveAmbiguity(limitations, minimumReserve);
		Money openingBalance = Money.of(lng(body.get("currentCashBalance")));

		Object monthToDateRaw = body.get("monthToDate");
		if (!(monthToDateRaw instanceof Map)) {
			// OQ-031 미결 — Financial 이 아직 이 필드를 주지 않는다. 0원으로 채우지 않고 거부한다.
			throw new IllegalArgumentException("FIN-I01 응답에 monthToDate 가 없다 (OQ-031 미결)");
		}
		@SuppressWarnings("unchecked")
		Map<String, Object> monthToDate = (Map<String, Object>) monthToDateRaw;
		Money monthStartBalance = Money.of(lng(monthToDate.get("monthStartBalance")));
		Money actualCashIn = Money.of(lng(monthToDate.get("actualCashIn")));
		Money actualCashOut = Money.of(lng(monthToDate.get("actualCashOut")));

		List<CashflowEntry> entries = monthlyEntries(body, baseDate);

		// 레거시 FIN-I01 에 monthlyBaseline 이 없다 — recurringFlows 는 기계적으로 12개월
		// 펼치지만, 실제 "완전하다"고 보장되는 범위는 확정 예정 흐름(expectedFlows)과 같은
		// 일별 축 한계(baseDate + 29일)뿐이다. 낙관적으로 12개월을 선언하지 않는다 (OQ-031).
		LocalDate coverageThrough = baseDate.plusDays(29);

		return new com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput(
				storeId, twinVersion, baseDate, balanceAsOf, openingBalance,
				monthStartBalance, actualCashIn, actualCashOut,
				minimumReserve, null, coverageThrough, confidenceLevel, limitations, entries);
	}

	/**
	 * {@code recurringFlows}·{@code expectedFlows}를 {@code baseMonth+11} 말일까지 펼친다.
	 *
	 * <p>{@link #toMonthlyProjectionInputOrThrow}에서 분리한 이유는 테스트다 — 바깥 메서드는
	 * {@code coverageThrough} 검사(OQ-031)가 현재 FIN-I01 계약에서 항상 실패하므로, 이 전개
	 * 규칙만 따로 검증할 방법이 필요하다. package-private 이라 같은 패키지의 정규화 테스트가
	 * 직접 부른다.
	 *
	 * <p><b>하한은 {@code baseDate}가 아니라 기준월 1일이다 (리뷰 M-1).</b> 월별 첫 칸은
	 * {@code runMonthly}에서 기준월 1일부터 시작하는데, {@code baseDate}가 월중이면
	 * {@code [기준월 1일, baseDate)} 구간의 반복비가 하한을 {@code baseDate}로 잡을 경우
	 * 빠질 수 있다. 다만 그 구간 중 {@code asOf} 이전은 계약상 {@code monthToDate}가 이미
	 * 담당하므로(FIN-I01 §2), 실제로 이 하한이 새로 살려내는 것은 {@code (asOf, baseDate)}
	 * 구간뿐이다. 일별 축({@link #toDailyLedgerInput})은 하한이 정확히 {@code baseDate}인
	 * 것이 맞다 — 그쪽은 첫 칸이 {@code baseDate} 자체이기 때문이다.
	 *
	 * <p><b>{@code asOf} 경계는 여기서 시각으로 판정한다 (OQ-034, 리뷰 HIGH-1).</b> FIN-I01의
	 * {@code asOf}와 {@code expectedFlows[].expectedAt}은 계약상 <b>datetime</b>이고, 계약이
	 * "첫 버킷은 <b>이 시각 이후</b> 흐름부터 합산한다"고 못박는다(§2). 실제 응답 예시의
	 * {@code asOf}도 {@code 09:00}·{@code 10:00} 같은 <b>일 중간</b> 값이라 "하루의 끝"으로
	 * 볼 수 없다. 그래서 이 메서드가 <b>instant 끼리 비교</b>해 경계를 가른다:
	 * <ul>
	 *   <li>{@code expectedFlows} — {@code expectedAt <= asOf}면 버린다. 같은 날이어도
	 *       {@code asOf} 이후면 남긴다. 원 단위로 정확하다(중복도 누락도 없다)
	 *   <li>{@code recurringFlows} — {@code dayOfMonth}만 있고 <b>시각이 없다.</b> 발생일이
	 *       {@code asOf} 당일이면 이미 반영됐는지 가릴 방법이 계약에 없어 <b>버린다</b> —
	 *       {@code monthToDate}가 {@code [기준월 1일, asOf]}를 담당한다는 계약(§2)에 맞춘
	 *       선택이며, 그 결과 그 날 늦게 잡힌 반복비를 놓칠 수 있다. 이 잔여 모호성이
	 *       OQ-034의 남은 범위다
	 * </ul>
	 * 엔진({@code runMonthly})은 이 판정을 다시 하지 않는다 — 시각을 갖고 있지 않기 때문이다.
	 */
	static List<CashflowEntry> monthlyEntries(Map<String, Object> body, LocalDate baseDate) {
		OffsetDateTime asOf = OffsetDateTime.parse(str(body, "asOf"));
		LocalDate asOfDate = asOf.atZoneSameInstant(KST).toLocalDate();
		LocalDate lowerBound = YearMonth.from(baseDate).atDay(1);
		LocalDate horizonEnd = YearMonth.from(baseDate).plusMonths(11).atEndOfMonth();
		List<CashflowEntry> entries = new ArrayList<>();

		for (Map<String, Object> flow : list(body.get("recurringFlows"))) {
			String policy = (String) flow.get("invalidDayPolicy");
			if (!"LAST_CALENDAR_DAY".equals(policy)) {
				throw new IllegalArgumentException("지원하지 않는 invalidDayPolicy: " + policy);
			}
			Object effectiveFromRaw = flow.get("effectiveFrom");
			if (effectiveFromRaw == null) {
				throw new IllegalArgumentException("recurringFlow 에 effectiveFrom 이 없다: " + flow.get("flowId"));
			}
			LocalDate effectiveFrom = LocalDate.parse((String) effectiveFromRaw);
			Object effectiveToRaw = flow.get("effectiveTo");
			LocalDate effectiveTo = effectiveToRaw == null ? null : LocalDate.parse((String) effectiveToRaw);

			Money amount = signed(flow);
			int dayOfMonth = (int) lng(flow.get("dayOfMonth"));
			String flowId = (String) flow.get("flowId");
			YearMonth ym = YearMonth.from(lowerBound.isAfter(effectiveFrom) ? lowerBound : effectiveFrom);
			while (!ym.atDay(1).isAfter(horizonEnd)) {
				LocalDate date = ym.atDay(Math.min(dayOfMonth, ym.lengthOfMonth()));
				boolean inHorizon = !date.isBefore(lowerBound) && !date.isAfter(horizonEnd);
				boolean inEffect = !date.isBefore(effectiveFrom) && (effectiveTo == null || !date.isAfter(effectiveTo));
				// 시각이 없는 반복비는 asOf 당일까지 monthToDate 가 담당한 것으로 본다 (OQ-034).
				boolean afterAsOf = date.isAfter(asOfDate);
				if (inHorizon && inEffect && afterAsOf) {
					entries.add(new CashflowEntry(date, amount, CashflowEntry.Origin.PLANNED,
							flowId == null ? null : flowId + ":" + date, (String) flow.get("category"), null));
				}
				ym = ym.plusMonths(1);
			}
		}
		for (Map<String, Object> flow : list(body.get("expectedFlows"))) {
			if ("MATCHED".equals(flow.get("reconciliationStatus"))) {
				// 실제 입금과 이미 대사됐다 — 계좌 거래로 잔액에 이미 반영돼 있다 (BR-002, BR-003).
				continue;
			}
			OffsetDateTime expectedAt = OffsetDateTime.parse(str(flow, "expectedAt"));
			// 시각끼리 비교한다 — 같은 날이어도 asOf 이후면 아직 실제 누적에 없다 (FIN-I01 §2).
			if (!expectedAt.isAfter(asOf)) {
				continue;
			}
			LocalDate date = expectedAt.atZoneSameInstant(KST).toLocalDate();
			if (date.isAfter(horizonEnd)) {
				continue;
			}
			entries.add(new CashflowEntry(date, signed(flow), CashflowEntry.Origin.EXPECTED,
					(String) flow.get("flowId"), (String) flow.get("sourceType"), null));
		}
		return entries;
	}

	/**
	 * OQ-040 결정 전 방침 (Spec 2026-09-11-simulation-input-integrity §핵심 설계 2) —
	 * {@code minimumReserve} 가 0원이면 "설정하지 않음"인지 "정말 0원"인지 결과가 구분하지 못한다는
	 * 사실을 {@code limitations} 에 남긴다. FIN-I01 이 준 항목은 지우지 않고 뒤에 덧붙인다.
	 * {@code minimumReserve} 값 자체는 바꾸지 않는다. 0원보다 크면 아무것도 더하지 않는다 — 문구를
	 * 항상 싣지 않는다(§예외상황 2, 소음 방지).
	 *
	 * <p>package-private static 이다 — 두 축({@link #toDailyLedgerInputOrThrow}·
	 * {@link #toMonthlyProjectionInputOrThrow})이 같은 규칙을 쓰고, 월별 축은 현재 FIN-I01
	 * 계약에서 {@code coverageThrough} 검사(OQ-031)에 항상 걸려 전체 파이프라인으로는 결과 객체를
	 * 얻을 수 없어 테스트가 이 메서드를 직접 불러 검증한다.
	 */
	static List<String> withReserveAmbiguity(List<String> limitations, Money minimumReserve) {
		if (!Money.ZERO.equals(minimumReserve)) {
			return limitations;
		}
		List<String> withNotice = new ArrayList<>(limitations);
		withNotice.add(RESERVE_NOT_SET_NOTICE);
		return withNotice;
	}

	/** {@code direction} 이 OUT 이면 음수다 — Engine 은 부호로 유입·유출을 가른다. */
	private static Money signed(Map<String, Object> flow) {
		long amount = lng(flow.get("amount"));
		return Money.of("OUT".equals(flow.get("direction")) ? -amount : amount);
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> list(Object v) {
		return v == null ? List.of() : (List<Map<String, Object>>) v;
	}

	private static String str(Map<String, Object> m, String key) {
		Object v = m.get(key);
		if (v == null) {
			throw new TwinUnavailableException("FIN-I01 응답에 " + key + " 가 없다", null);
		}
		return v.toString();
	}

	private static long lng(Object v) {
		if (v instanceof Integer || v instanceof Long) {
			return ((Number) v).longValue();
		}
		if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
			return n.longValue();
		}
		// 값(v) 자체는 금액·ID 원문일 수 있어 예외 메시지·로그에 옮기지 않는다 (NFR-008, NFR-032).
		// 타입만 남긴다 — 재현·디버깅에는 "정수가 아니다"라는 사실과 실제 타입이면 충분하다.
		throw new TwinUnavailableException(
				"FIN-I01 금액·ID 는 정수여야 한다: type=" + (v == null ? "null" : v.getClass().getSimpleName()), null);
	}
}
