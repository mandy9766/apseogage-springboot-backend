package com.ssafy.apseogage.simulation.optimization.domain;

/**
 * 추천안이 무엇을 바꾸고 무엇을 그대로 두는지 한 줄로 적는다 ({@code S15P21A308-296}).
 *
 * <p><b>한 후보를 두 곳이 다르게 설명하지 않게 하려고 여기 모았다.</b> {@code OPT-02}
 * 응답의 {@code plans[].changes[].label}·{@code plans[].kept[].label} 과, 같은 후보를 두고
 * {@code AI-005} 가 쓰는 Trade-off 문장의 근거는 같은 것을 가리킨다 — 문구가 갈라지면
 * 사용자는 화면에 보이는 변경과 설명이 말하는 변경을 다른 것으로 읽는다.
 *
 * <p><b>금액을 넣지 않는다.</b> 이 문장은 {@code AI-005} 프롬프트로 그대로 나가고 모델이
 * 인용한다. 확정 수치 목록에 없는 금액이 문장에 섞이면 {@code SummaryVerifier} 가 근거
 * 없는 숫자로 보고 설명을 폐기한다 ({@code FR-AI-010}).
 */
public final class PlanChangeLabels {

	private PlanChangeLabels() {
	}

	/**
	 * {@code "{카드명} 실행 {YYYY-MM}로 배치"}.
	 *
	 * @param cardTitle 카드 제목. 찾지 못했으면 카드 공개 ID 를 그대로 넘긴다 — 비워 두면
	 *                  무엇을 바꾸는 제안인지 알 수 없다
	 * @param month     배치한 월 ({@code YYYY-MM})
	 */
	public static String change(String cardTitle, String month) {
		return cardTitle + " 실행 " + month + "로 배치";
	}

	/**
	 * {@code "{카드명} 유지"} 또는 {@code "{카드명} 유지(잠금)"}.
	 *
	 * <p>잠금 여부를 문구에 남긴다. 잠긴 카드는 탐색이 <b>건드릴 수 없었던</b> 것이지
	 * 건드리지 않기로 고른 것이 아니다 ({@code BR-041}) — 설명이 그 둘을 섞으면
	 * 사용자가 잠금을 풀면 더 나은 안이 있는지 판단할 수 없다.
	 */
	public static String kept(String cardTitle, boolean locked) {
		return cardTitle + (locked ? " 유지(잠금)" : " 유지");
	}
}
