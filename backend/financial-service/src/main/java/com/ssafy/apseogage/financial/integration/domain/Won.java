package com.ssafy.apseogage.financial.integration.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 금액을 원 단위 정수로 바꾸는 <b>유일한</b> 지점 (FR-NORM-003).
 *
 * <p>제공자가 금액을 Double 이나 String 으로 준다 — SSAFY 의
 * {@code remainingLoanBalance} 는 Double 이고, 마이너스통장 응답(§2.17)은 금액이 전부
 * String 이다. 이 값들이 도메인 안쪽으로 Double 인 채 들어가면 어디선가 더해지는 순간
 * 원 단위가 어긋난다. Adapter 경계에서 즉시 여기를 통과시킨다.
 *
 * <p>반올림은 {@code HALF_UP} 이다 — 제공자의 이자 산출식이 "반올림" 이라고 명시하므로
 * 같은 규칙을 쓴다 (SSAFY 금융망 API 개발 가이드 §2.7.9).
 */
public final class Won {

	private Won() {
	}

	/** Double → 원. 소수부가 실제로 있으면 {@code onFraction} 이 불린다 (값 자체는 넘기지 않는다). */
	public static long fromDouble(double value, Runnable onFraction) {
		// BigDecimal.valueOf(double) 이 아니라 문자열 경유다. 이진 오차를 그대로 들여오지 않는다.
		BigDecimal decimal = new BigDecimal(String.valueOf(value));
		if (decimal.stripTrailingZeros().scale() > 0 && onFraction != null) {
			onFraction.run();
		}
		return decimal.setScale(0, RoundingMode.HALF_UP).longValueExact();
	}

	public static long fromDouble(double value) {
		return fromDouble(value, null);
	}

	/**
	 * 문자열 → 원. 천 단위 구분자와 통화 기호, 괄호 음수 표기를 정리한다.
	 * 소수점이 남아 있으면 반올림하지 않고 <b>예외</b>다 — 정산 파일에서 소수점은
	 * 열을 잘못 잡았다는 신호이지 반올림할 값이 아니다.
	 */
	public static long fromText(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new NumberFormatException("빈 금액");
		}
		String cleaned = raw.trim().replace(",", "").replace("₩", "").replace("원", "").trim();
		boolean negative = cleaned.startsWith("(") && cleaned.endsWith(")");
		if (negative) {
			cleaned = cleaned.substring(1, cleaned.length() - 1);
		}
		if (cleaned.contains(".")) {
			throw new NumberFormatException("금액에 소수점이 있다 — 원 단위 정수가 아니다 (FR-NORM-003)");
		}
		long parsed = Long.parseLong(cleaned);
		return negative ? -parsed : parsed;
	}
}
