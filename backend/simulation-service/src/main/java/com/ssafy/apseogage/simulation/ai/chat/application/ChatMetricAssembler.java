package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfAnswers;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Tool 결과를 <b>확정 수치</b>로 옮긴다 (Spec 설계 4).
 *
 * <p><b>이 클래스가 제1원칙의 실행 형태다.</b> 숫자 판정은 Backend 다 — AI Service 에는
 * 이미 확정된 값만 넘어간다. 그리고 교차검증이 성립하는 전제이기도 하다: LLM 이 본
 * 숫자와 나중에 대조하는 숫자가 <b>같은 출처</b>여야 한다.
 *
 * <p><b>모르는 키는 버린다.</b> Tool 이 payload 필드를 늘렸을 때 그것이 검증 없이
 * 프롬프트로 흘러가면 안 된다. 지표를 늘리려면 여기에 매핑을 추가해야 하고, 그건
 * 리뷰를 거친다.
 */
@Component
public class ChatMetricAssembler {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/**
	 * 조립 결과.
	 *
	 * @param limitations <b>Backend 가 판정한</b> 한계. AI 가 만든 문구와 섞지 않고 따로
	 *                    둔다 — 이쪽은 사실이고 저쪽은 생성물이라 신뢰도가 다르다
	 */
	/**
	 * @param sourceIdsByMetric 지표 코드 → 그 지표가 <b>실제로 온</b> 출처 ID
	 *                          ({@code S15P21A308-454}). 파생 지표는 둘을 가리킨다
	 */
	public record Assembled(
			List<SummaryMetric> metrics,
			List<SummaryTimepoint> timepoints,
			List<AnswerSource> sources,
			List<String> limitations,
			Map<String, List<String>> sourceIdsByMetric) {

		public boolean isEmpty() {
			return metrics.isEmpty();
		}
	}

	/**
	 * 외부 상권 근거를 쓴 답변에 항상 붙는 한계.
	 *
	 * <p><b>AI 의 판단에 맡기지 않는다.</b> 원자료가 지역 합계만 주고 점포별 분포를 주지
	 * 않으므로 백분위를 낼 수 없는데, 말하지 않으면 사용자는 평균 비교를 순위로 오해한다.
	 * 분포를 가정해 백분위를 만드는 것은 {@code BR-045} 가 금지한 "연결되지 않은 지표를
	 * 추정해 채우는" 행위다 (Spec §핵심 설계 6).
	 */
	static final String PERCENTILE_UNAVAILABLE =
			"외부 상권 자료는 지역 합계만 제공하고 점포별 분포를 제공하지 않습니다. "
					+ "평균 대비 비교는 가능하지만 상위 몇 퍼센트인지는 알 수 없습니다.";

	/** 평균의 분자(매출)와 분모(점포수)의 기준 분기가 다를 때 (Spec §핵심 설계 4). */
	static final String QUARTER_MISMATCH =
			"상권 평균은 매출과 점포수의 기준 분기가 서로 달라 계산한 값입니다.";

	/** 상권 월평균과 견줄 끝난 달이 없을 때 (Spec 2026-09-26-ai-answer-polish 2). */
	static final String NO_COMPLETE_MONTH =
			"끝난 달의 내 가게 매출 자료가 없어 상권 월평균과 비교할 수 없습니다. "
					+ "아직 끝나지 않은 달의 매출은 한 달 치가 아니라 비교에 쓰지 않습니다.";

	/**
	 * 항목별 금액을 낼 분류 근거가 없을 때 ({@code S15P21A308-447}).
	 *
	 * <p><b>구획을 조용히 지우지 않는다</b> ({@code FR-SIM-022}). 매출·재료비 항목이
	 * 답변에서 빠진 이유가 "그 달에 매출이 없어서" 가 아니라 "거래가 분류되지 않아서"
	 * 라는 것을 사용자가 알아야 다음 행동(분류하기)을 할 수 있다.
	 */
	static final String UNCLASSIFIED_ITEMS =
			"거래가 아직 분류되지 않아 매출·재료비 같은 항목별 금액은 계산할 수 없습니다. "
					+ "현금 유입·유출과 잔액은 분류와 무관하게 정확합니다.";

	/** 이전 분석 기준 계획 결과의 한계 꼬리. 앞에 "이전 분석(M월 D일) 기준 계획 결과" 가 붙는다. */
	static final String EARLIER_PLAN_RESULT = "예요. 최근 자료로 다시 계산하면 달라질 수 있어요.";

	/** 계획 카드를 현재 Twin 으로 저장 없이 다시 계산한 결과의 한계. */
	static final String RECOMPUTED_PLAN_RESULT = "목표 계획의 카드를 최근 분석 기준으로 다시 계산했어요. 저장된 결과는 바뀌지 않아요.";

