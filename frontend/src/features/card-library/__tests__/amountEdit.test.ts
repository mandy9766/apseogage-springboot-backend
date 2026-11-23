import { describe, expect, it } from 'vitest'
import {
  IDLE_AMOUNT_EDIT,
  beginAmountEdit,
  cancelAmountEdit,
  changeAmountText,
  commitAmountEdit,
} from '../amountEdit'

const KRW = { valueUnit: 'KRW', min: 0, max: 1_000_000_000_000 } as const
const DAY = { valueUnit: 'DAY', min: 0, max: 365 } as const

const typed = (cardId: string, currentWon: number | null, text: string) =>
  changeAmountText(beginAmountEdit(cardId, currentWon), text)

describe('금액 편집 — 열기·입력', () => {
  it('현재 값을 만원으로 보여주고, 없으면 빈 칸이다 — 예시 금액을 채우지 않는다', () => {
    expect(beginAmountEdit('hire-staff', 2_800_000).text).toBe('280')
    expect(beginAmountEdit('hire-staff', 15_000).text).toBe('1.5')
    expect(beginAmountEdit('hire-staff', null).text).toBe('')
  })

  it('닫혀 있으면 입력을 받지 않는다', () => {
    expect(changeAmountText(IDLE_AMOUNT_EDIT, '1')).toBe(IDLE_AMOUNT_EDIT)
  })
})

describe('금액 편집 — 확정 (완료 기준 1·3)', () => {
  it('만원 입력을 정수 원으로 저장하고 닫힌다', () => {
    const { state, commit } = commitAmountEdit(typed('hire-staff', null, '280'), KRW)
    expect(commit).toEqual({ kind: 'SAVED', cardId: 'hire-staff', won: 2_800_000 })
    expect(state).toBe(IDLE_AMOUNT_EDIT)
    expect(commitAmountEdit(typed('a', null, '1.5'), KRW).commit).toMatchObject({ won: 15_000 })
  })

  it('빈 값은 null 로 보존하고, 0 은 허용 범위 안이면 저장한다 — 둘은 다르다', () => {
    expect(commitAmountEdit(typed('a', 100, '   '), KRW).commit).toEqual({
      kind: 'CLEARED',
      cardId: 'a',
    })
    expect(commitAmountEdit(typed('a', null, '0'), KRW).commit).toEqual({
      kind: 'SAVED',
      cardId: 'a',
      won: 0,
    })
  })

  it('잘못된 값은 저장하지 않고 오류와 함께 열려 있다 — 숫자만 뽑아내지 않는다', () => {
    for (const text of ['-280', '1.5.2', '280원', 'abc']) {
      const { state, commit } = commitAmountEdit(typed('a', null, text), KRW)
      expect(commit.kind, text).toBe('REJECTED')
      expect(state.cardId, text).toBe('a')
      expect(state.error, text).not.toBeNull()
    }
  })

  it('허용 범위를 벗어나면 거부한다', () => {
    const { commit, state } = commitAmountEdit(typed('a', null, '5'), { ...KRW, max: 40_000 })
    expect(commit.kind).toBe('REJECTED')
    expect(state.error).toContain('4만원')
  })

  it('금액을 받지 않는 카드(일수)는 거부한다', () => {
    expect(commitAmountEdit(typed('settlement-delay', null, '3'), DAY).commit.kind).toBe('REJECTED')
  })
})

describe('금액 편집 — 취소와 재저장 방지 (완료 기준 2)', () => {
  it('취소 직후 blur 는 아무것도 저장하지 않는다', () => {
    const cancelled = cancelAmountEdit()
    expect(commitAmountEdit(cancelled, KRW).commit).toEqual({ kind: 'IGNORED' })
  })

  it('Enter 로 확정한 직후 blur 도 다시 저장하지 않는다', () => {
    const { state } = commitAmountEdit(typed('a', null, '280'), KRW)
    expect(commitAmountEdit(state, KRW).commit).toEqual({ kind: 'IGNORED' })
  })

  it('오류 뒤 다시 입력하면 오류가 지워지고 확정할 수 있다', () => {
    const rejected = commitAmountEdit(typed('a', null, 'abc'), KRW).state
    const fixed = changeAmountText(rejected, '12')
    expect(fixed.error).toBeNull()
    expect(commitAmountEdit(fixed, KRW).commit).toEqual({
      kind: 'SAVED',
      cardId: 'a',
      won: 120_000,
    })
  })
})
