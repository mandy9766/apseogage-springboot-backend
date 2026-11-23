package com.ssafy.apseogage.simulation.ai.summary.application;

import com.ssafy.apseogage.simulation.ai.summary.domain.ExtractedDate;
import com.ssafy.apseogage.simulation.ai.summary.domain.ExtractedFigure;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * AI 가 만든 문장에서 검증할 숫자를 뽑는다 (Spec 설계 4).
 *
 * <p><b>표기 변형은 받아들이고 값은 관용하지 않는다.</b> {@code 1,240,000원} 과
 * {@code 124만원} 은 같은 값이므로 둘 다 통과해야 한다. 그러나 {@code 1,238,000} 인데
 * {@code 124만원} 이라고 쓴 것은 통과하면 안 된다 — 반올림 표기를 허용하면
 * 사용자가 본 숫자와 실제 값이 달라진다.
 *
 * <p><b>파싱 실패는 안전한 실패가 아니다.</b> 뽑지 못한 숫자는 검증을 비켜가는 것이 아니라
 * 값이 어긋난 것으로 계산되어 정상 요약을 폐기시킨다 (오탐). 그래서 한국어 금액 표기를
 * 넓게 받아들인다 — 오탐은 사용자에게 "요약을 표시하지 않습니다"로 보이고,
 * 그게 반복되면 이 기능 자체가 쓸모없어진다.
 */
@Component
public class FigureExtractor {

	/**
	 * 금액. {@code 원} 으로 끝나는 것만 금액으로 본다.
	 *
	 * <p>단위 없는 숫자를 금액으로 추정하지 않는다. "3개월", "2건" 같은 값을 금액으로
	 * 오인하면 정상 요약이 폐기된다.
	 *
	 * <p><b>복합 표기를 지원한다.</b> {@code 1억 2,000만원} = 120,000,000.
	 * 한국어 금융 문장에서 흔한 표기이고, 못 읽으면 오탐이 된다.
	 *
	 * <p>그룹: 1=부호, 2=억 자리, 3=만 자리, 4=원 자리. 2~4 가 모두 없으면 금액이 아니다
	 * (그냥 "원" 이라는 글자다).
	 */
	// 후보 전체를 먼저 소비한다. 잘못된 표기의 뒷부분만 재검색해 정상 값으로 읽지 않는다.
	private static final Pattern MONEY_CANDIDATE = Pattern.compile(
			"(?:[+\\-−\\d]|\\.(?=\\d))[\\d.,+\\-−\\s억만]*원");
	private static final String DECIMAL = "(?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d+)?";
	private static final Pattern MONEY = Pattern.compile(
			"([+\\-−]?)\\s*(?:(" + DECIMAL + ")\\s*억\\s*)?"
					+ "(?:(" + DECIMAL + ")\\s*만\\s*)?(?:(" + DECIMAL + ")\\s*)?원");

	/**
	 * 백분율. 퍼센트포인트({@code %p})도 같은 패턴으로 잡는다.
	 *
	 * <p>{@code %p} 는 두 비율의 차이라 확정 수치 목록에 그 값이 직접 있어야 한다 —
	 * 없으면 폐기된다. 이게 맞다: "4.2%p 올랐다"는 주장은 그 차이를 근거로 갖고 있어야 한다.
	 */
	private static final Pattern PERCENT = Pattern.compile("([+-]?\\d+(?:\\.\\d+)?)\\s*%p?");

	/**
	 * 날짜. <b>일수({@code 일})보다 먼저 뽑아 지운다.</b>
	 *
	 * <p>"9월 10일" 의 {@code 10일} 이 일수로 잡히면 확정 수치에 없어서
	 * 정상 답변이 폐기된다 (오탐). 순서가 정확성을 결정한다.
	 *
	 * <p>세 표기를 받는다.
	 * <ul>
	 *   <li>{@code 2026-09-10} — 계약이 쓰는 ISO 표기
	 *   <li>{@code 2026년 9월 10일}
	 *   <li>{@code 9월 10일} — 연도 없는 자연스러운 한국어. 월·일만 대조한다
	 * </ul>
	 */
	private static final Pattern ISO_DATE = Pattern.compile(
			"(\\d{4})-(\\d{1,2})-(\\d{1,2})");

	private static final Pattern KOREAN_DATE = Pattern.compile(
			"(?:(\\d{4})\\s*년\\s*)?(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");

