package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 엔진 입력으로 들어오는 현금흐름 한 건.
 *
 * <p>Financial Twin Snapshot 에서 온 값이거나(=이미 확정된 관측·예정),
 * Decision Card 가 만들어낸 계획값이다. 엔진은 두 출처에 <b>동일한 유입·유출 누적 규칙</b>을 적용한다.
 * 다르게 다루면 "기준 미래 vs 시나리오" 비교(FR-SIM-011)에서 차이가 어디서 왔는지 알 수 없다.
 * 기준월 월초로 전개된 SCENARIO 항목만 잔액 기준일 이전이면 해당 기준일로 맞춘다.
 * 아직 실행하지 않은 월 단위 카드 효과는 현재 잔액에 포함된 실제 거래가 아니기 때문이다.
 *
 * @param date 발생일
 * @param amount 유입은 양수, 유출은 음수
 * @param origin 이 흐름이 어디서 왔는지 (FR-SIM-012 기여도 계산의 근거). SIM-03 {@code status}와 대응한다
 * @param eventId Twin 버전과 Result 안에서 안정적인 비식별 이벤트 ID (SIM-03 {@code days[].events[].eventId}).
 *     기존 두 축 결합 경로({@link SimulationEngine#run})는 이 값을 쓰지 않아 {@code null}일 수 있다
 * @param sourceType 비식별 출처 유형 (SIM-03 {@code days[].events[].sourceType}). 없으면 {@code null}
 * @param label 화면 표기 명칭. 계좌번호·거래 상대방 실명을 담지 않는다 (NFR-006). 없으면 {@code null}
 */
public record CashflowEntry(
		LocalDate date, Money amount, Origin origin, String eventId, String sourceType, String label) {

	public CashflowEntry {
		Objects.requireNonNull(date, "date");
		Objects.requireNonNull(amount, "amount");
		Objects.requireNonNull(origin, "origin");
	}

	/** 30일 원장 판정에 쓰지 않는 기존 호출부(월/일 결합 경로)를 위한 축약 생성자. */
	public CashflowEntry(LocalDate date, Money amount, Origin origin) {
		this(date, amount, origin, null, null, null);
	}

	/** 유입·유출 방향. 금액 부호에서 파생한다 (SIM-03 {@code days[].events[].direction}). */
	public Direction direction() {
		return amount.isNegative() ? Direction.OUT : Direction.IN;
	}

	public enum Direction {
		IN,
		OUT
	}

	/**
	 * 현금흐름의 출처.
	 *
	 * <p>CLAUDE.md §14 의 현금흐름 상태값과 대응한다.
	 * {@code SCENARIO} 만 시나리오가 만들어낸 값이고 나머지는 Twin 에서 온 값이다.
	 */
	public enum Origin {
		/** 실제로 일어난 입출금. */
		OBSERVED,
		/** 정산 예정 등 확정 예상 (BR-002). */
		EXPECTED,
		/** 반복 패턴에서 나온 계획값. */
		PLANNED,
		/** Decision Card 가 만들어낸 값. */
		SCENARIO
	}
}
