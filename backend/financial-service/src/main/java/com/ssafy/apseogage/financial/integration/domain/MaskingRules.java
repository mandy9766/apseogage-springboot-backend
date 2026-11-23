package com.ssafy.apseogage.financial.integration.domain;

/**
 * 마스킹 규칙을 <b>한 곳에</b> 둔다 (NFR-006, CLAUDE.md §9).
 *
 * <p>규칙이 여러 곳에 흩어지면 한 곳만 고쳐진다. 근거는
 * {@code docs/integration/field-mapping.md} §6 이고, 실제로 원문이 새지 않는지는
 * {@code MaskingRulesTest} 의 덤프 grep 검증이 확인한다.
 *
 * <p>계좌번호는 <b>뒤 4자리를 남기고</b> 키는 <b>전부 가린다.</b> 계좌번호는 사용자가
 * 어느 계좌인지 화면에서 구분해야 하지만(FR-DATA-001) 키는 식별할 필요가 없기 때문이다.
 */
public final class MaskingRules {

	private static final int KEEP_HEAD = 4;
	private static final int KEEP_TAIL = 4;
	private static final String FULL_MASK = "****";

	private MaskingRules() {
	}

	/**
	 * 계좌번호 → {@code 0016****8792}. 8자 이하면 전부 가린다 —
	 * 앞뒤 4자씩 남기면 원문이 그대로 드러난다.
	 */
	public static String accountNumber(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String digits = raw.trim();
		if (digits.length() <= KEEP_HEAD + KEEP_TAIL) {
			return FULL_MASK;
		}
		int hidden = digits.length() - KEEP_HEAD - KEEP_TAIL;
		return digits.substring(0, KEEP_HEAD) + "*".repeat(hidden) + digits.substring(digits.length() - KEEP_TAIL);
	}

	/** apiKey · userKey · Token · CI. 앞뒤 어느 부분도 남기지 않는다. */
	public static String secret(String raw) {
		return raw == null ? null : FULL_MASK;
	}

	/** 사업자등록번호 {@code 123-45-67890} → {@code 123-**-67890}. */
	public static String businessRegistrationNumber(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String digits = raw.replaceAll("[^0-9]", "");
		if (digits.length() != 10) {
			return FULL_MASK;
		}
		return digits.substring(0, 3) + "-**-" + digits.substring(5);
	}

	/** 연락처 {@code 01012345678} → {@code 010-****-5678}. */
	public static String contact(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String digits = raw.replaceAll("[^0-9]", "");
		if (digits.length() < 8) {
			return FULL_MASK;
		}
		return digits.substring(0, 3) + "-****-" + digits.substring(digits.length() - 4);
	}

	/**
	 * 사람 이름 {@code 김철수} → {@code 김○○}. 첫 글자만 남기고 나머지는 글자 수만큼 {@code ○} 다.
	 *
	 * <p>다른 규칙은 {@code *} 를 쓰는데 이름만 {@code ○} 인 이유는 화면 관례다 — 한국어 UI 는
	 * 이름을 {@code ○} 로 가리고, {@code REC-01} 계약의 예시도 {@code 김○○} 다.
	 *
	 * <p>어디에 쓰는가: 급여성 반복 후보의 상대방({@code FR-NORM-007} 의 수취인)은 사람이다.
	 * 임대료·공과금 같은 나머지 분류의 상대방은 정의상 사업체라 가리지 않는다.
	 *
	 * <p>한 글자 이름은 {@code ○} 하나다 — 첫 글자를 남기면 원문이 그대로 드러난다.
	 */
	public static String personName(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String name = raw.trim();
		if (name.length() == 1) {
			return "○";
		}
		return name.charAt(0) + "○".repeat(name.length() - 1);
	}
}