	/**
	 * 성공한 Tool 결과만 모아 확정 수치를 만든다.
	 *
	 * <p>실패·비가용 결과는 건너뛴다 — 그 사유는 {@code warnings} 로 따로 전달된다.
	 */
	public Assembled assemble(List<ToolResult> results) {
		List<SummaryMetric> metrics = new ArrayList<>();
		List<SummaryTimepoint> timepoints = new ArrayList<>();
		List<AnswerSource> sources = new ArrayList<>();
		List<String> limitations = new ArrayList<>();

		// 지표가 어느 출처에서 왔는지 기록한다. 예전에는 응답이 모든 지표에 모든
		// 출처를 붙여 "현재 현금 잔액 · 내 가게 · 계획 계산 결과" 처럼 틀린 출처가
		// 나갔다 — FR-AI-018 이 요구하는 구분이 되지 않았다 (S15P21A308-454).
		Map<String, List<String>> sourceIdsByMetric = new LinkedHashMap<>();

		// 파생 지표는 Tool 두 개의 결과가 모두 있어야 만들 수 있는데 ToolExecutor 는
		// 각 Tool 을 독립 실행한다. 그래서 여기서 붙잡아 뒀다가 루프 뒤에 합친다.
		Map<String, Object> storePayload = null;
		Map<String, Object> areaPayload = null;

		int sourceSeq = 0;

		for (ToolResult result : results) {
			if (!result.usable() || result.payload().isEmpty()) {
				continue;
			}

			sourceSeq++;
			String sourceId = "src_" + sourceSeq;

			if (result.toolCode() == ToolCode.STORE_FINANCIAL_READ) {
				storePayload = result.payload();
				attribute(sourceIdsByMetric, storeMetrics(result.payload(), timepoints), sourceId, metrics);
				if (itemsUnclassified(result.payload())) {
					limitations.add(UNCLASSIFIED_ITEMS);
				}
				sources.add(AnswerSource.store(sourceId, result.basis().twinVersion()));
			} else if (result.toolCode() == ToolCode.SIMULATION_RESULT_READ) {
				attribute(sourceIdsByMetric, planMetrics(result.payload()), sourceId, metrics);
				timepoints.addAll(planTimepoints(result.payload()));
				String planLabel = "계획 계산 결과";
				if (Boolean.TRUE.equals(result.payload().get("recomputed"))) {
					// 저장 결과가 없어 계획 카드를 지금 Twin 으로 저장 없이 다시 계산했다 (Spec 2026-09-26-chat-accuracy-and-tone 2).
					LocalDate basis = date(result.payload().get("analyzedAt"));
					planLabel = "최근 분석" + (basis == null ? "" : "(" + koreanDay(basis) + ")")
							+ " 기준으로 다시 계산한 계획 결과 (저장 안 함)";
					limitations.add(RECOMPUTED_PLAN_RESULT);
				} else if (Boolean.TRUE.equals(result.payload().get("previousAnalysis"))) {
					// 현재 자료 기준 결과가 없어 이전 분석 결과를 읽었다. 숫자는 그대로 두고 기준 시점을 밝힌다
					// (Spec 2026-09-26-chat-accuracy-and-tone 2, FR-AI-014).
					LocalDate analyzed = date(result.payload().get("analyzedAt"));
					planLabel = "이전 분석" + (analyzed == null ? "" : "(" + koreanDay(analyzed) + ")") + " 기준 계획 결과";
					limitations.add(planLabel + EARLIER_PLAN_RESULT);
				}
				Long resultVersion = number(result.payload().get("scenarioVersion"));
				sources.add(AnswerSource.plan(sourceId, planLabel, text(result.payload().get("resultId")),
						resultVersion != null ? resultVersion : result.basis().scenarioVersion()));
			} else if (result.toolCode() == ToolCode.SCENARIO_READ) {
				// 계획 자체에는 인용할 숫자가 없다. 출처로만 남긴다 —
				// 답변이 "겨울 확장 계획 기준" 이라고 말할 수 있게 한다.
				//
				// 키 이름은 ScenarioReadTool 이 담는 것과 같아야 한다 ("name"·"scenarioId").
				// 한동안 "scenarioName"·"scenarioPublicId" 로 읽어 둘 다 조용히 null 이었고,
				// 라벨이 기본값으로, referenceId 가 null 로 나가 "원본 보기" 가 죽어 있었다.
				sources.add(AnswerSource.scenario(sourceId,
						text(result.payload().get("name")),
						text(result.payload().get("scenarioId")),
						result.basis().scenarioVersion()));
			} else if (result.toolCode() == ToolCode.COMMERCIAL_AREA_READ) {
				AnswerSource.External evidence = evidence(result.payload());
				if (evidence == null) {
					// 증적 없는 외부 수치는 내보내지 않는다. BR-045 는 제공 기관·지역·기간·
					// 갱신 시점의 표시를 조건이 아니라 의무로 둔다 — 숫자만 보여 주면
					// 사용자는 그것이 어느 동네·어느 시점 자료인지 모른 채 자기 가게와 비교한다.
					// 예외를 던지지 않는 이유는 나머지 근거로 만든 답변까지 죽이기 때문이다.
					sourceSeq--;
					continue;
				}
				areaPayload = result.payload();
				attribute(sourceIdsByMetric, commercialAreaMetrics(result.payload()),
						sourceId, metrics);
				sources.add(AnswerSource.commercialArea(
						sourceId, scopeLabel(result.payload()), evidence));
				limitations.add(PERCENTILE_UNAVAILABLE);
				if (Boolean.TRUE.equals(result.payload().get("storeCountQuarterMismatch"))) {
					limitations.add(QUARTER_MISMATCH);
				}
			} else if (AreaInsightAnswers.isInsight(result.toolCode())) {
				// 상권 순위·추세·2호점 (Spec 2026-09-27-chat-agent-and-area-insights). 증적 규칙은 위 상권 조회와 같다.
				AnswerSource.External evidence = evidence(result.payload());
				List<SummaryMetric> produced = AreaInsightAnswers.metrics(result.toolCode(), result.payload());
				if (evidence == null || produced.isEmpty()) {
					sourceSeq--;
					continue;
				}
				sources.add(AnswerSource.commercialArea(sourceId, scopeLabel(result.payload()), evidence));
				String storeSourceId = sourceId;
				if (result.toolCode() == ToolCode.COMMERCIAL_AREA_TREND) {
					// 우리 가게 쪽 값은 FIN-I02 에서 왔다 — 출처를 나눈다 (FR-AI-018).
					sourceSeq++;
					storeSourceId = "src_" + sourceSeq;
					Long twin = number(result.payload().get("twinVersion"));
					sources.add(AnswerSource.store(storeSourceId,
							twin != null ? twin : result.basis().twinVersion()));
				}
				for (SummaryMetric metric : produced) {
					metrics.add(metric);
					sourceIdsByMetric.put(metric.code(),
							List.of(metric.code().startsWith("AREA_TREND_STORE_") ? storeSourceId : sourceId));
				}
				limitations.addAll(AreaInsightAnswers.limitations(result.toolCode(), result.payload()));
			} else if (WhatIfAnswers.isWhatIf(result.toolCode())) {
				// 가정 계산. 규칙은 WhatIfAnswers 에 있다 (Spec 2026-09-26 §E). 계산하지 않은 결과는 수치가 없다.
				WhatIfAnswers.Assembly whatIf = WhatIfAnswers.assemble(result.toolCode(), result.payload(), sourceId);
				if (whatIf == null) {
					sourceSeq--;
					continue;
				}
				attribute(sourceIdsByMetric, whatIf.metrics(), sourceId, metrics);
				timepoints.addAll(whatIf.timepoints());
				sources.add(whatIf.source());
				limitations.addAll(whatIf.limitations());
			} else if (result.toolCode() == ToolCode.ALERT_READ) {
				List<SummaryTimepoint> alertTimes = new ArrayList<>();
				attribute(sourceIdsByMetric, alertMetrics(result.payload(), alertTimes),
						sourceId, metrics);
				if (alertTimes.isEmpty()) {
					// 날짜를 읽을 수 있는 알림이 하나도 없다. 무엇이 언제 일어났는지 말할 수
					// 없는 알림 목록은 근거가 되지 못한다.
					sourceSeq--;
					continue;
				}
				timepoints.addAll(alertTimes);
				sources.add(AnswerSource.alerts(sourceId));
			} else {
				sourceSeq--;
			}
		}

		// 내 가게 x 상권 교차 파생. 두 근거가 모두 성공했을 때만 만든다 (Spec §핵심 설계 3).
		SummaryMetric ratio = compareToArea(storePayload, areaPayload);
		if (ratio != null) {
			metrics.add(ratio);
			// 파생 지표는 두 근거가 모두 있어야 나온다. 둘 다 가리키는 것이 사실이다.
			List<String> both = new ArrayList<>();
			for (AnswerSource source : sources) {
				if (source.type() == SourceType.STORE || source.type() == SourceType.EXTERNAL) {
					both.add(source.sourceId());
				}
			}
			sourceIdsByMetric.put(ratio.code(), List.copyOf(both));
		} else if (storePayload != null && areaPayload != null
				&& number(areaPayload.get("averageMonthlySales")) != null) {
			// 두 근거가 다 있는데 비교하지 못했다 — 끝난 달이 없다. 말하지 않으면 모델이
			// 진행 중인 달 매출을 월평균과 견준다 (Spec 2026-09-26-ai-answer-polish 2).
			limitations.add(NO_COMPLETE_MONTH);
		}

		return new Assembled(List.copyOf(metrics), List.copyOf(timepoints),
				List.copyOf(sources), List.copyOf(limitations),
				Map.copyOf(sourceIdsByMetric));
	}

