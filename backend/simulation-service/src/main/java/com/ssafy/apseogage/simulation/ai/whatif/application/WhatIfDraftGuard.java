package com.ssafy.apseogage.simulation.ai.whatif.application;

import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.domain.ExtractedFigure;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 가 옮긴 카드 초안에서 <b>사장님이 실제로 말한 값만</b> 남긴다 (FR-SIM-014, FR-AI-002).
 *
 * <p>플래너가 금액·시작 월을 채워 오더라도 그것은 AI 의 출력이다. Engine 입력이 되려면 그 값이
 * 사장님의 말(이번 질문과 앞선 질문)에 그대로 있어야 한다. 없으면 지운다 — 그러면 Tool 이
 * 계산하지 않고 되묻는다. "알바 한 명이면 보통 150만원" 같은 추정이 계산에 들어가는 길을 막는다.
 *
 * <p>빈 값·선언되지 않은 이름도 여기서 지운다. 남겨 두면 {@code ToolCallValidator} 가 질문 전체를
 * {@code 400} 으로 거절한다 — 모델이 모르는 값을 빈 문자열로 채워 보내는 것은 흔하다.
 */
public final class WhatIfDraftGuard {

	static final Pattern YEAR_MONTH = Pattern.compile("(\\d{4})\\s*년\\s*(\\d{1,2})\\s*월");
	static final Pattern MONTH = Pattern.compile("(?<![\\d년])(\\d{1,2})\\s*월");
	static final Pattern ISO_MONTH = Pattern.compile("(\\d{4})-(\\d{1,2})(?!\\d)");

	private final FigureExtractor figures;

	public WhatIfDraftGuard(FigureExtractor figures) {
		this.figures = figures;
	}

	/**
	 * @param parameters AI 가 제안한 파라미터
	 * @param utterances 사장님이 한 말 (이번 질문 + 앞선 질문). 도우미 답변은 넣지 않는다
	 * @param today      오늘이 속한 달 (KST). "다음 달" 을 풀 때 쓴다 — 플래너가 받은 기준일과 같다
	 */
	public Map<String, String> screen(Map<String, String> parameters, List<String> utterances, YearMonth today) {
		Map<String, String> out = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : parameters.entrySet()) {
			String name = entry.getKey();
			String value = entry.getValue() == null ? "" : entry.getValue().trim();
			if (value.isEmpty() || !WhatIfToolSpec.PARAMETERS.contains(name)) {
				continue;
			}
			out.put(name, value);
		}

		String amount = out.get(WhatIfToolSpec.AMOUNT);
		if (amount != null) {
			Long won = parseWon(amount);
			if (won == null || !said(won, utterances)) {
				out.remove(WhatIfToolSpec.AMOUNT);
			} else {
				out.put(WhatIfToolSpec.AMOUNT, Long.toString(won));
			}
		}

		String start = out.get(WhatIfToolSpec.START_MONTH);
		if (start != null) {
			YearMonth month = parseMonth(start);
			if (month == null || !said(month, utterances, today)) {
				out.remove(WhatIfToolSpec.START_MONTH);
			} else {
				out.put(WhatIfToolSpec.START_MONTH, month.toString());
			}
		}

