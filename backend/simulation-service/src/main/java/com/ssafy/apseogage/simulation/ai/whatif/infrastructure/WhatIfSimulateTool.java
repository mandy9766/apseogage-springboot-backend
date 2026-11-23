package com.ssafy.apseogage.simulation.ai.whatif.infrastructure;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfItems;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Result;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Risk;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Shape;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * {@code WHAT_IF_SIMULATE} — 카드 초안 한 장(또는 함께 계산할 여러 장)을 지금 Twin 에 얹어 계산한다.
 * <b>저장하지 않는다</b>.
 *
 * <p>{@link ReadOnlyTool} 인 이유: 상태를 바꾸지 않는다. 계산 결과는 이 응답에만 실리고 사라진다
 * (FR-AI-020). 계산은 {@link EphemeralPlanPreview} 가 미리보기와 같은 Engine 경로로 한다.
 *
 * <p><b>빠진 값이 있으면 계산하지 않는다.</b> 금액·시작 월을 모르면 {@code NEEDS_INPUT} 과 빠진
 * 항목만 돌려준다 — 추정 금액으로 계산하지 않는다 (FR-AI-002). 파라미터는 이미
 * {@code WhatIfDraftGuard} 가 사장님 말과 대조해 걸렀다.
 *
 * <p>payload 는 LLM 에게 그대로 가지 않는다. {@code WhatIfAnswers} 가 지표·시점·그래프로 옮긴다.
 */
@Component
public class WhatIfSimulateTool implements ReadOnlyTool {

	public static final String STATUS = "status";

	private final EphemeralPlanPreview preview;

	public WhatIfSimulateTool(EphemeralPlanPreview preview) {
		this.preview = preview;
	}

	@Override
	public ToolCode code() {
		return ToolCode.WHAT_IF_SIMULATE;
	}

	/**
	 * 계획 하나 또는 함께 계산할 여러 계획({@code items}, Spec 2026-09-27-chat-plan-basket).
	 *
	 * <p>payload 최상위는 <b>초점 계획</b>이다 — 비율 카드면 그 계획, 빠진 값이 있으면 빠진 게 있는 첫 계획,
	 * 아니면 마지막 계획. 계획 하나면 예전과 같은 payload 이고, 계획마다의 값은 {@code items} 에 있다.
	 */
	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		List<Map<String, String>> drafts = WhatIfItems.parse(params.get(WhatIfToolSpec.ITEMS));
		boolean truncated = drafts.size() > WhatIfToolSpec.MAX_ITEMS;
		if (drafts.isEmpty()) {
			drafts = List.of(params); // 하위 호환 — 단일 파라미터가 계획 하나다
		} else if (truncated) {
			drafts = drafts.subList(0, WhatIfToolSpec.MAX_ITEMS);
		}
		List<Element> elements = drafts.stream().map(this::element).toList();

		// 비율·일수 카드. 원 단위 금액 하나로 계산할 수 없다 — 시뮬레이션 화면으로 안내한다.
		// 여럿 중 하나라도 그렇다면 나머지만 계산하지 않는다(부분 계산 금지).
		for (Element element : elements) {
			if (element.unsupported()) {
				Map<String, Object> out = element.describe();
				out.put(STATUS, "UNSUPPORTED");
				out.put("items", describeAll(elements, List.of()));
				return out;
			}
		}

		for (Element element : elements) {
			if (!element.missing().isEmpty()) {
				Map<String, Object> out = element.describe();
				out.put(STATUS, "NEEDS_INPUT");
				out.put("missing", element.missing());
				out.put("items", describeAll(elements, List.of()));
				return out;
			}
		}

		CardStorageService.Scope scope =
				new CardStorageService.Scope(context.userId(), context.businessId(), context.storeId());
		EphemeralPlanPreview.Snapshot snapshot = preview.snapshot(scope, context.basis().twinVersion(), requestId());
		// "1월부터" 처럼 연도 없이 말한 달을 플래너가 지난해로 풀면 기간 밖이 된다(2026-09-27 리허설).
		// 계산 기간보다 앞선 달이면 1년 뒤로 보고, 그 달이 기간 안이면 그 달로 계산한다 — 계획마다.
		List<Element> placed = elements.stream().map(e -> e.rolled(snapshot.baseMonth())).toList();
		Result result = preview.compute(snapshot, placed.stream().map(Element::card).toList());

