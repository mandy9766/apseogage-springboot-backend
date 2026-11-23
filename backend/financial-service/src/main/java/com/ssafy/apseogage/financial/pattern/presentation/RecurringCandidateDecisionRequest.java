package com.ssafy.apseogage.financial.pattern.presentation;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * {@code REC-02} 요청 본문 ({@code rec.md} §1).
 *
 * <p>{@code status} 만 필수다. 나머지는 {@code PATCH} 의미론대로 <b>보내지 않으면 변경
 * 없음</b>이고, {@code category} 는 {@code MODIFIED} 일 때만 필수다.
 *
 * <p>문자열로 받는 이유: 모르는 enum 값이 오면 Jackson 이 역직렬화 단계에서 터져
 * {@code 400} 이 나가긴 하지만 어느 필드가 문제인지 메시지에 담기지 않는다. 직접 파싱해
 * <i>"후보 상태 값을 확인해 주세요"</i> 를 돌려준다.
 *
 * @param status   {@code CONFIRMED} · {@code MODIFIED} · {@code EXCLUDED}
 * @param category 확정 분류. {@code RecurringCategory} 이름
 * @param amount   확정 금액. <b>원 단위 정수만</b> 받는다 (FR-NORM-003)
 * @param frequency 주기 보정. <b>이번 범위에서 받지 않는다</b> — 저장할 곳이 없어
 *                  받아두면 조용히 버려진다. 값이 오면 거절한다 (Spec §예외 상황)
 * @param endsAt   반복 종료 예정일
 * @param label    사용자 지정 명칭. 컬럼이 {@code VARCHAR(100)} 이라 넘으면 PostgreSQL 이
 *                 {@code 22001} 로 거절하고 {@code 500} 이 나간다 — 여기서 {@code 400} 으로 막는다
 */
public record RecurringCandidateDecisionRequest(
		String status,
		String category,
		@Digits(integer = AMOUNT_MAX_DIGITS, fraction = 0,
				message = "금액은 원 단위 정수로 입력해 주세요.")
		BigDecimal amount,
		Object frequency,
		LocalDate endsAt,
		@Size(max = LABEL_MAX_LENGTH, message = "명칭은 " + LABEL_MAX_LENGTH + "자까지 입력할 수 있습니다.")
		String label) {

	/** {@code recurring_pattern.label} 컬럼 길이 (`V3`). */
	public static final int LABEL_MAX_LENGTH = 100;

	/**
	 * 금액의 최대 자릿수. 18 자리는 언제나 {@code long} 안에 들어간다.
	 *
	 * <p>{@code BigDecimal} 로 받는 이유는 <b>원래 숫자를 보존</b>하기 위해서다.
	 * {@code Long} 으로 선언하면 Jackson 이 {@code 100.9} 를 <b>조용히 100 으로 자르고</b>,
	 * 그 뒤의 어떤 검사도 원래 입력을 볼 수 없다. 자르는 것이 아니라 거절해야 한다.
	 *
	 * <p>{@code spring.jackson.deserialization.accept-float-as-int: false} 도 같은 것을
	 * 막지만 그것만으로는 부족하다 — 그 설정은 Boot 이 만든 {@code ObjectMapper} 에만
	 * 붙고, 다른 경로로 만들어진 매퍼는 여전히 자른다.
	 */
	public static final int AMOUNT_MAX_DIGITS = 18;

	/**
	 * 원 단위 정수로 바꾼다. 검증을 통과했으므로 소수부가 없고 {@code long} 범위 안이다.
	 *
	 * @return 보내지 않았으면 {@code null} — {@code PATCH} 라 "변경 없음" 이다
	 */
	public Long amountInWon() {
		return amount == null ? null : amount.longValueExact();
	}
}
