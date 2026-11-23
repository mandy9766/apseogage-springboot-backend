package com.ssafy.apseogage.simulation.ai.summary.domain;

import java.util.Objects;

/**
 * AI 문장에서 뽑아낸 날짜 언급 하나.
 *
 * <p>연도를 쓰지 않은 표기("9월 10일")가 흔하므로 <b>연·월·일을 따로 들고 있는다.</b>
 * 연도가 없으면 {@code year} 가 {@code null} 이고, 확정 시점과 대조할 때
 * <b>월·일만 비교</b>한다 — 연도를 임의로 채워 넣으면 없는 근거를 만드는 것이다.
 *
 * @param raw   문장에 있던 원래 표기. 진단용이며 로그에 남기지 않는다
 * @param year  연도. 표기에 없으면 {@code null}
 * @param month 월
 * @param day   일
 */
public record ExtractedDate(String raw, Integer year, int month, Integer day) {

	public ExtractedDate {
		Objects.requireNonNull(raw, "raw");
		if (month < 1 || month > 12) {
			throw new IllegalArgumentException("월 범위를 벗어났다");
		}
		if (day != null && (day < 1 || day > 31)) {
			throw new IllegalArgumentException("일 범위를 벗어났다");
		}
	}

	/** 달까지만 밝힌 언급인가. */
	public boolean monthOnly() {
		return day == null;
	}

	/**
	 * 확정 시점과 같은 날인지.
	 *
	 * <p>연도가 표기에 없으면 월·일만 본다. 연도까지 요구하면 "9월 10일" 이라는
	 * 자연스러운 한국어 표기가 전부 폐기된다 (오탐).
	 *
	 * <p>연도가 있으면 연도까지 본다 — "2025년 9월 10일" 은 다른 날이다.
	 */
	public boolean matches(java.time.LocalDate confirmed) {
		if (confirmed == null) {
			return false;
		}
		if (confirmed.getMonthValue() != month) {
			return false;
		}
		// 일(日)을 밝히지 않았으면 그 달 안이면 맞다 — "2026년 12월에 부족해집니다" 는
		// 확정 시점이 12월 어느 날이든 참이다.
		if (day != null && confirmed.getDayOfMonth() != day.intValue()) {
			return false;
		}
		return year == null || year == confirmed.getYear();
	}
}