	// -- 최근 알림 -----------------------------------------------------------

	/**
	 * {@code ALERT_READ} payload → 확정 수치와 시점 (Spec C2).
	 *
	 * <p>알림마다 번호를 붙인다({@code ALERT_1_…}). 같은 코드가 두 알림의 값을 가지면
	 * 교차검증이 어느 알림과 대조해야 하는지 알 수 없다.
	 *
	 * <p>값은 전부 알림이 <b>생성될 때 고정된</b> 탐지 근거다 — Financial 이 판정하고
	 * Notification 이 저장한 것을 옮길 뿐 여기서 다시 계산하지 않는다. 변화율만 비율(소수)을
	 * 백분율로 옮긴다 — 단위 표기이지 새 판정이 아니다.
	 *
	 * <p>비교 기준 설명은 라벨에 싣는다. 모델이 "평소"가 무엇인지 말할 수 있어야
	 * "어제 매출 왜 줄었어?" 에 답이 된다.
	 *
	 * @param timesOut 알림 날짜를 여기에 담는다. 날짜가 없는 알림은 수치도 만들지 않는다
	 */
	private static List<SummaryMetric> alertMetrics(
			Map<String, Object> payload, List<SummaryTimepoint> timesOut) {

		List<SummaryMetric> out = new ArrayList<>();
		int seq = 0;
		for (Map<String, Object> alert : rows(payload.get("alerts"))) {
			LocalDate day = date(alert.get("createdAt"));
			String title = text(alert.get("title"));
			if (day == null || title == null) {
				continue;
			}
			seq++;
			String prefix = "ALERT_" + seq + "_";
			timesOut.add(new SummaryTimepoint(prefix + "CREATED_AT", title + " — 알림 날짜", day));

			String baseline = text(alert.get("baseline"));
			Long before = amount(alert.get("previousValue"));
			if (before != null) {
				out.add(SummaryMetric.money(prefix + "PREVIOUS_VALUE",
						title + " — 비교 기준" + (baseline == null ? "" : "(" + baseline + ")"),
						before, day, day));
			}
			Long after = amount(alert.get("currentValue"));
			if (after != null) {
				out.add(SummaryMetric.money(prefix + "CURRENT_VALUE", title + " — 현재 값",
						after, day, day));
			}
			java.math.BigDecimal rate = decimal(alert.get("changeRate"));
			if (rate != null && rate.signum() != 0) {
				// 크기만 값에 두고 방향은 라벨에 둔다. 사람은 "32% 줄었다" 라고 말하는데
				// 추출기는 그것을 +32 로 읽는다 — 값에 부호를 두면 맞는 문장이 폐기된다.
				out.add(SummaryMetric.percent(prefix + "CHANGE_RATE",
						title + (rate.signum() < 0 ? " — 비교 기준보다 줄어든 비율" : " — 비교 기준보다 늘어난 비율"),
						rate.abs().movePointRight(2).doubleValue(), day, day));
			}
		}
		return out;
	}

	/** 알림의 {@code {label, amount}} 에서 금액만. 원 단위 정수다. */
	@SuppressWarnings("unchecked")
	private static Long amount(Object value) {
		return value instanceof Map<?, ?> map ? number(((Map<String, Object>) map).get("amount")) : null;
	}

	private static java.math.BigDecimal decimal(Object value) {
		if (value instanceof java.math.BigDecimal d) {
			return d;
		}
		if (value instanceof Number n) {
			return new java.math.BigDecimal(n.toString());
		}
		return null;
	}

	// -- 외부 상권 -----------------------------------------------------------

