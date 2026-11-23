import { describe, expect, it } from 'vitest'
import { classifyShortfall, safetyMargin } from '../shortfall'

const RESERVE = 3_000_000

describe('classifyShortfall (FR-RES-014, BR-005, BR-006)', () => {
  it('잔액이 음수면 Cash Gap 이다', () => {
    const r = classifyShortfall(-1, RESERVE)
    expect(r.kind).toBe('CASH_GAP')
    expect(r.severity).toBe('critical')
  })

  it('양수지만 최소 유지 잔액 미만이면 Cash Gap 이 아니라 별도 상태다', () => {
    const r = classifyShortfall(1_000_000, RESERVE)
    expect(r.kind).toBe('RESERVE_BREACH')
    expect(r.kind).not.toBe('CASH_GAP')
    expect(r.severity).toBe('warning')
  })

  it('최소 유지 잔액 이상이면 안전이다', () => {
    expect(classifyShortfall(RESERVE, RESERVE).kind).toBe('NONE')
  })

  it('0원은 Cash Gap 이 아니다 — Cash Gap 은 0원 "미만"이다 (BR-005)', () => {
    expect(classifyShortfall(0, 0).kind).toBe('NONE')
  })
})

describe('safetyMargin (BR-007)', () => {
  it('최저 예상 잔액 - 최소 유지 잔액 이다', () => {
    expect(safetyMargin(5_000_000, RESERVE)).toBe(2_000_000)
  })

  it('음수가 될 수 있다', () => {
    expect(safetyMargin(1_000_000, RESERVE)).toBe(-2_000_000)
  })
})