	/**
	 * 일(日)을 밝히지 않은 월 단위 언급.
	 *
	 * <p><b>이것을 뽑지 않으면 검증 구멍이 된다.</b> "2027년 3월에 예비비가 바닥납니다"
	 * 가 날짜로 인식되지 않아 <b>대조도 거절도 되지 않고 통과</b>했다 — 확정 시점이
	 * 2026-12-01 이어도 잡히지 않았다. 같은 거짓말을 일까지 붙여 말하면 잡혔다.
	 *
	 * <p>온전한 날짜를 먼저 뽑아 지운 <b>뒤에</b> 적용한다 — 그러지 않으면
	 * "2026년 12월 1일" 의 앞부분만 잘라 먹는다.
	 */
	private static final Pattern KOREAN_MONTH = Pattern.compile(
			"(?:(\\d{4})\\s*년\\s*)?(\\d{1,2})\\s*월");

	/** {@code 2026-12} 처럼 쓴 월. 뒤에 일이 붙으면 온전한 날짜라 여기 걸리지 않는다. */
	private static final Pattern ISO_MONTH = Pattern.compile("(\\d{4})-(\\d{1,2})(?!-?\\d)");

	/** 건수. */
	private static final Pattern COUNT = Pattern.compile("([+-]?[\\d,]+)\\s*건");

	/** 일수. */
	private static final Pattern DAYS = Pattern.compile("([+-]?[\\d,]+)\\s*일");

	private static final BigDecimal EOK = BigDecimal.valueOf(100_000_000L);
	private static final BigDecimal MAN = BigDecimal.valueOf(10_000L);

	/**
	 * 문장 목록에서 숫자를 모두 뽑는다.
	 *
	 * <p>중복을 제거하지 않는다. 같은 값을 두 번 말했으면 두 번 검증한다 —
	 * {@code checkedFigures} 가 실제로 검증한 횟수를 뜻해야 한다 (Spec E4).
	 */
	public List<ExtractedFigure> extract(List<String> sentences) {
		List<ExtractedFigure> figures = new ArrayList<>();
		for (String sentence : sentences) {
			if (sentence == null || sentence.isBlank()) {
				continue;
			}
			// 순서가 정확성을 결정한다.
			//   1. 금액 — "8,262,000원" 의 숫자가 다른 단위로 잡히면 안 된다
			//   2. 날짜 — "9월 10일" 의 10일이 일수로 잡히면 정상 답변이 폐기된다
			//   3. 나머지
			// 뽑은 구간을 공백으로 덮어 같은 숫자를 두 번 세지 않는다.
			String rest = collectMoney(sentence, figures);
			rest = eraseDates(rest);
			rest = collect(rest, PERCENT, figures, MetricUnit.PERCENT);
			rest = collect(rest, COUNT, figures, MetricUnit.COUNT);
			collect(rest, DAYS, figures, MetricUnit.DAYS);
		}
		return List.copyOf(figures);
	}

	/** 금액을 뽑는다. 억·만·원 자리를 합산한다. */
	private static String collectMoney(String sentence, List<ExtractedFigure> sink) {
		Matcher candidate = MONEY_CANDIDATE.matcher(sentence);
		StringBuilder rest = new StringBuilder(sentence);
		while (candidate.find()) {
			String raw = candidate.group().trim();
			Matcher m = MONEY.matcher(raw);
			BigDecimal value = m.matches()
					? parseAmount(m.group(1), m.group(2), m.group(3), m.group(4)) : null;
			if (value != null) {
				sink.add(new ExtractedFigure(raw, value, MetricUnit.KRW));
			} else {
				sink.add(ExtractedFigure.invalidMoney(raw));
			}
			erase(rest, candidate.start(), candidate.end());
		}
		return rest.toString();
	}