	/**
	 * {@code COMMERCIAL_AREA_READ} payload → 확정 수치.
	 *
	 * <p>요일별·시간대별·성별·연령대별 지표는 담지 않는다. 원자료에는 있지만 담으면
	 * {@code metrics} 가 수십 개로 늘어 교차검증 대상이 커진다 — 비교 질문 하나를
	 * 성립시키는 것이 이번 목표다 (Spec §제외 범위).
	 */
	private static List<SummaryMetric> commercialAreaMetrics(Map<String, Object> payload) {
		LocalDate from = date(payload.get("periodFrom"));
		LocalDate to = date(payload.get("periodTo"));
		if (from == null || to == null) {
			return List.of();
		}

		String scope = scopeLabel(payload);
		List<SummaryMetric> out = new ArrayList<>();

		Long average = number(payload.get("averageMonthlySales"));
		if (average != null) {
			// 점포수가 0이거나 없으면 Tool 이 null 을 담는다. 그때는 평균 지표 자체가 없다 —
			// 0 으로 나누지도, 분모를 1 로 바꾸지도 않는다 (BR-045).
			out.add(SummaryMetric.money("AREA_AVG_MONTHLY_SALES",
					scope + " 점포당 월평균 매출", average, from, to));
		}

		Long storeCount = number(payload.get("storeCount"));
		if (storeCount != null) {
			out.add(SummaryMetric.count("AREA_STORE_COUNT",
					scope + " 점포 수", storeCount, from, to));
		}

		return out;
	}

	/**
	 * 외부 근거의 증적 ({@code BR-045}). 전부 Tool payload 에서 오고 AI 가 만든 값이 없다.
	 *
	 * <p>필수 증적이 하나라도 없으면 {@code null} 이다 — 그러면 호출자가 이 근거를 통째로
	 * 버린다. 계약이 {@code EXTERNAL} 일 때 {@code provider}·{@code dataset}·
	 * {@code region}·{@code period} 를 필수로 정의하므로 일부만 채워 내보낼 수 없다.
	 */
	private static AnswerSource.External evidence(Map<String, Object> payload) {
		String provider = text(payload.get("provider"));
		String dataset = text(payload.get("dataset"));
		String regionCode = text(payload.get("adminDongCode"));
		LocalDate from = date(payload.get("periodFrom"));
		LocalDate to = date(payload.get("periodTo"));

		if (provider == null || dataset == null || regionCode == null || from == null || to == null) {
			return null;
		}

		return new AnswerSource.External(
				provider, dataset, regionCode,
				text(payload.get("adminDongName")),
				from, to,
				offsetDateTime(payload.get("sourceUpdatedAt")),
				offsetDateTime(payload.get("retrievedAt")),
				"STALE".equals(payload.get("freshness")),
				text(payload.get("datasetUrl")));
	}

	/** "성수2가3동 한식음식점" — 어느 동네·어느 업종과 비교했는지가 답변의 전제다. */
	private static String scopeLabel(Map<String, Object> payload) {
		String region = text(payload.get("adminDongName"));
		String industry = text(payload.get("serviceIndustryName"));
		return (region == null ? "우리 지역" : region)
				+ " " + (industry == null ? "동종업종" : industry);
	}

	/**
	 * 내 가게 매출 ÷ 상권 평균 — <b>Backend 가 계산한다</b> (Spec §핵심 설계 3).
	 *
	 * <p>이 지표가 없으면 비교 질문이 <b>구조적으로 실패한다.</b> 두 값만 넘기고 AI 가
	 * 나누게 두면 그 결과는 {@code ChatSafeContext.metrics} 에 없는 숫자이고,
	 * {@code SummaryVerifier} 가 불일치로 잡아 재생성 1회 뒤 {@code DISCARDED} 가 된다.
	 *
	 * <p>비교 대상은 <b>가장 최근의 끝난 달 하나</b>다 (Spec 2026-09-26-ai-answer-polish 2).
	 * 상권 값은 점포당 <b>한 달</b> 평균이라, 9월 1~26일처럼 진행 중인 달을 견주면 늘
	 * "낮다" 가 나온다. 끝난 달은 조회 구간이 그 달 전체를 덮고, 그 달이 Twin 기준
	 * 시점({@code asOf})보다 앞선 달이다. 기준 시점을 모르면 끝났는지 알 수 없으므로 만들지 않는다.
	 *
	 * <p>POS 매출이 있으면 그것을, 없으면 입금 기준 매출을 쓰고 라벨에 어느 달·어느 기준인지 적는다.
	 * 상권 쪽 기준 기간은 {@code sources[].period} 로 따로 표시된다 (BR-045).
	 *
	 * <p>단위는 {@code PERCENT} 다. {@code 140.0} 이 "평균의 1.4배" 다.
	 * {@code MetricUnit} 에 새 값을 만들지 않는다.
	 *
	 * @return 비교 지표. 어느 한쪽 근거가 없거나 끝난 달이 없으면 {@code null}
	 */
	private static SummaryMetric compareToArea(
			Map<String, Object> storePayload, Map<String, Object> areaPayload) {

		if (storePayload == null || areaPayload == null) {
			return null;
		}

		Long areaAverage = number(areaPayload.get("averageMonthlySales"));
		if (areaAverage == null || areaAverage <= 0) {
			return null;
		}

		LocalDate from = date(storePayload.get("from"));
		LocalDate to = date(storePayload.get("to"));
		LocalDate asOf = date(storePayload.get("asOf"));
		if (from == null || to == null || asOf == null) {
			return null;
		}

		YearMonth latest = null;
		long sales = 0L;
		boolean pos = false;

		for (Map<String, Object> row : rows(storePayload.get("monthly"))) {
			YearMonth month = yearMonth(row.get("month"));
			if (month == null || month.atDay(1).isBefore(from) || month.atEndOfMonth().isAfter(to)
					|| !YearMonth.from(asOf).isAfter(month)) {
				continue;
			}
			Long posSales = number(row.get("posSales"));
			Long value = posSales != null ? posSales : number(row.get("sales"));
			if (value != null && (latest == null || month.isAfter(latest))) {
				latest = month;
				sales = value;
				pos = posSales != null;
			}
		}

		if (latest == null) {
			return null;
		}

		return SummaryMetric.percent("STORE_VS_AREA_AVG_RATIO",
				latest.getYear() + "년 " + latest.getMonthValue() + "월 매출("
						+ (pos ? "POS 기준" : "입금 기준") + ")의 상권 점포당 월평균 대비 비율",
				sales * 100.0 / areaAverage, latest.atDay(1), latest.atEndOfMonth());
	}

