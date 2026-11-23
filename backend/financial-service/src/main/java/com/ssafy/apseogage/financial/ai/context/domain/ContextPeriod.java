package com.ssafy.apseogage.financial.ai.context.domain;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * {@code FIN-I02} 의 조회 기간. <b>스스로 검증한다.</b>
 *
 * <p><b>LLM 이 이 값을 고른다.</b> 그래서 규칙이 한 곳에만 있어야 한다 — 조회 계층에만
 * 두면 HTTP 경계에서 검증을 우회하는 경로가 생기고, 두 곳에 두면 언젠가 한쪽만 고쳐진다.
 * 이 타입을 만들 수 있었다는 사실 자체가 기간이 유효하다는 증거다.
 *
 * @param from 시작일 (포함)
 * @param to   종료일 (포함)
 */
public record ContextPeriod(LocalDate from, LocalDate to) {

	/** 계약이 정한 상한. 상한이 없으면 모델이 전체 이력을 요청해 조회가 예산을 넘긴다. */
	public static final int MAX_MONTHS = 12;

	public ContextPeriod {
		if (from == null || to == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "조회 기간을 확인해 주세요.");
		}
		if (from.isAfter(to)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"조회 시작일이 종료일보다 늦습니다.");
		}
		long months = ChronoUnit.MONTHS.between(YearMonth.from(from), YearMonth.from(to)) + 1;
		if (months > MAX_MONTHS) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"한 번에 조회할 수 있는 기간은 " + MAX_MONTHS + "개월까지입니다.");
		}
	}

	/**
	 * {@code ISO_DATE} 두 개를 기간으로 만든다.
	 *
	 * <p>형식 오류를 그대로 흘리면 {@code 500} 이 나간다. LLM 이 고른 값이라 형식이
	 * 틀릴 수 있으므로 {@code 400} 으로 판정한다.
	 */
	public static ContextPeriod parse(String from, String to) {
		return new ContextPeriod(parseDate(from), parseDate(to));
	}

	private static LocalDate parseDate(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "조회 기간을 확인해 주세요.");
		}
		try {
			return LocalDate.parse(raw.trim());
		} catch (DateTimeParseException e) {
			// 입력값을 메시지에 담지 않는다 — 그대로 화면·로그로 흘러간다.
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"조회 기간의 형식을 확인해 주세요. (YYYY-MM-DD)");
		}
	}
}