		// 기간도 숫자를 바꾼다. 말하지 않은 기간은 지운다 — 그러면 "12개월 범위 끝까지" 로 계산하고
		// 그 가정을 답변에 밝힌다.
		String duration = out.get(WhatIfToolSpec.DURATION_MONTHS);
		if (duration != null) {
			String digits = duration.replaceAll("[^0-9]", "");
			if (!digits.matches("\\d{1,2}") || !saidDuration(Integer.parseInt(digits), utterances)) {
				out.remove(WhatIfToolSpec.DURATION_MONTHS);
			} else {
				out.put(WhatIfToolSpec.DURATION_MONTHS, digits);
			}
		}
		return out;
	}

	/** "3개월"·"3달"·(12개월이면) "1년"·"일년". */
	static boolean saidDuration(int months, List<String> utterances) {
		Pattern form = Pattern.compile("(?<![\\d.])" + months + "\\s*(?:개월|달)");
		for (String utterance : utterances) {
			if (utterance == null) {
				continue;
			}
			if (form.matcher(utterance).find()) {
				return true;
			}
			if (months == 12 && utterance.replaceAll("\\s+", "").matches(".*(?<![\\d.])(?:1년|일년).*")) {
				return true;
			}
		}
		return false;
	}

	/** {@code "1200000"}·{@code "1,200,000"}·{@code "1200000원"} → 원. 양의 정수가 아니면 {@code null}. */
	static Long parseWon(String raw) {
		String digits = raw.replace(",", "").replace("원", "").trim();
		if (!digits.matches("\\d{1,13}")) {
			return null;
		}
		long won = Long.parseLong(digits);
		return won > 0 ? won : null;
	}

	static YearMonth parseMonth(String raw) {
		try {
			return YearMonth.parse(raw.trim());
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	/**
	 * 그 금액을 사장님이 말했는가.
	 *
	 * <p>"120만원"·"1,200,000원"·"1억 2천"… 표기는 넓게 받되 값은 정확히 같아야 한다. {@code 원} 이
	 * 붙은 표기는 교차검증과 같은 추출기로 읽고, "월 120만" 처럼 {@code 원} 을 빼고 말한 것은
	 * 만·억 단위 표기를 직접 찾는다. 앞에 숫자가 더 붙은 것("1120만")은 같은 값이 아니다.
	 */
	boolean said(long won, List<String> utterances) {
		for (ExtractedFigure figure : figures.extract(utterances)) {
			if (figure.valid() && figure.unit() == MetricUnit.KRW
					&& figure.value().compareTo(BigDecimal.valueOf(won)) == 0) {
				return true;
			}
		}
		List<String> forms = new ArrayList<>();
		forms.add(Long.toString(won));
		if (won % 10_000 == 0) {
			long man = won / 10_000;
			forms.add(man + "만");
			if (man % 1_000 == 0) {
				forms.add(man / 1_000 + "천만");
			}
		}
		if (won % 100_000_000 == 0) {
			forms.add(won / 100_000_000 + "억");
		} else if (won > 100_000_000 && won % 10_000 == 0) {
			long eok = won / 100_000_000;
			long man = (won % 100_000_000) / 10_000;
			forms.add(eok + "억" + man + "만");
			if (man % 1_000 == 0) {
				forms.add(eok + "억" + man / 1_000 + "천");
			}
		}
		for (String utterance : utterances) {
			if (utterance == null) {
				continue;
			}
			String compact = utterance.replace(",", "").replaceAll("\\s+", "");
			for (String form : forms) {
				if (Pattern.compile("(?<![\\d.])" + Pattern.quote(form) + "(?![\\d])").matcher(compact).find()) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * 그 시작 달을 사장님이 말했는가. "12월"·"2026년 12월"·"2026-12" 와, 오늘 기준의 "이번 달"·"다음 달".
	 *
	 * <p>연도를 함께 말했으면 연도까지 맞아야 한다. 연도 없이 달만 말했으면 달만 본다 — 몇 년인지는
	 * 플래너가 오늘 기준으로 푼다. 틀린 연도로 풀어 기준 12개월 밖이 되면 Tool 이 되묻는다.
	 */
	static boolean said(YearMonth month, List<String> utterances, YearMonth today) {
		for (String utterance : utterances) {
			if (utterance == null) {
				continue;
			}
			String compact = utterance.replaceAll("\\s+", "");
			if (compact.contains("다다음달")) {
				if (month.equals(today.plusMonths(2))) return true;
			} else if (compact.contains("다음달") || compact.contains("담달")) {
				if (month.equals(today.plusMonths(1))) return true;
			}
			if ((compact.contains("이번달") || compact.contains("이달")) && month.equals(today)) {
				return true;
			}
			Matcher withYear = YEAR_MONTH.matcher(utterance);
			while (withYear.find()) {
				if (Integer.parseInt(withYear.group(1)) == month.getYear()
						&& Integer.parseInt(withYear.group(2)) == month.getMonthValue()) {
					return true;
				}
			}
			String rest = YEAR_MONTH.matcher(utterance).replaceAll(" ");
			Matcher iso = ISO_MONTH.matcher(rest);
			while (iso.find()) {
				if (Integer.parseInt(iso.group(1)) == month.getYear()
						&& Integer.parseInt(iso.group(2)) == month.getMonthValue()) {
					return true;
				}
			}
			rest = ISO_MONTH.matcher(rest).replaceAll(" ");
			Matcher bare = MONTH.matcher(rest);
			while (bare.find()) {
				if (Integer.parseInt(bare.group(1)) == month.getMonthValue()) {
					return true;
				}
			}
		}
		return false;
	}
}
