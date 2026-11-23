/**
 * "부족" 표기 구분 (FR-RES-014, BR-005, BR-006).
 *
 * Cash Gap 과 최소 유지 잔액 위반은 서로 다른 상태다.
 * 양수 잔액을 Cash Gap 으로 표시하면 안 된다.
 */

export type ShortfallKind = 'CASH_GAP' | 'RESERVE_BREACH' | 'NONE'

export interface ShortfallLabel {
  kind: ShortfallKind
  /** 화면에 그대로 쓰는 문구 */
  label: string
  severity: 'critical' | 'warning' | 'ok'
}

/**
 * @param balance      해당 시점 예상 종료 잔액 (원 단위 정수)
 * @param minimumReserve 사용자가 설정한 최소 유지 희망 잔액 (원 단위 정수)
 */
export function classifyShortfall(balance: number, minimumReserve: number): ShortfallLabel {
  if (balance < 0) {
    return { kind: 'CASH_GAP', label: '잔액 부족 (Cash Gap)', severity: 'critical' }
  }
  if (balance < minimumReserve) {
    return { kind: 'RESERVE_BREACH', label: '최소 유지 잔액 미달', severity: 'warning' }
  }
  return { kind: 'NONE', label: '안전', severity: 'ok' }
}

/** 안전마진 = 최저 예상 잔액 - 최소 유지 잔액 (BR-007). 음수가 될 수 있다. */
export function safetyMargin(minimumBalance: number, minimumReserve: number): number {
  return minimumBalance - minimumReserve
}
