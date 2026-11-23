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
import java.time.Duration;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * {@code WHAT_IF_LIMIT} — 나가는 돈을 얼마까지 늘려도 최소 유지 잔액을 지키는지 1만원 단위로 찾는다
 * (Spec 2026-09-26-chat-explore-tools §B). <b>저장하지 않는다</b> (FR-AI-020).
 *
 * <p><b>모든 판정이 Engine 계산이다.</b> 금액 하나를 고를 때마다 단건 가정 계산과 같은 경로
 * ({@link EphemeralPlanPreview#compute(Snapshot, String, String, Shape, long, YearMonth, Integer)})로 12개월을
 * 계산하고, 시작 달부터 계산 기간 끝까지 월말 잔액이 기준(최소 유지 잔액, 모르면 0원) 이상인지 본다.
 * 서버가 "잔액 − 기준" 같은 식으로 답을 내지 않는다 — 그 식은 탐색 상한을 잡는 데만 쓰고, 상한도 Engine 으로
 * 확인한다. Twin 은 한 번만 읽는다.
 *
 * <p><b>상한이 있다.</b> Engine 호출 {@value #MAX_RUNS}회, 시간 {@link #SEARCH_BUDGET}. Tool 하나의 대기 상한
 * (5초, {@code ToolExecutionPolicy})을 넘기면 답 전체를 잃으므로 그 전에 멈추고, 그때까지 <b>확인한 범위</b>만
 * 돌려준다({@code exact=false}).
 */
@Component
public class WhatIfLimitTool implements ReadOnlyTool {

	/** 탐색 단위. 사장님께 말하는 금액의 해상도다. */
	public static final long STEP = 10_000L;

	/** Engine 호출 상한 (첫 확인 포함). */
	public static final int MAX_RUNS = 16;

	/** 탐색 시간 상한. Twin 읽기를 포함한다 — Tool 대기 상한 5초 안에 끝나야 한다. */
	public static final Duration SEARCH_BUDGET = Duration.ofSeconds(3);

	private static final int HORIZON_MONTHS = 12;

	/** 원 단위 13자리 — 가드·카드 저장 검증이 받는 최대 자릿수 안에 둔다. */
	private static final long MAX_UNITS = 999_999_999_999L / STEP;

	private final EphemeralPlanPreview preview;
	private final LongSupplier nanoClock;
	private final Duration budget;
	private final int maxRuns;

	@Autowired
	public WhatIfLimitTool(EphemeralPlanPreview preview) {
		this(preview, System::nanoTime, SEARCH_BUDGET, MAX_RUNS);
	}

	/** 테스트용 — 시계·예산·반복 상한을 바꾼다. */
	public WhatIfLimitTool(EphemeralPlanPreview preview, LongSupplier nanoClock, Duration budget, int maxRuns) {
		this.preview = preview;
		this.nanoClock = nanoClock;
		this.budget = budget;
		this.maxRuns = maxRuns;
	}

	@Override
	public ToolCode code() {
		return ToolCode.WHAT_IF_LIMIT;
	}

	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		long deadline = nanoClock.getAsLong() + budget.toNanos();
		Map<String, Object> out = new LinkedHashMap<>();

		String presetId = WhatIfSimulateTool.text(params.get(WhatIfToolSpec.PRESET_ID));
		Optional<EphemeralPlanPreview.PresetShape> preset =
				presetId == null ? Optional.empty() : preview.preset(presetId);
		String title = preset.map(EphemeralPlanPreview.PresetShape::title).orElse(WhatIfSimulateTool.title(params));
		Shape shape = preset.isPresent() ? preset.get().shape() : WhatIfSimulateTool.flow(params.get(WhatIfToolSpec.FLOW));
		YearMonth start = WhatIfSimulateTool.month(params.get(WhatIfToolSpec.START_MONTH));
		Integer duration = WhatIfSimulateTool.months(params.get(WhatIfToolSpec.DURATION_MONTHS));
		String knownPreset = preset.map(EphemeralPlanPreview.PresetShape::presetId).orElse(null);

		out.put("presetId", knownPreset);
		out.put("title", title);
		out.put("recurring", shape == null ? null : shape.recurring());
		out.put("startMonth", start == null ? null : start.toString());
		out.put("durationMonths", duration);

		if (preset.isPresent() && shape == null) {
			out.put(WhatIfSimulateTool.STATUS, "UNSUPPORTED");
			return out;
		}
		if (title == null || shape == null) {
			out.put(WhatIfSimulateTool.STATUS, "NEEDS_INPUT");
			out.put("missing", List.of("WHAT"));
			return out;
		}
		if (shape.income() || shape.decrease()) {
			// 늘릴수록 잔액이 늘어나는 계획에는 한도가 없다.
			out.put(WhatIfSimulateTool.STATUS, "NOT_AN_EXPENSE");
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
		YearMonth last = base.plusMonths(HORIZON_MONTHS - 1);
		out.put("baseMonth", base.toString());
		out.put("lastMonth", last.toString());
		boolean startAssumed = start == null;
		if (startAssumed) {
			start = base;
			out.put("startMonth", start.toString());
		}
		// 연도 없이 말한 달을 지난해로 풀었으면 1년 뒤로 본다 (WhatIfSimulateTool 과 같은 규칙).
		YearMonth nextYear = WhatIfSimulateTool.rolledIntoHorizon(start, base);
		if (nextYear != null) {
			start = nextYear;
			out.put("startMonth", start.toString());
		}
		if (start.isBefore(base) || start.isAfter(last)) {
			out.put(WhatIfSimulateTool.STATUS, EphemeralPlanPreview.Status.OUT_OF_RANGE.name());
			return out;
		}

		Search search = new Search(snapshot, knownPreset, title, shape, start, duration, deadline);

		// 1. 가장 작은 금액(1만원). 기준 미래도 여기서 받는다.
		Result probe = search.run(1);
		if (probe == null) {
			out.put(WhatIfSimulateTool.STATUS, EphemeralPlanPreview.Status.NOT_COMPUTABLE.name());
			return out;
		}
		long threshold = probe.reserve() == null ? 0L : probe.reserve();
		int from = probe.months().indexOf(start);
		boolean baselineShort = lowest(probe.baseline(), from) < threshold;

		// 2. 상한 — 시작 달에 그 금액이 통째로 나가면 시작 달 잔액이 기준 밑으로 내려가는 가장 작은 금액.
		//    식은 짐작일 뿐이라 Engine 으로 확인한다. 확인해 보니 지켜지면 두 배씩 늘린다.
		long lo = 0;
		Long hi = null;
		if (search.feasible(1)) {
			lo = 1;
			long guess = Math.max(2, (probe.baseline().get(from) - threshold) / STEP + 1);
			long candidate = Math.min(guess, MAX_UNITS);
			while (hi == null && search.canRun()) {
				Result r = search.run(candidate);
				if (r == null) break;
				if (search.feasible(candidate)) {
					lo = candidate;
					if (candidate >= MAX_UNITS) break;
					candidate = Math.min(candidate * 2, MAX_UNITS);
				} else {
					hi = candidate;
				}
			}
		} else {
			hi = 1L;
		}

		// 3. 이진 탐색. lo 는 지켜짐을, hi 는 모자람을 Engine 으로 확인한 금액이다.
		while (hi != null && hi - lo > 1 && search.canRun()) {
			long mid = lo + (hi - lo) / 2;
			if (search.run(mid) == null) break;
			if (search.feasible(mid)) lo = mid;
			else hi = mid;
		}

		boolean exact = hi != null && hi - lo == 1;
		List<Long> atLimit = lo == 0 ? probe.baseline() : search.results.get(lo).plan();
		int low = from;
		for (int m = from + 1; m < atLimit.size(); m++) {
			if (atLimit.get(m) < atLimit.get(low)) low = m;
		}
		YearMonth firstShort = null;
		if (exact) {
			List<Long> over = search.results.get(hi).plan();
			for (int m = from; m < over.size(); m++) {
				if (over.get(m) < threshold) {
					firstShort = probe.months().get(m);
					break;
				}
			}
		}
		Result shown = lo == 0 ? probe : search.results.get(lo);

		out.put(WhatIfSimulateTool.STATUS, "COMPUTED");
		out.put("startAssumed", startAssumed);
		out.put("durationMonths", shown.durationMonths());
		out.put("durationAssumed", shown.durationAssumed());
		out.put("reserve", probe.reserve());
		out.put("threshold", threshold);
		out.put("step", STEP);
		out.put("limitAmount", lo * STEP);
		out.put("exact", exact);
		out.put("upperBound", hi == null ? null : hi * STEP);
		out.put("baselineShort", baselineShort);
		out.put("months", probe.months().stream().map(YearMonth::toString).toList());
		out.put("baseline", probe.baseline());
		out.put("planAtLimit", atLimit);
		out.put("minimumBalanceAtLimit", atLimit.get(low));
		out.put("minimumMonthAtLimit", probe.months().get(low).toString());
		out.put("firstShortMonthOver", firstShort == null ? null : firstShort.toString());
		out.put("baselineMinimumBalance", probe.baselineRisk().minimumBalance());
		out.put("engineRuns", search.runs);
		out.put("engineVersion", probe.engineVersion());
		return out;
	}

	/** {@code from} 달부터 끝까지의 가장 낮은 값. */
	private static long lowest(List<Long> balances, int from) {
		long min = Long.MAX_VALUE;
		for (int m = Math.max(0, from); m < balances.size(); m++) {
			min = Math.min(min, balances.get(m));
		}
		return min;
	}

	/** 한 질문의 탐색 상태 — 같은 Snapshot, 호출 수·시간 상한, 금액별 결과. */
	private final class Search {

		private final Snapshot snapshot;
		private final String presetId;
		private final String title;
		private final Shape shape;
		private final YearMonth start;
		private final Integer duration;
		private final long deadline;
		private final Map<Long, Result> results = new HashMap<>();
		private int runs;

		Search(Snapshot snapshot, String presetId, String title, Shape shape, YearMonth start, Integer duration,
				long deadline) {
			this.snapshot = snapshot;
			this.presetId = presetId;
			this.title = title;
			this.shape = shape;
			this.start = start;
			this.duration = duration;
			this.deadline = deadline;
		}

		boolean canRun() {
			return runs < maxRuns && nanoClock.getAsLong() < deadline;
		}

		/** 1만원 단위 {@code units} 로 계산한다. 계산하지 못하면 {@code null}. */
		Result run(long units) {
			runs++;
			Result r = preview.compute(snapshot, presetId, title, shape, units * STEP, start, duration);
			if (r.status() != EphemeralPlanPreview.Status.COMPUTED || !r.months().contains(start)) {
				return null;
			}
			results.put(units, r);
			return r;
		}

		/** 계산한 그 금액이 시작 달부터 끝까지 기준을 지키는가. */
		boolean feasible(long units) {
			Result r = results.get(units);
			long threshold = r.reserve() == null ? 0L : r.reserve();
			return lowest(r.plan(), r.months().indexOf(start)) >= threshold;
		}
	}
}
