package com.ssafy.apseogage.simulation.optimization.domain;

import java.util.Map;

/**
 * 후보가 무엇을 바꾸는지 한 줄로 적는다 ({@code optimization_candidate.modified_conditions}).
 *
 * <p><b>한 후보를 두 곳이 다르게 설명하지 않게 하려고 여기 모았다.</b> {@code SIM-02} 의
 * {@code improvementSuggestions[].change} 와 {@code AI-06} 의 {@code whatIf} 근거는 같은
 * 후보를 가리킨다 — 문구가 갈라지면 사용자는 서로 다른 제안 두 개로 읽는다
 * ({@code S15P21A308-420} Spec 설계 1).
 *
 * <p><b>Engine 이 저장한 값만 쓴다.</b> AI 가 만들지 않는다 ({@code BR-013}).
 *
 * <p><b>금액을 넣지 않는다.</b> 이 문장은 {@code AI-06} 프롬프트로 그대로 나가고 모델이
 * 인용한다. 확정 수치 목록에 없는 금액이 문장에 섞이면 {@code SummaryVerifier} 가 근거
 * 없는 숫자로 보고 <b>설명 전체를 폐기한다</b> ({@code FR-AI-010}). 그래서 바뀐 카드와
 * 이동 월만 적는다 — 개선 효과 금액은 {@code metrics} 로 따로 싣는다.
 */
public final class CandidateChangeSummary {

	private CandidateChangeSummary() {
	}

	/**
	 * {@code "{카드명} 실행을 {YYYY-MM}로 이동"} — 여러 카드가 바뀌었으면 쉼표로 잇는다.
	 *
	 * @param modifiedConditions 카드 공개 ID → 이동한 월({@code YYYY-MM})
	 * @param titlesByCardId     카드 공개 ID → 카드 제목. 없는 카드는 ID 를 그대로 쓴다 —
	 *                           비워 두면 무엇을 바꾸는 제안인지 알 수 없다
	 * @return 바뀐 것이 없으면 빈 문자열. <b>호출자가 "개선안 없음" 으로 다뤄야 한다</b>
	 */
	public static String of(Map<String, String> modifiedConditions, Map<String, String> titlesByCardId) {
		if (modifiedConditions == null || modifiedConditions.isEmpty()) {
			return "";
		}
		return modifiedConditions.entrySet().stream()
				.map(e -> {
					String title = titlesByCardId == null ? null : titlesByCardId.get(e.getKey());
					return (title != null ? title : e.getKey()) + " 실행을 " + e.getValue() + "로 이동";
				})
				.reduce((a, b) -> a + ", " + b)
				.orElse("");
	}
}
