package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 내 가게의 최근 알림을 읽는다 — Notification 의 {@code NOTI-I01} (Spec 2026-09-26 C2).
 *
 * <p>"어제 매출 왜 줄었어?" 는 이미 답이 있는 질문이다. Financial 이 탐지하면서 비교 기준과
 * 현재 값을 고정했고 Notification 이 그것을 알림으로 저장했다. 여기서는 <b>그 기록을 읽기만</b>
 * 한다 — 다시 탐지하지 않는다.
 *
 * <p><b>{@code notification} 스키마를 직접 조회하지 않는다</b> (CLAUDE.md §6). 알림 목록은
 * 수신자(사용자) 단위라 소유 서비스의 규칙(수신 동의·유형 설정)을 통과한 것만 보여야 한다.
 *
 * <p>주소가 비어 있으면 빈을 만들지 않는다. 그러면 {@code ToolRegistry} 가 비어 있음을
 * 드러내 {@code CAPABILITY_NOT_INTEGRATED} 로 안내한다 ({@code StoreFinancialReadTool} 과 같은 규칙).
 */
@Component
@ConditionalOnExpression("!'${apseogage.notification.base-url:}'.isBlank()")
public class AlertReadTool implements ReadOnlyTool {

	/** 공통규약 §13.5 의 내부 호출 상한과 같다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(3);

	/** 목록으로 읽을 최근 알림 수. "최근" 질문에 이보다 많을 필요가 없다. */
	private static final int LIST_SIZE = 5;

	/** 비교 기준을 알기 위해 상세까지 읽는 알림 수. 조회 예산(5초) 안에 끝나야 한다. */
	private static final int DETAIL_LIMIT = 3;

	/**
	 * 탐지기의 비교 기준 코드 → 사장님 말.
	 *
	 * <p><b>일수를 숫자로 쓰지 않는다.</b> "직전 28일" 이 라벨에 있으면 모델이 문장에 옮기고,
	 * {@code 28일} 은 확정 수치에 없는 일수라 답변 전체가 폐기된다.
	 */
	private static final Map<String, String> BASELINES = Map.of(
			"RECENT_4W_SAME_WEEKDAY", "최근 4주 같은 요일 평균",
			"PREVIOUS_28D_CATEGORY", "같은 분류의 최근 4주 지출 중앙값",
			"PREVIOUS_CONFIRMED_VERSION", "같은 반복 항목의 이전 확정 금액",
			"SETTLEMENT_DUE_DATE", "정산 예정일",
			"SETTLEMENT_RECONCILIATION", "정산 예정액",
			"PREVIOUS_COMPLETE_MONTH", "직전 완료 월",
			"PREMONTH_FROZEN_BASELINE", "월 시작 전에 저장된 기본 예상");

	/** 계획 위험 알림은 탐지기가 없다. 비교 대상은 직전 계산 결과다. */
	private static final String RISK_BASELINE = "이전 계획 결과";

	private final RestClient restClient;
	private final String baseUrl;

	public AlertReadTool(@Value("${apseogage.notification.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;
		org.springframework.http.client.SimpleClientHttpRequestFactory factory =
				new org.springframework.http.client.SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(1));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public ToolCode code() {
		return ToolCode.ALERT_READ;
	}

	/**
	 * 최근 알림을 읽는다.
	 *
	 * @return 알림이 없으면 <b>빈 Map</b> — 게이트가 {@code NO_DATA_AVAILABLE} 로 바꾼다
	 */
	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		AlertList list = get(context, "/internal/alerts?size=" + LIST_SIZE + "&sort=createdAt,desc",
				AlertList.class);
		if (list == null || list.content() == null || list.content().isEmpty()) {
			return Map.of();
		}

		List<Map<String, Object>> alerts = new ArrayList<>();
		for (int i = 0; i < list.content().size(); i++) {
			Alert alert = list.content().get(i);
			alerts.add(alert(alert, i < DETAIL_LIMIT ? baseline(context, alert) : null));
		}
		return Map.of("alerts", List.copyOf(alerts));
	}

