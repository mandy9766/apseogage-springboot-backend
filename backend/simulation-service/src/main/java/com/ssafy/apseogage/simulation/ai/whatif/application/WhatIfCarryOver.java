package com.ssafy.apseogage.simulation.ai.whatif.application;

import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.domain.ExtractedFigure;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 가드를 거친 초안에 빠진 값을 <b>사장님이 앞서 한 말</b>에서 서버가 채운다 (Spec 2026-09-26-chat-demo-polish-2 1).
 *
 * <p>"12월에 알바 뽑으면?" → 금액 되묻기 → "월 120만원이면?" 에서 플래너가 앞 턴의 시작 달을 빠뜨리면 다시
 * 시작 달을 묻게 된다. LLM 의 이어받기에 기대지 않고, 가드가 받아 주는 표기만 결정적으로 읽어 채운다 —
 * 채운 값도 가드를 다시 거친다. 대화는 저장하지 않는다. 요청에 실린 이력만 쓴다 (FR-AI-021).
 *
 * <p>가장 최근 말이 이긴다. 한 말에 같은 항목의 값이 둘 이상이면("12월이나 1월") 짐작하지 않고 채우지 않는다.
 */
final class WhatIfCarryOver {

	/** 한도 찾기에서 무엇의 한도인지 특정되지 않았을 때 플래너가 넣는 이름. */
	static final String DEFAULT_LIMIT_TITLE = "매달 더 쓰는 돈";

	/** 사장님 말의 낱말 → 프리셋. 초안에 무엇이 빠졌을 때만 쓴다. */
	private static final Map<String, String> PRESET_WORDS = new LinkedHashMap<>();

	/** 사장님 말의 낱말 → 한도 찾기 카드 이름 (Spec 4 — "매달 더 쓰는 돈" 은 기본 이름일 뿐이다). */
	private static final Map<String, String> LIMIT_TITLE_WORDS = new LinkedHashMap<>();

	static {
		PRESET_WORDS.put("알바", "hire-part-timer");
		PRESET_WORDS.put("아르바이트", "hire-part-timer");
		PRESET_WORDS.put("직원", "hire-staff");
		PRESET_WORDS.put("커피머신", "buy-coffee-machine");
		PRESET_WORDS.put("장비구매", "buy-coffee-machine");
		PRESET_WORDS.put("인테리어", "interior-renovation");
		PRESET_WORDS.put("광고", "run-ads");
		PRESET_WORDS.put("렌탈", "rent-equipment");
		for (String word : List.of("인건비", "직원", "알바", "아르바이트", "월급", "급여")) {
			LIMIT_TITLE_WORDS.put(word, "인건비 증가");
		}
		for (String word : List.of("임대료", "월세")) {
			LIMIT_TITLE_WORDS.put(word, "임대료 증가");
		}
		for (String word : List.of("재료비", "식자재", "원재료")) {
			LIMIT_TITLE_WORDS.put(word, "재료비 증가");
		}
	}

	private static final Pattern MAN = Pattern.compile("(?<![\\d.억])(\\d{1,6})(천만|만)");
	private static final Pattern EOK = Pattern.compile("(?<![\\d.])(\\d{1,4})억(?!\\d)");
	private static final Pattern EOK_AND = Pattern.compile("(?<![\\d.])(\\d{1,4})억(\\d{1,4})(천만?|만)");
	private static final Pattern DURATION = Pattern.compile("(?<![\\d.])(\\d{1,2})\\s*(?:개월|달)");

	private final WhatIfDraftGuard guard;
	private final FigureExtractor figures;

	WhatIfCarryOver(WhatIfDraftGuard guard, FigureExtractor figures) {
		this.guard = guard;
		this.figures = figures;
	}

	/**
	 * @param params     가드를 거친 초안
	 * @param newestFirst 사장님 말. 이번 질문이 맨 앞이고 앞선 질문이 최근 것부터 뒤따른다
	 */
	Map<String, String> fill(ToolCode tool, Map<String, String> params, List<String> newestFirst, YearMonth today) {
		Map<String, String> out = new LinkedHashMap<>(params);
		if (tool == ToolCode.WHAT_IF_LIMIT) {
			nameLimit(out, newestFirst);
		} else if (!out.containsKey(WhatIfToolSpec.PRESET_ID) && !out.containsKey(WhatIfToolSpec.TITLE)) {
			latest(newestFirst, u -> words(u, PRESET_WORDS)).ifPresent(id -> out.put(WhatIfToolSpec.PRESET_ID, id));
		}
		// 한도 찾기는 금액을, 시작 달 비교는 시작 달을 서버가 찾는다 — 채우지 않는다.
		if (tool != ToolCode.WHAT_IF_LIMIT && !out.containsKey(WhatIfToolSpec.AMOUNT)) {
			latest(newestFirst, this::amounts).ifPresent(won -> out.put(WhatIfToolSpec.AMOUNT, Long.toString(won)));
		}
		if (tool != ToolCode.WHAT_IF_BEST_START && !out.containsKey(WhatIfToolSpec.START_MONTH)) {
			latest(newestFirst, u -> months(u, today))
					.ifPresent(month -> out.put(WhatIfToolSpec.START_MONTH, month.toString()));
		}
		if (!out.containsKey(WhatIfToolSpec.DURATION_MONTHS)) {
			latest(newestFirst, WhatIfCarryOver::durations)
					.ifPresent(months -> out.put(WhatIfToolSpec.DURATION_MONTHS, Integer.toString(months)));
		}
		return out;
	}

