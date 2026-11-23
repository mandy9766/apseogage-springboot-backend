package com.ssafy.apseogage.simulation.ai.commercialarea.domain;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * 서울시 상권분석서비스의 {@code 기준_년분기_코드}({@code STDR_YYQU_CD}).
 *
 * <p>{@code 20262} = 2026년 2분기. 원자료가 이 5자리 문자열 하나로 기간을 표현하므로
 * 여기서 시작·종료일로 펼친다 — 답변의 {@code sources[].period} 가 그 값이다
 * ({@code BR-045} "기준 기간 표시").
 *
 * <p><b>문자열 비교가 곧 시간 순서다.</b> 자리수가 고정이고 분기가 1~4 라 사전순과
 * 시간순이 같다. 그래서 인덱스의 {@code base_year_quarter DESC} 가 최신 분기를 준다.
 *
 * @param year    기준 연도
 * @param quarter 기준 분기 (1~4)
 */
public record YearQuarter(int year, int quarter) implements Comparable<YearQuarter> {

	public YearQuarter {
		if (year < 2000 || year > 2999) {
			throw new IllegalArgumentException("기준 연도가 범위를 벗어났다: " + year);
		}
		if (quarter < 1 || quarter > 4) {
			throw new IllegalArgumentException("기준 분기는 1~4 다: " + quarter);
		}
	}

	/**
	 * {@code "20262"} 를 해석한다.
	 *
	 * @return 형식이 아니면 {@code null}. 예외를 던지지 않는 이유는 원자료 한 행이
	 *         깨졌다고 적재 전체를 멈출 이유가 없기 때문이다 — 그 행만 건너뛴다
	 */
	public static YearQuarter parse(String code) {
		if (code == null || code.length() != 5) {
			return null;
		}
		try {
			int year = Integer.parseInt(code.substring(0, 4));
			int quarter = Integer.parseInt(code.substring(4));
			if (quarter < 1 || quarter > 4 || year < 2000 || year > 2999) {
				return null;
			}
			return new YearQuarter(year, quarter);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** 주어진 날짜가 속한 분기. */
	public static YearQuarter of(LocalDate date) {
		return new YearQuarter(date.getYear(), (date.getMonthValue() - 1) / 3 + 1);
	}

	/** 원자료·DB 에 쓰는 5자리 코드. */
	public String code() {
		return "%04d%d".formatted(year, quarter);
	}

	/** {@code 2025년 1분기} — 추세 차트의 x축 라벨. */
	public String koreanLabel() {
		return year + "년 " + quarter + "분기";
	}

	public LocalDate periodFrom() {
		return LocalDate.of(year, (quarter - 1) * 3 + 1, 1);
	}

	public LocalDate periodTo() {
		return YearMonth.of(year, quarter * 3).atEndOfMonth();
	}

	/** 이 분기에 속한 달의 수. 항상 3 이다 — 월평균의 분모로 쓴다. */
	public static final int MONTHS_PER_QUARTER = 3;

	/** {@code other} 가 이 분기보다 몇 분기 뒤인가. 같으면 0, 과거면 음수. */
	public int quartersUntil(YearQuarter other) {
		return (other.year - year) * 4 + (other.quarter - quarter);
	}

	/** {@code month} 가 이 분기 안에 있는가. 파생 지표의 겹치는 달 판정에 쓴다. */
	public boolean contains(YearMonth month) {
		return month.getYear() == year && (month.getMonthValue() - 1) / 3 + 1 == quarter;
	}

	@Override
	public int compareTo(YearQuarter other) {
		return code().compareTo(other.code());
	}
}