		Element focus = placed.get(placed.size() - 1);
		Map<String, Object> out = focus.describe();
		out.put(STATUS, result.status().name());
		out.put("twinVersion", result.twinVersion());
		if (result.baseMonth() != null) {
			out.put("baseMonth", result.baseMonth().toString());
			out.put("lastMonth", result.baseMonth().plusMonths(11).toString());
		}
		if (result.status() != EphemeralPlanPreview.Status.COMPUTED) {
			out.put("items", describeAll(placed, List.of()));
			return out;
		}
		EphemeralPlanPreview.Placed last = result.cards().get(result.cards().size() - 1);
		out.put("durationMonths", last.durationMonths());
		out.put("durationAssumed", last.durationAssumed());
		out.put("months", result.months().stream().map(YearMonth::toString).toList());
		out.put("baseline", result.baseline());
		out.put("plan", result.plan());
		out.put("reserve", result.reserve());
		out.put("baselineRisk", risk(result.baselineRisk()));
		out.put("planRisk", risk(result.planRisk()));
		out.put("engineVersion", result.engineVersion());
		out.put("items", describeAll(placed, result.cards()));
		if (placed.size() > 1) {
			// 합친 결과에서 "계획을 시작한 뒤" 는 가장 먼저 시작하는 계획부터다.
			out.put("planStartMonth", placed.stream().map(Element::start).min(YearMonth::compareTo)
					.orElseThrow().toString());
		}
		if (truncated) {
			out.put("truncated", true);
		}
		return out;
	}

	/**
	 * 계획 초안 하나 — 파라미터를 읽은 값.
	 *
	 * @param presetId    알려진 프리셋이면 그 ID, 아니면 {@code null}
	 * @param unsupported 알려진 프리셋인데 금액으로 계산할 수 없는 카드(비율·일수)
	 */
	private record Element(String presetId, String title, Shape shape, Long amount, YearMonth start,
			Integer duration, boolean unsupported) {

		List<String> missing() {
			List<String> missing = new ArrayList<>();
			if (title == null || shape == null) missing.add("WHAT");
			if (amount == null) missing.add("AMOUNT");
			if (start == null) missing.add("START_MONTH");
			return List.copyOf(missing);
		}

		Element rolled(YearMonth baseMonth) {
			YearMonth next = baseMonth == null ? null : rolledIntoHorizon(start, baseMonth);
			return next == null ? this : new Element(presetId, title, shape, amount, next, duration, unsupported);
		}

		EphemeralPlanPreview.PlanCard card() {
			return new EphemeralPlanPreview.PlanCard(presetId, title, shape, amount, start, duration);
		}

		Map<String, Object> describe() {
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("presetId", presetId);
			out.put("title", title);
			out.put("recurring", shape == null ? null : shape.recurring());
			// 나가는 돈인가 — 한도 찾기로 이어 물을 수 있는지 (Spec 2026-09-26-chat-demo-polish-2 5).
			out.put("expense", shape != null && !shape.income() && !shape.decrease());
			out.put("amount", amount);
			out.put("startMonth", start == null ? null : start.toString());
			out.put("durationMonths", duration);
			return out;
		}
	}

	private Element element(Map<String, String> params) {
		String presetId = text(params.get(WhatIfToolSpec.PRESET_ID));
		// 이름이 카드 이름과 같으면("장비 렌탈") 그 프리셋이다 — 플래너가 이름만 넘겨도 시뮬레이션 화면에
		// 그 카드로 채울 수 있게 (2026-09-27 리허설: 장비 렌탈이 "직접 골라 주세요" 로 빠졌다).
		if (presetId == null) presetId = presetByTitle(title(params));
		Optional<EphemeralPlanPreview.PresetShape> preset =
				presetId == null ? Optional.empty() : preview.preset(presetId);
		String title = preset.map(EphemeralPlanPreview.PresetShape::title).orElse(title(params));
		Shape shape = preset.isPresent() ? preset.get().shape() : flow(params.get(WhatIfToolSpec.FLOW));
		return new Element(preset.map(EphemeralPlanPreview.PresetShape::presetId).orElse(null), title, shape,
				number(params.get(WhatIfToolSpec.AMOUNT)), month(params.get(WhatIfToolSpec.START_MONTH)),
				months(params.get(WhatIfToolSpec.DURATION_MONTHS)), preset.isPresent() && shape == null);
	}

	/** 계획마다의 값 목록. 계산했으면 계획마다 계산에 쓴 기간과 기간 가정 여부를 싣는다. */
	private static List<Map<String, Object>> describeAll(List<Element> elements,
			List<EphemeralPlanPreview.Placed> placed) {
		List<Map<String, Object>> out = new ArrayList<>();
		for (int i = 0; i < elements.size(); i++) {
			Map<String, Object> item = elements.get(i).describe();
			item.put("missing", elements.get(i).missing());
			if (i < placed.size()) {
				item.put("durationMonths", placed.get(i).durationMonths());
				item.put("durationAssumed", placed.get(i).durationAssumed());
			}
			out.add(item);
		}
		return List.copyOf(out);
	}

	private static Map<String, Object> risk(Risk risk) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("minimumBalance", risk.minimumBalance());
		out.put("minimumMonth", risk.minimumMonth().toString());
		out.put("firstCashGapMonth", risk.firstCashGapMonth() == null ? null : risk.firstCashGapMonth().toString());
		out.put("firstReserveBreachMonth",
				risk.firstReserveBreachMonth() == null ? null : risk.firstReserveBreachMonth().toString());
		out.put("reserveBreachMonthCount", risk.reserveBreachMonthCount());
		out.put("endingBalance", risk.endingBalance());
		return out;
	}

	/**
	 * 직접 적은 계획 이름. <b>숫자가 섞이면 쓰지 않는다</b> — 서버가 만든 되묻기 문장에 그대로 나가는데,
	 * AI 가 적은 숫자가 검증 없이 화면에 보이면 안 된다.
	 */
	/** 금액 카드 이름과 (띄어쓰기 무시하고) 똑같은 이름이면 그 프리셋 ID. 비슷한 이름은 짐작하지 않는다. */
	static String presetByTitle(String title) {
		if (title == null) return null;
		String wanted = title.replaceAll("\\s+", "");
		return EphemeralPlanPreview.amountPresets().stream()
				.filter(p -> p.title().replaceAll("\\s+", "").equals(wanted))
				.map(EphemeralPlanPreview.PresetShape::presetId)
				.findFirst()
				.orElse(null);
	}

	static String title(Map<String, String> params) {
		String raw = text(params.get(WhatIfToolSpec.TITLE));
		if (raw == null || raw.matches(".*\\d.*")) {
			return raw == null ? null : "이 계획";
		}
		return raw.length() > 40 ? raw.substring(0, 40) : raw;
	}

	static Shape flow(String raw) {
		if (raw == null) return null;
		return switch (raw.trim()) {
			case "MONTHLY_EXPENSE" -> new Shape(true, false, false);
			case "ONE_TIME_EXPENSE" -> new Shape(false, false, false);
			case "MONTHLY_INCOME" -> new Shape(true, true, false);
			case "ONE_TIME_INCOME" -> new Shape(false, true, false);
			default -> null;
		};
	}

	static Long number(String raw) {
		if (raw == null || !raw.matches("\\d{1,13}")) return null;
		long value = Long.parseLong(raw);
		return value > 0 ? value : null;
	}

	/** 시작 달이 계산 기간보다 앞서고, 1년 뒤가 기간 안이면 그 달. 아니면 null. */
	static YearMonth rolledIntoHorizon(YearMonth start, YearMonth baseMonth) {
		if (start == null || !start.isBefore(baseMonth)) return null;
		YearMonth next = start.plusYears(1);
		return next.isBefore(baseMonth) || next.isAfter(baseMonth.plusMonths(11)) ? null : next;
	}

	static YearMonth month(String raw) {
		if (raw == null) return null;
		try {
			return YearMonth.parse(raw);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	static Integer months(String raw) {
		if (raw == null || !raw.trim().matches("\\d{1,2}")) return null;
		int value = Integer.parseInt(raw.trim());
		return value >= 1 && value <= 12 ? value : null;
	}

	static String text(String raw) {
		return raw == null || raw.isBlank() ? null : raw.trim();
	}

	/** FIN-I01 은 {@code [A-Za-z0-9_.:-]} 만 받는다. MDC 값이 없거나 형식이 다르면 새로 만든다. */
	public static String requestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id != null && id.matches("[A-Za-z0-9_.:-]{1,64}") ? id : UUID.randomUUID().toString();
	}
}
