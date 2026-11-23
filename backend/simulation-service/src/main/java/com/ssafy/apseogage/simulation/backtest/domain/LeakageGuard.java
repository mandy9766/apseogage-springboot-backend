package com.ssafy.apseogage.simulation.backtest.domain;

import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import java.time.LocalDate;
import java.util.List;

/**
 * 미래 데이터 누수 차단 (QA-009 Spec §구현범위 6, FR-BT-004).
 *
 * <p>학습 입력을 만드는 쪽({@code BacktestSeedDataset})이 이미 {@code date <= cutoff} 로
 * 걸러 담지만, <b>그 필터링 자체가 틀렸을 때</b>를 잡는 것이 이 클래스의 존재 이유다 —
 * 필터를 만든 코드와 같은 코드로 다시 확인하면 같은 버그를 공유한다. 별도 단계로 한 번 더
 * 확인해야 "필터가 있다" 는 사실과 "필터가 맞다" 는 사실을 구분해서 검증할 수 있다.
 *
 * <p>검증 구간 데이터가 섞였는데 계산을 계속하면 예측이 정답을 미리 알고 만든 값이 되어
 * 파이프라인 검증 자체가 무의미해진다 — 조용히 계산하지 않고 실행을 실패로 끝낸다.
 */
public final class LeakageGuard {

	private LeakageGuard() {
	}

	/**
	 * @param trainingEntries 학습 입력으로 쓰려는 현금흐름 목록
	 * @param futureLeakageCutoff 이 날짜를 넘는 항목은 검증 구간이다(포함 — 이 날짜까지는 학습)
	 * @throws FutureDataLeakageException 검증 구간 날짜의 항목이 하나라도 있으면
	 */
	public static void assertNoLeakage(List<CashflowEntry> trainingEntries, LocalDate futureLeakageCutoff) {
		for (CashflowEntry entry : trainingEntries) {
			if (entry.date().isAfter(futureLeakageCutoff)) {
				// 날짜만 밝힌다 — 금액·label 은 사용자 응답·로그로 나갈 수 있어 싣지 않는다
				// (NFR-006, NFR-032, CauseAttribution 의 leave-one-out 예외와 같은 원칙).
				throw new FutureDataLeakageException(
						"학습 입력에 검증 구간(cutoff=" + futureLeakageCutoff + " 이후) 날짜의 항목이 있다: "
								+ entry.date());
			}
		}
	}

	/** {@code JobFailure.FUTURE_DATA_LEAKAGE_DETECTED} 로 옮기는 신호. 재시도해도 결과가 같다. */
	public static final class FutureDataLeakageException extends RuntimeException {
		public FutureDataLeakageException(String message) {
			super(message);
		}
	}
}
