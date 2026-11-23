package com.ssafy.apseogage.simulation.ai.summary.application;

import java.util.List;
import java.util.regex.Pattern;

/**
 * AI 가 만든 해석 한계에서 <b>규칙 복창</b>을 걸러낸다 ({@code S15P21A308-456}).
 *
 * <h2>왜 프롬프트만으로는 안 되는가</h2>
 *
 * <p>{@code limitations} 에 프롬프트의 작성 규칙이 그대로 새어 나왔다
 * ({@code S15P21A308-451}). "작성 규칙을 여기에 옮겨 적지 마라" 를 넣어 막았더니
 * <b>표현만 바꿔서 다시 왔다</b> — 금지형("확정 수치에 없는 숫자를 만들지 마라")
 * 대신 자기 행동 보고("계산된 수치 외의 숫자를 사용하지 않았습니다")로.
 *
 * <p>금지 목록을 늘리는 싸움은 끝이 없다. 모델은 매번 한 칸 옆으로 간다.
 * 프롬프트로 한 번, 여기서 한 번 — 두 겹으로 막는다.
 *
 * <h2>무엇을 거르는가</h2>
 *
 * <p>이 필드는 <b>사장님이 읽고 판단에 쓰는 문장</b>이다. "무엇이 없어서 말하지
 * 못했다" 는 쓸모가 있고, "내가 규칙을 지켰다" 는 쓸모가 없다. 뒤엣것만 버린다.
 *
 * <p><b>문장을 고쳐 쓰지 않는다.</b> 버리거나 두거나 둘 중 하나다 — 고쳐 쓰면
 * 그것대로 근거 없는 문장이 된다.
 */
public final class LimitationsFilter {

	/**
	 * 모델이 자기 행동을 보고하는 문장.
	 *
	 * <p>사장님이 읽고 할 수 있는 일이 없다. 실제로 나온 것들:
	 *
	 * <ul>
	 *   <li>"계산된 수치 외의 숫자를 사용하지 않았습니다."
	 *   <li>"미래의 전망을 예측하지 않았습니다."
	 *   <li>"원인이나 개선안을 추측하거나 언급하지 않음"
	 *   <li>"확정 수치·시점에 없는 숫자와 날짜를 만들지 마라."
	 * </ul>
	 *
	 * <p>두 갈래를 본다 — 명령형 어미(규칙을 그대로 옮긴 것)와, 행위 동사에
	 * 부정 어미가 붙은 것(행동 보고).
	 */
	private static final Pattern SELF_REPORT = Pattern.compile(
			// "~하지 마라", "~하지 마십시오", "~하지 않는다" 같은 지시문 복창
			"마라|마십시오|말아야|하지 않는다"
					// "사용하지 않았습니다", "예측하지 않았습니다", "언급하지 않음"
					+ "|(사용|예측|언급|추측|포함|작성|생성|인용|계산)(하지|되지)\\s*(않|못)"
					// "~만 사용했습니다", "~만 인용했습니다"
					+ "|만\\s*(사용|인용)(했|하였)");

	/**
	 * 근거 없이 뭉뚱그린 문장.
	 *
	 * <p>"여러 요소에 따라 달라질 수 있습니다" 는 어떤 답변에도 붙는 말이라
	 * 아무것도 알려 주지 않는다.
	 */
	private static final Pattern PLATITUDE = Pattern.compile(
			"여러 요소|다양한 요인|상황에 따라 다를|참고용으로만|일반적으로");

	private LimitationsFilter() {
	}

	/**
	 * 쓸모 있는 한계만 남긴다.
	 *
	 * @return 걸러낸 목록. 전부 걸러지면 빈 목록 — 억지로 채우지 않는다
	 */
	public static List<String> clean(List<String> limitations) {
		if (limitations == null || limitations.isEmpty()) {
			return List.of();
		}
		return limitations.stream()
				.filter(line -> line != null && !line.isBlank())
				.filter(line -> !SELF_REPORT.matcher(line).find())
				.filter(line -> !PLATITUDE.matcher(line).find())
				.toList();
	}
}
