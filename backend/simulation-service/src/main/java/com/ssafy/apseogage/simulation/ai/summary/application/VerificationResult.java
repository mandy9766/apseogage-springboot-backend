package com.ssafy.apseogage.simulation.ai.summary.application;

import java.util.List;
import java.util.Objects;

/**
 * 교차검증 결과 (AI-15 응답의 {@code verification}).
 *
 * @param checkedFigures  문장에서 뽑아 대조한 숫자 개수. {@code metrics} 개수가 아니다 (Spec E4)
 * @param mismatchCount   확정 수치와 맞지 않은 개수
 * @param mismatchedCodes 어긋난 지표 코드. <b>값은 담지 않는다</b> — 담으면 로그가 곧
 *                        AI 출력 기록이 된다 (Spec 설계 7). 확정 수치에 아예 없는 숫자는
 *                        코드가 없으므로 여기에 남지 않고 개수로만 센다
 */
public record VerificationResult(int checkedFigures, int mismatchCount, List<String> mismatchedCodes) {

	public VerificationResult {
		mismatchedCodes = List.copyOf(Objects.requireNonNullElse(mismatchedCodes, List.of()));
	}

	/**
	 * 통과 여부.
	 *
	 * <p>불일치가 없어야 하고, <b>검증한 숫자가 하나 이상이어야 한다</b> (Spec 설계 2).
	 * 숫자가 없는 문장을 통과시키면 근거 수치가 하나도 없는 문장이 요약으로 나간다.
	 * {@code FR-AI-022} 가 요구하는 것은 "확정 수치를 근거로 한 요약"이고,
	 * 근거가 없으면 요약이 아니다.
	 */
	public boolean passed() {
		return mismatchCount == 0 && checkedFigures > 0;
	}
}