	/** 프리셋이 없고 이름이 없거나 기본 이름이면 사장님 말로 이름을 짓는다. */
	private static void nameLimit(Map<String, String> out, List<String> newestFirst) {
		if (out.containsKey(WhatIfToolSpec.PRESET_ID)) {
			return;
		}
		String title = out.get(WhatIfToolSpec.TITLE);
		if (title != null && !title.equals(DEFAULT_LIMIT_TITLE)) {
			return;
		}
		latest(newestFirst, u -> words(u, LIMIT_TITLE_WORDS)).ifPresent(named -> {
			out.put(WhatIfToolSpec.TITLE, named);
			out.putIfAbsent(WhatIfToolSpec.FLOW, "MONTHLY_EXPENSE");
		});
	}

	/** 값이 있는 가장 최근 말의 값. 그 말에 값이 둘 이상이면 비어 있다 — 더 옛말로 넘어가지 않는다. */
	private static <T> Optional<T> latest(List<String> newestFirst, Function<String, Set<T>> read) {
		for (String utterance : newestFirst) {
			if (utterance == null || utterance.isBlank()) {
				continue;
			}
			Set<T> found = read.apply(utterance);
			if (!found.isEmpty()) {
				return found.size() == 1 ? Optional.of(found.iterator().next()) : Optional.empty();
			}
		}
		return Optional.empty();
	}

	private static Set<String> words(String utterance, Map<String, String> dictionary) {
		String compact = utterance.replaceAll("\\s+", "");
		Set<String> out = new LinkedHashSet<>();
		dictionary.forEach((word, value) -> {
			if (compact.contains(word)) out.add(value);
		});
		return out;
	}

	/** 금액 — "120만원"·"월 120만"·"1,200,000원"·"1억 2천만". 가드가 같은 말에서 받아 주는 값만 남긴다. */
	Set<Long> amounts(String utterance) {
		Set<Long> candidates = new LinkedHashSet<>();
		for (ExtractedFigure figure : figures.extract(List.of(utterance))) {
			if (figure.valid() && figure.unit() == MetricUnit.KRW && figure.value().signum() > 0
					&& figure.value().stripTrailingZeros().scale() <= 0) {
				candidates.add(figure.value().longValue());
			}
		}
		String compact = utterance.replace(",", "").replaceAll("\\s+", "");
		Matcher m = MAN.matcher(compact);
		while (m.find()) {
			candidates.add(Long.parseLong(m.group(1)) * ("천만".equals(m.group(2)) ? 10_000_000L : 10_000L));
		}
		m = EOK.matcher(compact);
		while (m.find()) {
			candidates.add(Long.parseLong(m.group(1)) * 100_000_000L);
		}
		m = EOK_AND.matcher(compact);
		while (m.find()) {
			long rest = Long.parseLong(m.group(2)) * ("만".equals(m.group(3)) ? 10_000L : 10_000_000L);
			candidates.add(Long.parseLong(m.group(1)) * 100_000_000L + rest);
		}
		candidates.removeIf(won -> won <= 0 || won > 999_999_999_999L || !guard.said(won, List.of(utterance)));
		return candidates;
	}

	/** 시작 달 — 가드와 같은 표기. 연도 없이 말한 달은 오늘 이후 처음 오는 그 달이다. */
	static Set<YearMonth> months(String utterance, YearMonth today) {
		Set<YearMonth> out = new LinkedHashSet<>();
		String compact = utterance.replaceAll("\\s+", "");
		if (compact.contains("다다음달")) {
			out.add(today.plusMonths(2));
		} else if (compact.contains("다음달") || compact.contains("담달")) {
			out.add(today.plusMonths(1));
		}
		if (compact.contains("이번달") || compact.contains("이달")) {
			out.add(today);
		}
		Matcher withYear = WhatIfDraftGuard.YEAR_MONTH.matcher(utterance);
		while (withYear.find()) {
			add(out, Integer.parseInt(withYear.group(1)), Integer.parseInt(withYear.group(2)));
		}
		String rest = WhatIfDraftGuard.YEAR_MONTH.matcher(utterance).replaceAll(" ");
		Matcher iso = WhatIfDraftGuard.ISO_MONTH.matcher(rest);
		while (iso.find()) {
			add(out, Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)));
		}
		rest = WhatIfDraftGuard.ISO_MONTH.matcher(rest).replaceAll(" ");
		Matcher bare = WhatIfDraftGuard.MONTH.matcher(rest);
		while (bare.find()) {
			int month = Integer.parseInt(bare.group(1));
			if (month >= 1 && month <= 12) {
				YearMonth thisYear = YearMonth.of(today.getYear(), month);
				out.add(thisYear.isBefore(today) ? thisYear.plusYears(1) : thisYear);
			}
		}
		out.removeIf(month -> !WhatIfDraftGuard.said(month, List.of(utterance), today));
		return out;
	}

	private static void add(Set<YearMonth> out, int year, int month) {
		if (month >= 1 && month <= 12) {
			out.add(YearMonth.of(year, month));
		}
	}

	/** 기간 — "3개월"·"3달"·"1년". 1~12개월만. "1년 뒤 잔액" 의 1년은 기간이 아니다. */
	static Set<Integer> durations(String raw) {
		String utterance = raw.replaceAll("(?:1|일)\\s*년\\s*(?:뒤|후)", " ");
		Set<Integer> out = new LinkedHashSet<>();
		Matcher m = DURATION.matcher(utterance);
		while (m.find()) {
			int months = Integer.parseInt(m.group(1));
			if (months >= 1 && months <= 12) out.add(months);
		}
		if (utterance.replaceAll("\\s+", "").matches(".*(?<![\\d.])(?:1년|일년).*")) {
			out.add(12);
		}
		return out;
	}
}