	/**
	 * Safe Context 로 옮긴다. <b>본문(body)·원인 이벤트 ID 는 담지 않는다</b> — 본문은
	 * 검증할 수 없는 자유 문장이고 ID 는 답변에 쓸 곳이 없다 (NFR-034).
	 */
	private static Map<String, Object> alert(Alert alert, String baseline) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("type", alert.type());
		row.put("severity", alert.severity());
		row.put("title", alert.title());
		row.put("createdAt", alert.createdAt());
		if (alert.previousValue() != null && alert.previousValue().amount() != null) {
			row.put("previousValue", Map.of("amount", alert.previousValue().amount()));
		}
		if (alert.currentValue() != null && alert.currentValue().amount() != null) {
			row.put("currentValue", Map.of("amount", alert.currentValue().amount()));
		}
		// 계산 불가(기준 0)면 계약이 필드를 생략한다. 0 으로 채우지 않는다.
		if (alert.changeRate() != null) {
			row.put("changeRate", alert.changeRate());
		}
		if (baseline != null) {
			row.put("baseline", baseline);
		}
		return row;
	}

	/** 상세의 {@code detector.baselineWindow} 로 비교 기준을 고른다. 모르면 {@code null}. */
	private String baseline(AiRequestContext context, Alert alert) {
		if ("SCENARIO_RISK_CHANGED".equals(alert.type())) {
			return RISK_BASELINE;
		}
		if (alert.alertId() == null || !alert.alertId().matches("alt_[0-9A-Za-z]{26}")) {
			return null;
		}
		Detail detail;
		try {
			detail = get(context, "/internal/alerts/" + alert.alertId(), Detail.class);
		} catch (IllegalStateException e) {
			// 비교 기준 설명이 없어도 알림의 수치는 쓸 수 있다. 목록까지 버리지 않는다.
			return null;
		}
		Object window = detail == null || detail.detector() == null
				? null : detail.detector().get("baselineWindow");
		return window == null ? null : BASELINES.get(String.valueOf(window));
	}

	private <T> T get(AiRequestContext context, String path, Class<T> type) {
		try {
			return restClient.get()
					.uri(baseUrl + path)
					.header("X-User-Id", String.valueOf(context.userId()))
					.header("X-Business-Id", String.valueOf(context.businessId()))
					.header(RequestIdFilter.HEADER, requestId())
					.header("X-Internal-Caller", "simulation")
					.exchange((request, response) -> {
						HttpStatusCode status = response.getStatusCode();
						if (status.value() == 404) {
							return null;
						}
						if (!status.is2xxSuccessful()) {
							throw new IllegalStateException("알림 조회 실패: HTTP " + status.value());
						}
						return response.bodyTo(type);
					});
		} catch (IllegalStateException e) {
			throw e;
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 — 금액이 로그로 흘러간다.
			throw new IllegalStateException("알림 조회 실패: " + e.getClass().getSimpleName(), e);
		}
	}

	/** Notification 은 UUID 형식의 요청 ID 만 받는다. 형식이 아니면 새로 만든다. */
	private static String requestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		try {
			if (id != null && UUID.fromString(id).toString().equalsIgnoreCase(id)) {
				return id;
			}
		} catch (IllegalArgumentException ignored) {
			// 아래에서 새로 만든다.
		}
		return UUID.randomUUID().toString();
	}

	/** {@code NOTI-I01} 목록. 필요한 필드만 선언한다 — 나머지는 조용히 버려진다. */
	private record AlertList(List<Alert> content) {
	}

	private record Alert(
			String alertId,
			String type,
			String severity,
			String title,
			Amount previousValue,
			Amount currentValue,
			BigDecimal changeRate,
			OffsetDateTime createdAt) {
	}

	private record Amount(String label, Long amount) {
	}

	private record Detail(Map<String, Object> detector) {
	}
}
