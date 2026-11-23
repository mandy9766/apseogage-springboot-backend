package com.ssafy.apseogage.simulation.reevaluation.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * ACTIVE 자동 재평가의 위험도 변화 (BE-041 §구현범위 7, Spec 2026-09-14-be041-active-auto-reevaluation).
 *
 * <p>계약은 {@code docs/event-contract.md} §{@code SCENARIO_RISK_CHANGED} payload 다 (OQ-048).
 * 세 지표 — 판정 · 최저 월말 잔액 · 돈이 마르는 달 — 의 전후 값만 담는다.
 *
 * <p><b>{@code severity} 를 만들지 않는다.</b> 심각도 임계값은 {@code FR-ALERT-010} 으로
 * Notification 소유이고 사용자가 바꿀 수 있다({@code FR-ALERT-008}). 여기서 미리 박아 보내면
 * 임계값을 바꿔도 반영되지 않는다 — 원본 전후 값만 보내고 심각도는 소비자가 판정한다.
 *
 * <p><b>{@code changeReason} 을 만들지 않는다.</b> 왜 Twin 이 바뀌었는지는 Financial 이 안다.
 * {@code FINANCIAL_TWIN_UPDATED} 에서 받은 값을 그대로 넘긴다.
 *
 * <p>프레임워크에 의존하지 않는다 — 비교 규칙만 담은 순수 도메인이다.
 */
public record ScenarioRiskChange(Metrics before, Metrics after) {

	public ScenarioRiskChange {
		Objects.requireNonNull(before, "before");
		Objects.requireNonNull(after, "after");
	}

	/**
	 * 한 시점의 위험 지표. {@code simulation_result} 한 행에서 뽑는다.
	 *
	 * @param resultId {@code simulation_result.public_id}
	 * @param verdict {@code simulation_result.risk_verdict} <b>저장된 값 그대로</b>다.
	 *     <b>주의</b> — {@code event-contract.md} 표와 {@code ERD.sql:2087} COMMENT 는
	 *     {@code SAFE/WARNING/RISK} 라고 적었지만 구현({@code SimulationResult.from})이 실제로 쓰는
	 *     값은 {@code SAFE/RESERVE_BREACH/CASH_GAP} 이다. 임의 매핑을 만들면 Cash Gap 과
	 *     최소 유지 잔액 위반을 구분할 수 없게 되고(BR-005·BR-006 은 독립이다) Spec 에 없는 의미를
	 *     새로 정의하는 것이라, 계약이 명시한 <b>출처</b>(이 컬럼)에 충실하게 그대로 싣는다.
	 *     값 집합 불일치는 팀 확인 대상이다
	 * @param minimumMonthEndBalance 12개월 중 가장 적은 월말 잔액(원). 전환 전 행은 {@code null}
	 * @param cashGap 돈이 처음 마르는 달. 없으면 {@code null}
	 */
	public record Metrics(String resultId, String verdict, Long minimumMonthEndBalance, YearMonth cashGap) {

		/** {@code first_cash_gap_month} 는 {@code DATE} 라 월로 줄인다 — 계약의 {@code YYYY-MM} 이다. */
		public static Metrics of(String resultId, String verdict, Long minimumMonthEndBalance,
				LocalDate firstCashGapMonth) {
			return new Metrics(resultId, verdict, minimumMonthEndBalance,
					firstCashGapMonth == null ? null : YearMonth.from(firstCashGapMonth));
		}
	}

	/**
	 * 세 지표 중 하나라도 바뀌었는가.
	 *
	 * <p>전부 같으면 발행하지 않는다 — 같은 알림 반복을 막는 1차 방어다 (OQ-048).
	 * Cooldown·Dedup 은 그 뒤에 Notification 이 자기 스키마에서 한 번 더 한다.
	 */
	public boolean changed() {
		return !Objects.equals(before.verdict(), after.verdict())
				|| !Objects.equals(before.minimumMonthEndBalance(), after.minimumMonthEndBalance())
				|| !Objects.equals(before.cashGap(), after.cashGap());
	}

	/**
	 * 최저 월말 잔액 차이(원). 최신 − 이전. 음수면 줄었다.
	 *
	 * <p>어느 쪽이든 값이 없으면 차이를 만들지 않는다 — 0 으로 보정하면 "안 변했다" 는
	 * 거짓 신호가 된다 (OQ-047 ①과 같은 어휘).
	 */
	public Long minimumMonthEndBalanceDelta() {
		if (before.minimumMonthEndBalance() == null || after.minimumMonthEndBalance() == null) {
			return null;
		}
		return after.minimumMonthEndBalance() - before.minimumMonthEndBalance();
	}

	/** 돈이 마르는 시점의 변화 (OQ-047 ①). {@code SimulationJobWorker.cashGapChange} 와 같은 규칙이다. */
	public String cashGapChange() {
		YearMonth b = before.cashGap();
		YearMonth a = after.cashGap();
		if (b == null && a == null) {
			return "NONE";
		}
		if (b == null) {
			return "APPEARED";
		}
		if (a == null) {
			return "RESOLVED";
		}
		return b.equals(a) ? "NONE" : "MOVED";
	}

	/**
	 * 중복 알림 억제 키. 형식 {@code SCENARIO_RISK:{scenarioId}:twin{twinVersion}}.
	 *
	 * <p><b>생산자가 만든다.</b> "같은 계획 + 같은 Twin 버전이면 같은 알림" 이라는 판단은
	 * 생산자가 가장 잘 안다 — 소비자는 그 의미를 모른다 (OQ-048).
	 */
	public static String dedupKey(String scenarioId, long twinVersion) {
		return "SCENARIO_RISK:" + scenarioId + ":twin" + twinVersion;
	}

	/**
	 * {@code docs/event-contract.md} 의 payload 를 그대로 만든다.
	 *
	 * <p>{@link LinkedHashMap} 을 쓰는 이유는 계약 문서의 필드 순서를 유지해 사람이 대조하기
	 * 쉽게 하기 위해서다. {@code changeReason} 은 선택 필드라 {@code null} 일 수 있다.
	 */
	public Map<String, Object> payload(long storeId, String scenarioId, long scenarioVersion,
			long twinVersion, String changeReason) {

		Map<String, Object> verdict = new LinkedHashMap<>();
		verdict.put("before", before.verdict());
		verdict.put("after", after.verdict());

		Map<String, Object> balance = new LinkedHashMap<>();
		balance.put("before", before.minimumMonthEndBalance());
		balance.put("after", after.minimumMonthEndBalance());
		balance.put("delta", minimumMonthEndBalanceDelta());

		Map<String, Object> cashGap = new LinkedHashMap<>();
		cashGap.put("before", before.cashGap() == null ? null : before.cashGap().toString());
		cashGap.put("after", after.cashGap() == null ? null : after.cashGap().toString());
		cashGap.put("change", cashGapChange());

		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("storeId", storeId);
		payload.put("scenarioId", scenarioId);
		payload.put("scenarioVersion", scenarioVersion);
		payload.put("twinVersion", twinVersion);
		payload.put("previousResultId", before.resultId());
		payload.put("currentResultId", after.resultId());
		payload.put("verdict", verdict);
		payload.put("minimumMonthEndBalance", balance);
		payload.put("cashGap", cashGap);
		payload.put("changeReason", changeReason);
		payload.put("dedupKey", dedupKey(scenarioId, twinVersion));
		return payload;
	}
}
