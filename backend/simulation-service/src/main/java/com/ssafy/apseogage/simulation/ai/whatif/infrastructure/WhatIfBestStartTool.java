package com.ssafy.apseogage.simulation.ai.whatif.infrastructure;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Result;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Shape;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Snapshot;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * {@code WHAT_IF_BEST_START} — 같은 계획을 계산 기간 12개월의 각 달에 시작한다고 보고 각각 계산해 비교한다
 * (Spec 2026-09-26-chat-explore-tools §A). <b>저장하지 않는다</b> (FR-AI-020).
 *
 * <p><b>Twin 은 한 번만 읽는다.</b> {@link EphemeralPlanPreview#snapshot} 으로 읽은 것을 12번의 계산이 함께 쓴다
 * (CLAUDE.md §6). 각 계산은 단건 가정 계산({@code WHAT_IF_SIMULATE})과 같은 Engine 경로다 — 그래서 시작 달
 * 하나의 값은 그 달로 단건 계산한 값과 원 단위까지 같다.
 *
 * <p>시작 달별 비교값은 <b>계산 기간 12개월 전체</b>의 가장 낮은 월말 잔액이다 (Spec 2026-09-26-chat-demo-polish-2 2).
 * 시작 전 달은 지금 그대로와 같다. 예전처럼 "시작 달부터 끝까지" 만 보면 늦게 시작할수록 비교 구간이 짧아져
 * 늘 마지막 달이 이겼다. 같은 12개월을 보아야 시작 달끼리 비교가 된다.
 * 이 값은 Engine 이 계산한 월말 잔액 중에서 고르기만 한다. 새 숫자를 만들지 않는다.
 *
 * <p>금액은 사장님이 말한 값이어야 한다 — {@code WhatIfDraftGuard} 가 이미 걸렀다. 없으면 되묻는다.
 */
@Component
public class WhatIfBestStartTool implements ReadOnlyTool {

	private static final int HORIZON_MONTHS = 12;

	private final EphemeralPlanPreview preview;

	public WhatIfBestStartTool(EphemeralPlanPreview preview) {
		this.preview = preview;
	}

	@Override
	public ToolCode code() {
		return ToolCode.WHAT_IF_BEST_START;
	}

	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		Map<String, Object> out = new LinkedHashMap<>();

		String presetId = WhatIfSimulateTool.text(params.get(WhatIfToolSpec.PRESET_ID));
		Optional<EphemeralPlanPreview.PresetShape> preset =
				presetId == null ? Optional.empty() : preview.preset(presetId);
		String title = preset.map(EphemeralPlanPreview.PresetShape::title).orElse(WhatIfSimulateTool.title(params));
		Shape shape = preset.isPresent() ? preset.get().shape() : WhatIfSimulateTool.flow(params.get(WhatIfToolSpec.FLOW));
		Long amount = WhatIfSimulateTool.number(params.get(WhatIfToolSpec.AMOUNT));
		Integer duration = WhatIfSimulateTool.months(params.get(WhatIfToolSpec.DURATION_MONTHS));
		String knownPreset = preset.map(EphemeralPlanPreview.PresetShape::presetId).orElse(null);

		out.put("presetId", knownPreset);
		out.put("title", title);
		out.put("recurring", shape == null ? null : shape.recurring());
		out.put("expense", shape != null && !shape.income() && !shape.decrease());
		out.put("amount", amount);
		out.put("durationMonths", duration);

		if (preset.isPresent() && shape == null) {
			out.put(WhatIfSimulateTool.STATUS, "UNSUPPORTED");
			return out;
		}
		List<String> missing = new ArrayList<>();
		if (title == null || shape == null) missing.add("WHAT");
		if (amount == null) missing.add("AMOUNT");
		if (!missing.isEmpty()) {
			out.put(WhatIfSimulateTool.STATUS, "NEEDS_INPUT");
			out.put("missing", List.copyOf(missing));
			return out;
		}

		Snapshot snapshot = preview.snapshot(
				new CardStorageService.Scope(context.userId(), context.businessId(), context.storeId()),
				context.basis().twinVersion(), WhatIfSimulateTool.requestId());
		out.put("twinVersion", snapshot.twinVersion());
		if (snapshot.failure() != null) {
			out.put(WhatIfSimulateTool.STATUS, snapshot.failure().name());
			return out;
		}
		YearMonth base = snapshot.baseMonth();
		out.put("baseMonth", base.toString());
		out.put("lastMonth", base.plusMonths(HORIZON_MONTHS - 1).toString());

		List<Map<String, Object>> candidates = new ArrayList<>();
		Result any = null;
		boolean skipped = false;
		for (int i = 0; i < HORIZON_MONTHS; i++) {
			if (duration != null && i + duration > HORIZON_MONTHS) {
				// 말한 기간이 계산 기간 끝을 넘는다. 잘린 계획으로 비교하면 늦은 달이 싸 보인다.
				skipped = true;
				continue;
			}
			YearMonth start = base.plusMonths(i);
			Result r = preview.compute(snapshot, knownPreset, title, shape, amount, start, duration);
			if (r.status() != EphemeralPlanPreview.Status.COMPUTED || !r.months().contains(start)) {
				continue;
			}
			any = r;
			// 계산 기간 12개월 전체의 최저 — 시작 전 달(지금 그대로와 같다)도 넣는다.
			int low = 0;
			for (int m = 1; m < r.plan().size(); m++) {
				if (r.plan().get(m) < r.plan().get(low)) low = m;
			}
			Map<String, Object> c = new LinkedHashMap<>();
			c.put("startMonth", start.toString());
			c.put("minimumBalance", r.plan().get(low));
			c.put("minimumMonth", r.months().get(low).toString());
			c.put("endingBalance", r.planRisk().endingBalance());
			c.put("durationMonths", r.durationMonths());
			candidates.add(c);
		}
		if (any == null) {
			out.put(WhatIfSimulateTool.STATUS, EphemeralPlanPreview.Status.NOT_COMPUTABLE.name());
			return out;
		}

		// 동점이면 이른 달 — 같은 입력이면 같은 답이다 (NFR-001).
		Map<String, Object> best = candidates.get(0);
		Map<String, Object> worst = candidates.get(0);
		int breaches = 0;
		for (Map<String, Object> c : candidates) {
			long min = (Long) c.get("minimumBalance");
			if (min > (Long) best.get("minimumBalance")) best = c;
			if (min < (Long) worst.get("minimumBalance")) worst = c;
			if (any.reserve() != null && min < any.reserve()) breaches++;
		}

		out.put(WhatIfSimulateTool.STATUS, "COMPUTED");
		out.put("durationAssumed", duration == null && shape.recurring());
		out.put("skippedStarts", skipped);
		out.put("reserve", any.reserve());
		out.put("candidates", List.copyOf(candidates));
		out.put("best", best);
		out.put("worst", worst);
		out.put("reserveBreachStartCount", any.reserve() == null ? null : breaches);
		out.put("baselineMinimumBalance", any.baselineRisk().minimumBalance());
		out.put("baselineMinimumMonth", any.baselineRisk().minimumMonth().toString());
		out.put("engineVersion", any.engineVersion());
		return out;
	}
}