	private static YearMonth yearMonth(Object value) {
		String label = text(value);
		if (label == null) {
			return null;
		}
		try {
			return YearMonth.parse(label);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	/**
	 * 항목별 금액이 <b>분류 근거 부재로</b> 비었는가.
	 *
	 * <p>키는 있는데 값이 {@code null} 인 것이 그 신호다 — {@code FIN-I02} 가 "그 분류의
	 * 거래를 한 건도 보지 못했다" 를 그렇게 표현한다. 값이 {@code 0} 이면 분류된 거래가
	 * 있고 합이 0인 것이므로 한계가 아니다.
	 *
	 * <p>한 달이라도 그런 달이 있으면 알린다. 달마다 다른 문구를 만들지 않는다 —
	 * 사용자가 할 행동은 어느 달이든 같다.
	 */
	private static boolean itemsUnclassified(Map<String, Object> payload) {
		for (Map<String, Object> month : rows(payload.get("monthly"))) {
			if (month.containsKey("sales") && month.get("sales") == null) {
				return true;
			}
		}
		return false;
	}

	/**
	 * {@code FIN-I02} payload → 확정 수치.
	 *
	 * <p>월별 항목은 <b>달마다 코드를 다르게</b> 만든다. 같은 코드가 여러 값을 가지면
	 * 교차검증이 어느 달의 값과 대조해야 하는지 알 수 없고, 프런트도 표시할 수 없다.
	 *
	 * @param timesOut 달 일부만 조회했으면 그 구간의 첫날·마지막 날을 담는다
	 */
	private static List<SummaryMetric> storeMetrics(
			Map<String, Object> payload, List<SummaryTimepoint> timesOut) {
		List<SummaryMetric> out = new ArrayList<>();

		LocalDate from = date(payload.get("from"));
		LocalDate to = date(payload.get("to"));
		if (from == null || to == null) {
			return List.of();
		}

		Long balance = number(payload.get("currentCashBalance"));
		if (balance != null) {
			// 잔액은 기간 지표가 아니라 시점 지표다. 기간을 종료일로 좁힌다.
			out.add(SummaryMetric.money("CURRENT_CASH_BALANCE", "현재 현금 잔액", balance, to, to));
		}

		Long unclassified = number(payload.get("unclassifiedTransactionCount"));
		if (unclassified != null && unclassified > 0) {
			// 0건은 지표로 넣지 않는다. "미분류 0건" 을 문장에 쓸 이유가 없고,
			// 넣으면 AI 가 굳이 언급해 답변이 산만해진다.
			out.add(SummaryMetric.count("UNCLASSIFIED_COUNT", "미분류 거래", unclassified, from, to));
		}
		Long unmatched = number(payload.get("unmatchedSettlementCount"));
		if (unmatched != null && unmatched > 0) {
			out.add(SummaryMetric.count("UNMATCHED_COUNT", "미대사 정산", unmatched, from, to));
		}

		for (Map<String, Object> month : rows(payload.get("monthly"))) {
			out.addAll(monthlyMetrics(month, from, to, timesOut));
		}

		// 순위·평균 대비는 서버가 고른다 (Spec 2026-09-26-chat-accuracy-and-tone 1·3). 월별 목록만 주면 모델이
		// 최대·최소 달을 스스로 골랐고, 틀린 달을 말해도 그 달의 숫자가 지표에 있어 검증을 통과했다.
		// 끝난 달인지는 Twin 기준 시점으로만 알 수 있다 — 모르면 만들지 않는다.
		LocalDate asOf = date(payload.get("asOf"));
		if (asOf != null) {
			List<MonthRow> months = monthRows(payload);
			out.addAll(monthRankings(months, from, to, asOf));
			out.addAll(netVsAverage(months, from, to, asOf));
		}

		return out;
	}

	/** 월별 행과 그 달. 달 순서로 정렬해 쓴다. */
	private record MonthRow(YearMonth month, Map<String, Object> row) {

		Long value(String key) {
			return number(row.get(key));
		}
	}

	private static List<MonthRow> monthRows(Map<String, Object> payload) {
		List<MonthRow> out = new ArrayList<>();
		for (Map<String, Object> row : rows(payload.get("monthly"))) {
			YearMonth month = yearMonth(row.get("month"));
			if (month != null) {
				out.add(new MonthRow(month, row));
			}
		}
		out.sort(Comparator.comparing(MonthRow::month));
		return out;
	}

	/** 끝난 달 — 조회 구간이 그 달 전체를 덮고 Twin 기준 시점의 달보다 앞선다. 상권 비교와 같은 규칙이다. */
	private static boolean complete(YearMonth month, LocalDate from, LocalDate to, LocalDate asOf) {
		return !month.atDay(1).isBefore(from) && !month.atEndOfMonth().isAfter(to)
				&& YearMonth.from(asOf).isAfter(month);
	}

	/**
	 * 조회 구간의 끝난 달 중 매출·순현금흐름이 가장 많은/적은 달 (Spec 2026-09-26-chat-accuracy-and-tone 1).
	 *
	 * <p>끝난 달이 2개 미만이면 만들지 않는다 — 고를 것이 없다. 진행 중인 달은 한 달 치가 아니라 넣지 않는다.
	 * 매출은 모든 끝난 달에 POS 매출이 있으면 POS 기준, 아니면 입금 기준이다 — 두 기준을 섞어 견주지 않는다.
	 * 같은 값이면 이른 달이다. 기간을 그 달로 두어 문장이 달을 말하면 교차검증이 인정한다.
	 */
	private static List<SummaryMetric> monthRankings(
			List<MonthRow> months, LocalDate from, LocalDate to, LocalDate asOf) {

		List<MonthRow> complete = months.stream().filter(m -> complete(m.month(), from, to, asOf)).toList();
		if (complete.size() < 2) {
			return List.of();
		}
		boolean pos = complete.stream().allMatch(m -> m.value("posSales") != null);
		List<SummaryMetric> out = new ArrayList<>();
		rank(out, complete, pos ? "posSales" : "sales", "SALES", pos ? "매출(POS 기준)" : "매출(입금 기준)");
		rank(out, complete, "netCashFlow", "NET_CASH_FLOW", "순현금흐름");
		return out;
	}

	private static void rank(List<SummaryMetric> out, List<MonthRow> months, String key, String code, String name) {
		if (months.stream().anyMatch(m -> m.value(key) == null)) {
			return;
		}
		MonthRow best = months.get(0);
		MonthRow worst = months.get(0);
		for (MonthRow m : months) {
			// 엄격 비교 — 같은 값이면 먼저 본(이른) 달이 남는다.
			if (m.value(key) > best.value(key)) {
				best = m;
			}
			if (m.value(key) < worst.value(key)) {
				worst = m;
			}
		}
		out.add(rankMetric(code + "_BEST_MONTH", name + "이 가장 많은 달", best, key));
		out.add(rankMetric(code + "_WORST_MONTH", name + "이 가장 적은 달", worst, key));
	}

	private static SummaryMetric rankMetric(String code, String what, MonthRow m, String key) {
		return SummaryMetric.money(code,
				"조회 기간 중 " + what + "(" + m.month().getYear() + "년 " + m.month().getMonthValue() + "월)",
				m.value(key), m.month().atDay(1), m.month().atEndOfMonth());
	}

	/** 평균을 낼 끝난 달의 최대·최소 개수 (Spec 2026-09-26-chat-accuracy-and-tone 3). */
	private static final int AVERAGE_MONTHS = 12;
	private static final int MIN_AVERAGE_MONTHS = 3;

	/**
	 * 조회한 마지막 달의 순현금흐름 vs 그 앞 끝난 달들(최대 12개)의 월평균 (Spec 2026-09-26-chat-accuracy-and-tone 3).
	 *
	 * <p>"요즘 어때?" 같은 판단 질문의 근거다. 평균과 차이 모두 <b>서버가 계산한다</b> — 모델이 빼면 지표에 없는
	 * 숫자가 되어 폐기된다. 차이는 크기만 값에 두고 방향(더·덜)은 라벨에 둔다 — 진단 요약
	 * ({@code NET_CASH_FLOW_VS_YEAR_AVERAGE})과 같은 규칙이다. 마지막 달이 끝나지 않았으면 라벨에 "진행 중" 을 적는다.
	 * 끝난 달이 3개 미만이면 평균이 판단 근거가 되지 못해 만들지 않는다. 평균은 원 단위 반올림(HALF_UP)이다.
	 * 조회 상한이 12개월이라 이번 달이 진행 중이면 끝난 달은 최대 11개다 — 라벨의 "최근 N개월" 이 실제 개수다.
	 */
	private static List<SummaryMetric> netVsAverage(
			List<MonthRow> months, LocalDate from, LocalDate to, LocalDate asOf) {

		MonthRow target = null;
		for (MonthRow m : months) {
			if (m.value("netCashFlow") != null) {
				target = m;
			}
		}
		if (target == null) {
			return List.of();
		}
		YearMonth targetMonth = target.month();
		List<MonthRow> window = months.stream()
				.filter(m -> m.month().isBefore(targetMonth) && complete(m.month(), from, to, asOf)
						&& m.value("netCashFlow") != null)
				.toList();
		if (window.size() > AVERAGE_MONTHS) {
			window = window.subList(window.size() - AVERAGE_MONTHS, window.size());
		}
		if (window.size() < MIN_AVERAGE_MONTHS) {
			return List.of();
		}

		long sum = 0L;
		for (MonthRow m : window) {
			sum = Math.addExact(sum, m.value("netCashFlow"));
		}
		long average = java.math.BigDecimal.valueOf(sum)
				.divide(java.math.BigDecimal.valueOf(window.size()), 0, java.math.RoundingMode.HALF_UP)
				.longValueExact();
		String scope = window.size() == AVERAGE_MONTHS ? "최근 1년" : "최근 " + window.size() + "개월";

		List<SummaryMetric> out = new ArrayList<>();
		out.add(SummaryMetric.money("NET_CASH_FLOW_MONTHLY_AVERAGE", scope + " 월평균 순현금흐름", average,
				window.get(0).month().atDay(1), window.get(window.size() - 1).month().atEndOfMonth()));

		long gap = Math.subtractExact(target.value("netCashFlow"), average);
		if (gap != 0) {
			boolean inProgress = !complete(targetMonth, from, to, asOf);
			LocalDate gapFrom = from.isAfter(targetMonth.atDay(1)) ? from : targetMonth.atDay(1);
			LocalDate gapTo = to.isBefore(targetMonth.atEndOfMonth()) ? to : targetMonth.atEndOfMonth();
			out.add(SummaryMetric.money("NET_CASH_FLOW_VS_MONTHLY_AVERAGE",
					targetMonth.getMonthValue() + "월" + (inProgress ? "(진행 중)" : "") + " 순현금흐름이 "
							+ scope + " 월평균보다 " + (gap > 0 ? "더" : "덜") + " 남은 금액",
					Math.absExact(gap), gapFrom, gapTo));
		}
		return out;
	}

	/**
	 * 한 달의 지표. 코드에 {@code YYYY_MM} 을 붙여 달을 구분한다.
	 *
	 * <p><b>기간은 조회 구간과 그 달의 교집합이다</b> (Spec 2026-09-26-ai-answer-polish 1).
	 * Financial 은 조회 구간 안의 거래만 모은다 — "어제" 를 물어 하루치 546,000원이 왔는데
	 * 라벨이 "2026-09 매출" 이면 사장님도 모델도 한 달 매출로 읽는다. 달 전체를 덮었을 때만
	 * "2026-09" 라벨을 쓰고, 일부면 라벨에 그 구간을 적는다.
	 *
	 * <p>일부 구간이면 그 첫날·마지막 날을 확정 시점으로도 싣는다. 문장이 라벨대로
	 * "9월 25일 매출" 이라고 쓰면 일(日) 단위 날짜라 교차검증이 확정 시점하고만 대조한다.
	 */
	private static List<SummaryMetric> monthlyMetrics(Map<String, Object> month,
			LocalDate rangeFrom, LocalDate rangeTo, List<SummaryTimepoint> timesOut) {

		YearMonth ym = yearMonth(month.get("month"));
		if (ym == null) {
			return List.of();
		}
		String suffix = "_" + ym.toString().replace('-', '_');

		LocalDate from = rangeFrom.isAfter(ym.atDay(1)) ? rangeFrom : ym.atDay(1);
		LocalDate to = rangeTo.isBefore(ym.atEndOfMonth()) ? rangeTo : ym.atEndOfMonth();
		String label;
		if (from.isAfter(to) || (from.equals(ym.atDay(1)) && to.equals(ym.atEndOfMonth()))) {
			// 교집합이 비는 행은 Financial 이 만들지 않는다. 오더라도 달 전체로 둔다 — 예전 동작이다.
			from = ym.atDay(1);
			to = ym.atEndOfMonth();
			label = ym.toString();
		} else {
			// "9월 1~26일" 로 쓰지 않는다. 날짜를 지운 뒤 남는 "26일" 을 추출기가 일수로 읽는다.
			label = koreanDay(from) + (from.equals(to) ? "" : "~" + koreanDay(to));
			timesOut.add(new SummaryTimepoint("STORE_PERIOD_START" + suffix, ym + " 조회 구간 첫날", from));
			if (!from.equals(to)) {
				timesOut.add(new SummaryTimepoint("STORE_PERIOD_END" + suffix, ym + " 조회 구간 마지막 날", to));
			}
		}

		List<SummaryMetric> out = new ArrayList<>();

		// SALES 는 SALES 로 분류된 <b>계좌 입금</b>이다 — 카드 정산이 며칠 늦게 들어오므로
		// POS 매출과 달이 어긋난다. 이름이 "매출" 하나면 사장님이 POS 화면의 숫자와 다르다고
		// 읽는다. 두 값을 섞지 않고 각자 이름을 붙인다 (BR-001, Spec C4).
		money(out, month, "sales", "SALES" + suffix, label + " 매출(입금 기준)", from, to);
		money(out, month, "posSales", "POS_SALES" + suffix, label + " 매출(POS 기준)", from, to);
		money(out, month, "materialCost", "MATERIAL_COST" + suffix, label + " 재료비", from, to);
		money(out, month, "laborCost", "LABOR_COST" + suffix, label + " 인건비", from, to);
		money(out, month, "rent", "RENT" + suffix, label + " 임대료", from, to);
		money(out, month, "cashIn", "CASH_IN" + suffix, label + " 현금 유입", from, to);
		money(out, month, "cashOut", "CASH_OUT" + suffix, label + " 현금 유출", from, to);
		money(out, month, "netCashFlow", "NET_CASH_FLOW" + suffix, label + " 순현금흐름", from, to);

		Object ratio = month.get("materialCostRatio");
		if (ratio instanceof Number value) {
			// null 이면 매출이 0인 달이다. 0.0 으로 바꾸지 않는다 (FIN-I02).
			out.add(SummaryMetric.percent("MATERIAL_COST_RATIO" + suffix,
					label + " 재료비 비중", value.doubleValue(), from, to));
		}

		return out;
	}

	/** {@code 2026-09-25} → {@code 9월 25일}. 연도는 지표 기간에 있다. */
	private static String koreanDay(LocalDate day) {
		return day.getMonthValue() + "월 " + day.getDayOfMonth() + "일";
	}

	private static void money(List<SummaryMetric> out, Map<String, Object> row, String key,
			String code, String label, LocalDate from, LocalDate to) {

		Long value = number(row.get(key));
		if (value != null) {
			out.add(SummaryMetric.money(code, label, value, from, to));
		}
	}

	/** {@code SIMULATION_RESULT_READ} payload → 확정 수치. */
	private static List<SummaryMetric> planMetrics(Map<String, Object> payload) {
		List<SummaryMetric> out = new ArrayList<>();

		// 계산 결과의 기간은 payload 에 없다. 월별 타임라인의 양 끝을 쓴다.
		List<Map<String, Object>> timeline = rows(payload.get("monthlyTimeline"));
		LocalDate from = timeline.isEmpty() ? null : date(timeline.get(0).get("periodStart"));
		LocalDate to = timeline.isEmpty()
				? null : date(timeline.get(timeline.size() - 1).get("periodEnd"));
		if (from == null || to == null) {
			return List.of();
		}

		Map<String, String> labels = new LinkedHashMap<>();
		labels.put("minimumBalance", "최저 잔액");
		labels.put("maximumShortfall", "최대 부족액");
		labels.put("safetyMargin", "안전마진");
		labels.put("endingBalance", "기말 잔액");

		for (Map.Entry<String, String> entry : labels.entrySet()) {
			Long value = number(payload.get(entry.getKey()));
			if (value != null) {
				out.add(SummaryMetric.money(
						screamingSnake(entry.getKey()), entry.getValue(), value, from, to));
			}
		}

		// 위험 판정은 글이다. 지표 모델은 숫자만 담으므로 판정 단어를 <b>라벨</b>에 싣고
		// 값에는 순서만 둔다. 문장·화면은 라벨을 쓰고 이 숫자를 말하지 않는다 (Spec C1).
		RiskVerdict verdict = RiskVerdict.of(text(payload.get("riskVerdict")));
		if (verdict != null) {
			out.add(SummaryMetric.count(PLAN_RISK_VERDICT,
					"계획 위험 판정: " + verdict.label, verdict.level, from, to));
		}

		out.addAll(monthEndBalances(timeline));
		return out;
	}

	/** 판정 지표 코드. 프런트·AI Service 가 이 코드로 값 대신 라벨을 보인다. */
	public static final String PLAN_RISK_VERDICT = "PLAN_RISK_VERDICT";

	/** 인용할 월말 잔액의 최대 달 수. 계획 결과가 12개월이라 그 이상은 필요 없다. */
	private static final int MAX_MONTH_END_BALANCES = 12;

	/**
	 * 엔진이 저장한 판정({@code simulation_result.risk_verdict}) → 화면 표기.
	 *
	 * <p>표기는 결과 화면({@code shortfall.ts})과 같게 둔다. 챗봇만 다른 말을 하면
	 * 같은 결과를 두 번 다르게 읽는다.
	 */
	private enum RiskVerdict {
		SAFE("안전", 0),
		RESERVE_BREACH("최소 유지 잔액 미달", 1),
		CASH_GAP("잔액 부족", 2);

		private final String label;
		private final int level;

		RiskVerdict(String label, int level) {
			this.label = label;
			this.level = level;
		}

		/** 모르는 값은 {@code null} — 추측해 판정을 만들지 않는다. */
		static RiskVerdict of(String raw) {
			for (RiskVerdict v : values()) {
				if (v.name().equals(raw)) {
					return v;
				}
			}
			return null;
		}
	}

	/**
	 * 월별 월말 잔액과 <b>가장 빠듯한 달</b> (Spec C1).
	 *
	 * <p>"가장 빠듯한 달" 은 월말 잔액이 가장 작은 달이다. 계산이 아니라 엔진이 저장한
	 * 값 중 하나를 고르는 것이고, 같으면 이른 달을 쓴다 — 먼저 오는 고비가 먼저다.
	 *
	 * <p>지표 기간을 <b>그 달</b>로 둔다. 문장이 "2027년 3월이 가장 빠듯해요" 라고 달을
	 * 말하면 교차검증이 지표의 기간으로 그 달을 인정한다.
	 */
	private static List<SummaryMetric> monthEndBalances(List<Map<String, Object>> timeline) {
		List<SummaryMetric> out = new ArrayList<>();
		YearMonth tightestMonth = null;
		long tightest = 0L;

		for (Map<String, Object> row : timeline) {
			LocalDate start = date(row.get("periodStart"));
			Long closing = number(row.get("closingBalance"));
			if (start == null || closing == null) {
				continue;
			}
			YearMonth month = YearMonth.from(start);
			if (out.size() < MAX_MONTH_END_BALANCES) {
				out.add(SummaryMetric.money(
						"PLAN_MONTH_END_BALANCE_" + month.toString().replace('-', '_'),
						month + " 월말 잔액", closing, month.atDay(1), month.atEndOfMonth()));
			}
			if (tightestMonth == null || closing < tightest) {
				tightestMonth = month;
				tightest = closing;
			}
		}

		if (tightestMonth != null) {
			out.add(SummaryMetric.money("PLAN_TIGHTEST_MONTH_END_BALANCE",
					"가장 빠듯한 달(" + tightestMonth + ") 월말 잔액", tightest,
					tightestMonth.atDay(1), tightestMonth.atEndOfMonth()));
		}
		return out;
	}

	/**
	 * 계산 결과의 확정 <b>시점</b>.
	 *
	 * <p>{@code null} 인 시점도 담는다. "자금 부족이 발생하지 않는다"와 "그 시점을
	 * 조회하지 않았다"는 다르다 — 담아 두면 AI 가 날짜를 말했을 때 근거 없음이 잡힌다
	 * ({@code FR-SIM-009}).
	 */
	private static List<SummaryTimepoint> planTimepoints(Map<String, Object> payload) {
		Map<String, String> labels = new LinkedHashMap<>();
		labels.put("minimumBalanceAt", "잔액이 가장 낮아지는 시점");
		labels.put("firstCashGapAt", "첫 자금 부족 시점");
		labels.put("firstReserveBreachAt", "첫 최소 유지 잔액 위반 시점");
		labels.put("cashGapRecoveryAt", "자금 부족 회복 시점");
		labels.put("reserveRecoveryAt", "최소 유지 잔액 회복 시점");

		List<SummaryTimepoint> out = new ArrayList<>();
		for (Map.Entry<String, String> entry : labels.entrySet()) {
			if (!payload.containsKey(entry.getKey())) {
				continue;
			}
			out.add(new SummaryTimepoint(
					screamingSnake(entry.getKey()), entry.getValue(), date(payload.get(entry.getKey()))));
		}
		return out;
	}

	/** 지표를 목록에 넣으면서 어느 출처에서 왔는지 기록한다. */
	private static void attribute(Map<String, List<String>> index,
			List<SummaryMetric> produced, String sourceId, List<SummaryMetric> into) {

		for (SummaryMetric metric : produced) {
			into.add(metric);
			index.put(metric.code(), List.of(sourceId));
		}
	}

	/** {@code firstCashGapAt} → {@code FIRST_CASH_GAP_AT}. */
	private static String screamingSnake(String camel) {
		StringBuilder out = new StringBuilder(camel.length() + 8);
		for (int i = 0; i < camel.length(); i++) {
			char c = camel.charAt(i);
			if (Character.isUpperCase(c) && i > 0) {
				out.append('_');
			}
			out.append(Character.toUpperCase(c));
		}
		return out.toString();
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> rows(Object value) {
		if (value instanceof List<?> list) {
			List<Map<String, Object>> out = new ArrayList<>();
			for (Object item : list) {
				if (item instanceof Map<?, ?> map) {
					out.add((Map<String, Object>) map);
				}
			}
			return out;
		}
		return List.of();
	}

	/**
	 * payload 의 시각을 읽는다.
	 *
	 * <p>{@code sources[].updatedAt}·{@code retrievedAt} 은 계약이 {@code datetime} 으로
	 * 정의하므로 날짜로 낮추지 않는다 — "오늘 조회함" 과 "10:05:03 에 조회함" 은
	 * 재현 가능성이 다르다 ({@code FR-AI-014}).
	 */
	private static OffsetDateTime offsetDateTime(Object value) {
		if (value instanceof OffsetDateTime odt) {
			return odt;
		}
		if (value instanceof CharSequence cs) {
			try {
				return OffsetDateTime.parse(cs.toString().trim());
			} catch (DateTimeParseException e) {
				return null;
			}
		}
		return null;
	}

	private static Long number(Object value) {
		return value instanceof Number n ? n.longValue() : null;
	}

	private static String text(Object value) {
		return value == null ? null : String.valueOf(value);
	}

	/**
	 * payload 의 날짜를 읽는다.
	 *
	 * <p>Tool 마다 타입이 다르다 — SQL 조회는 {@link OffsetDateTime}, Internal REST 는
	 * ISO 문자열이다. 시각은 <b>KST 로 해석</b>한다. UTC 로 읽으면 09:00 이전 시점이
	 * 하루 앞으로 밀려, AI 가 맞게 말한 날짜가 폐기된다.
	 */
	private static LocalDate date(Object value) {
		if (value instanceof LocalDate d) {
			return d;
		}
		if (value instanceof OffsetDateTime odt) {
			return odt.atZoneSameInstant(KST).toLocalDate();
		}
		if (value instanceof CharSequence cs) {
			String raw = cs.toString().trim();
			if (raw.isEmpty()) {
				return null;
			}
			try {
				return LocalDate.parse(raw);
			} catch (DateTimeParseException ignored) {
				try {
					return OffsetDateTime.parse(raw).atZoneSameInstant(KST).toLocalDate();
				} catch (DateTimeParseException e) {
					return null;
				}
			}
		}
		return null;
	}
}
