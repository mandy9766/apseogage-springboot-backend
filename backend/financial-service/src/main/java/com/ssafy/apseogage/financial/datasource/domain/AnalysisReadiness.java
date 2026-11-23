package com.ssafy.apseogage.financial.datasource.domain;

import java.util.List;
import java.util.Objects;

/**
 * {@code ds.md} DS-01 의 {@code analysisReadiness} — 기준 미래를 만들 수 있는가.
 *
 * <h2>임계값이 계약에 없다</h2>
 * {@code ds.md} 는 이 객체를 <b>필수(O)</b> 로 요구하면서 예시만 주고
 * <b>임계값을 어디에도 적지 않는다.</b> 저장할 컬럼도 없다.
 * 그래서 아래 경계는 <b>우리가 고른 값</b>이다 (open-issues OI-026).
 *
 * <pre>
 *   확보 개월 ≥ 12  → HIGH
 *   확보 개월 3~11  → MEDIUM
 *   확보 개월 &lt;  3  → LOW
 * </pre>
 *
 * <p><b>왜 3과 12인가.</b> 3은 FR-TWIN-008 의 "3개월 미만 자료에서 확정 표현 금지" 에서
 * 그대로 가져왔다 — 요구사항이 이미 그 자리에 경계를 그어 두었으므로 다른 숫자를 쓰면
 * 화면과 Twin 이 서로 다른 기준으로 같은 데이터를 설명하게 된다. 12는 "12개월 최초
 * 보고서·대시보드 비교, 미래 12개월 전망" (연결 기준 §1)이 성립하는 최소치다.
 *
 * <p>기획이 다른 경계를 원하면 {@link #evaluate} 한 곳만 고치면 된다.
 *
 * @param ready 기준 미래를 만들 수 있는가
 * @param missing 누락 데이터 안내. 없으면 빈 배열 (계약이 필수 O 라 null 이 아니다)
 * @param confidenceLevel 신뢰 수준
 * @param reason 신뢰 수준의 근거 문장. 사용자에게 그대로 보인다
 */
public record AnalysisReadiness(
		boolean ready,
		List<String> missing,
		ConfidenceLevel confidenceLevel,
		String reason) {

	/** 확정 표현을 금지하는 경계 (FR-TWIN-008). */
	static final int MEDIUM_FLOOR_MONTHS = 3;

	/** 12개월 비교·전망이 성립하는 경계 (연결 기준 §1). */
	static final int HIGH_FLOOR_MONTHS = 12;

	public AnalysisReadiness {
		Objects.requireNonNull(confidenceLevel, "confidenceLevel");
		Objects.requireNonNull(reason, "reason");
		missing = missing == null ? List.of() : List.copyOf(missing);
	}

	/**
	 * 연결 상태에서 분석 준비도를 판정한다.
	 *
	 * <p>시계를 읽지 않는다 — {@code coveredMonths} 를 인자로 받는다. 도메인이 현재
	 * 시각을 읽으면 어제 통과한 테스트가 오늘 깨진다 (ArchUnit 이 {@code pattern.domain}
	 * 에 거는 규칙과 같은 이유이며, 여기서는 규율로 지킨다).
	 *
	 * @param coveredMonths 실제 확보한 개월 수. 음수는 0으로 본다
	 * @param hasUsableAccount {@code CONNECTED} 또는 {@code PARTIAL} 인 계좌 소스가 있는가.
	 *        계좌가 없으면 현금 잔액 기준선이 없어 기준 미래를 만들 수 없다
	 * @param missing 연결되지 않은 소스 유형의 화면 라벨
	 */
	public static AnalysisReadiness evaluate(long coveredMonths, boolean hasUsableAccount, List<String> missing) {
		long months = Math.max(0, coveredMonths);
		ConfidenceLevel level = level(months);
		List<String> safeMissing = missing == null ? List.of() : List.copyOf(missing);
		return new AnalysisReadiness(hasUsableAccount, safeMissing, level,
				reasonOf(months, hasUsableAccount, level, safeMissing));
	}

	private static ConfidenceLevel level(long months) {
		if (months >= HIGH_FLOOR_MONTHS) {
			return ConfidenceLevel.HIGH;
		}
		if (months >= MEDIUM_FLOOR_MONTHS) {
			return ConfidenceLevel.MEDIUM;
		}
		return ConfidenceLevel.LOW;
	}

	/**
	 * 근거 문장.
	 *
	 * <p>확보 개월 수를 <b>숫자로</b> 넣는다. "자료가 부족합니다" 만으로는 사용자가
	 * 더 기다려야 하는지 다른 소스를 연결해야 하는지 판단할 수 없다.
	 */
	private static String reasonOf(long months, boolean hasUsableAccount,
			ConfidenceLevel level, List<String> missing) {

		if (!hasUsableAccount) {
			return "연결된 사업용 계좌가 없어 분석을 시작할 수 없습니다.";
		}
		String base = switch (level) {
			case HIGH -> "계좌 거래를 %d개월 확보했습니다.".formatted(months);
			case MEDIUM -> "계좌 거래를 %d개월 확보했습니다. 12개월에 못 미쳐 일부 비교는 참고용입니다."
					.formatted(months);
			case LOW -> "계좌 거래가 %d개월뿐입니다. 3개월 미만이라 단정적인 판단에 쓰지 않습니다."
					.formatted(months);
		};
		if (missing.isEmpty()) {
			return base;
		}
		return base + " " + String.join(", ", missing) + " 자료도 없습니다.";
	}
}