	/**
	 * 억·만·원 자리를 합산한다.
	 *
	 * <p>세 자리가 모두 없으면 금액이 아니므로 null 을 돌려준다.
	 */
	private static BigDecimal parseAmount(String sign, String eok, String man, String won) {
		if (eok == null && man == null && won == null) {
			return null;
		}
		try {
			BigDecimal total = BigDecimal.ZERO;
			if (eok != null) {
				total = total.add(digits(eok).multiply(EOK));
			}
			if (man != null) {
				total = total.add(digits(man).multiply(MAN));
			}
			if (won != null) {
				total = total.add(digits(won));
			}
			return "-".equals(sign) || "−".equals(sign) ? total.negate() : total;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static BigDecimal digits(String raw) {
		return new BigDecimal(raw.replace(",", ""));
	}

	/** 단일 그룹 패턴을 뽑아 담고, 뽑은 구간을 지운 문장을 돌려준다. */
	private static String collect(
			String sentence, Pattern pattern, List<ExtractedFigure> sink, MetricUnit unit) {

		Matcher m = pattern.matcher(sentence);
		StringBuilder rest = new StringBuilder(sentence);
		while (m.find()) {
			try {
				sink.add(new ExtractedFigure(m.group().trim(), digits(m.group(1)), unit));
				erase(rest, m.start(), m.end());
			} catch (NumberFormatException e) {
				// 자릿수 초과 등. 확정 수치와 비교할 의미가 없다.
			}
		}
		return rest.toString();
	}

	/**
	 * 문장 목록에서 날짜 언급을 모두 뽑는다.
	 *
	 * <p>{@link #extract} 와 따로 부른다 — 숫자와 날짜는 대조 대상이 다르다
	 * (확정 수치 vs 확정 시점).
	 */
	public List<ExtractedDate> extractDates(List<String> sentences) {
		List<ExtractedDate> dates = new ArrayList<>();
		for (String sentence : sentences) {
			if (sentence == null || sentence.isBlank()) {
				continue;
			}
			collectDates(sentence, dates);
		}
		return List.copyOf(dates);
	}

	/** 날짜 구간을 공백으로 덮은 문장을 돌려준다. 숫자 추출이 오인하지 않게 한다. */
	private static String eraseDates(String sentence) {
		StringBuilder rest = new StringBuilder(sentence);
		for (Pattern pattern : new Pattern[] {ISO_DATE, KOREAN_DATE, ISO_MONTH, KOREAN_MONTH}) {
			Matcher m = pattern.matcher(rest.toString());
			while (m.find()) {
				erase(rest, m.start(), m.end());
			}
		}
		return rest.toString();
	}

	/** ISO 표기를 먼저 뽑고, 남은 부분에서 한국어 표기를 뽑는다. */
	private static void collectDates(String sentence, List<ExtractedDate> sink) {
		StringBuilder rest = new StringBuilder(sentence);

		Matcher iso = ISO_DATE.matcher(sentence);
		while (iso.find()) {
			add(sink, iso.group().trim(),
					Integer.valueOf(iso.group(1)),
					Integer.parseInt(iso.group(2)),
					Integer.parseInt(iso.group(3)));
			erase(rest, iso.start(), iso.end());
		}

		StringBuilder afterKo = new StringBuilder(rest.toString());
		Matcher ko = KOREAN_DATE.matcher(rest.toString());
		while (ko.find()) {
			Integer year = ko.group(1) == null ? null : Integer.valueOf(ko.group(1));
			add(sink, ko.group().trim(), year,
					Integer.parseInt(ko.group(2)),
					Integer.parseInt(ko.group(3)));
			erase(afterKo, ko.start(), ko.end());
		}

		// 온전한 날짜를 모두 지운 뒤에 남은 월 단위 언급을 뽑는다.
		StringBuilder afterIso = new StringBuilder(afterKo.toString());
		Matcher isoMonth = ISO_MONTH.matcher(afterKo.toString());
		while (isoMonth.find()) {
			add(sink, isoMonth.group().trim(), Integer.valueOf(isoMonth.group(1)),
					Integer.parseInt(isoMonth.group(2)), null);
			erase(afterIso, isoMonth.start(), isoMonth.end());
		}

		Matcher koMonth = KOREAN_MONTH.matcher(afterIso.toString());
		while (koMonth.find()) {
			Integer year = koMonth.group(1) == null ? null : Integer.valueOf(koMonth.group(1));
			add(sink, koMonth.group().trim(), year, Integer.parseInt(koMonth.group(2)), null);
		}
	}

	/**
	 * 범위를 벗어난 표기는 담지 않는다.
	 *
	 * <p>{@code 13월 40일} 은 애초에 날짜가 아니다. 여기서 예외를 던지면 검증 자체가
	 * 실패해 "AI 응답을 판정할 수 없다"가 된다 — 그건 폐기보다 나쁘다.
	 */
	private static void add(
			List<ExtractedDate> sink, String raw, Integer year, int month, Integer day) {

		try {
			sink.add(new ExtractedDate(raw, year, month, day));
		} catch (IllegalArgumentException e) {
			// 날짜가 아니다. 무시한다.
		}
	}

	/** 뽑은 구간을 같은 길이의 공백으로 덮는다. 인덱스가 밀리지 않는다. */
	private static void erase(StringBuilder target, int start, int end) {
		for (int i = start; i < end; i++) {
			target.setCharAt(i, ' ');
		}
	}
}
