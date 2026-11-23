package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 거래 분류 ({@code TX-01} ~ {@code TX-03} 의 {@code TransactionCategory}).
 *
 * <p><b>정본은 {@code financial.cash_flow_event.category} 컬럼 주석</b>(`V1__init_financial.sql`)이며
 * 출처는 기획서 §21 이다. {@code docs/ERD.sql} 도 같다.
 *
 * <p>{@code tx.md} 에 있던 {@code LABOR_COST} · {@code FACILITY_EQUIPMENT} ·
 * {@code OWNER_CONTRIBUTION} 은 2026-09-11 에 여기 이름으로 정정했다. 머지된
 * {@code FIN-I02} 집계가 스키마 쪽 이름을 쓰므로({@code FinancialContextReader}) 옛 이름으로
 * 저장하면 그 집계가 해당 행을 <b>조용히 0 으로</b> 센다.
 *
 * <p><b>DB CHECK 를 두지 않는다.</b> 이 값은 아직 착수되지 않은 {@code BE-013}(정규화)도 쓴다.
 * 적용된 마이그레이션은 고칠 수 없으므로 그 작업을 이 목록에 미리 묶지 않는다. 검증은 여기,
 * <b>API 경계</b>에서 한다 (Spec §핵심 설계 10).
 *
 * <p>{@code RENT} 는 분류가 아니라 {@code event_type} 이다. 축을 섞으면 항상 0 인 필드가 생긴다.
 */
public enum TransactionCategory {

	SALES,
	MATERIAL_COST,
	PAYROLL,
	FIXED_OPEX,
	VARIABLE_OPEX,
	FACILITY,
	FINANCE_COST,
	/** 부채 원금 상환. <b>비용이 아니라 부채 감소</b>라 어떤 손익 집계에도 넣지 않는다. */
	DEBT_PRINCIPAL,
	/** 이자 수익 등 금융 수익. {@code FINANCE_COST} 는 비용이라 입금에 쓸 수 없다. */
	FINANCE_INCOME,
	TAX_ETC,
	INTERNAL_TRANSFER,
	OWNER_INJECTION,
	OWNER_WITHDRAWAL,
	UNKNOWN;

	/** 정의된 값인지. 모르는 값은 저장하지 않고 {@code 400} 으로 거절한다. */
	public static boolean isDefined(String raw) {
		if (raw == null) {
			return false;
		}
		for (TransactionCategory c : values()) {
			if (c.name().equals(raw)) {
				return true;
			}
		}
		return false;
	}
}
