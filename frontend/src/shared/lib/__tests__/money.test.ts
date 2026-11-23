import { describe, expect, it } from 'vitest'
import { formatManWon, formatWon, formatWonDelta, parseManWonInput, wonToManWon } from '../money'

describe('formatWon', () => {
  it('원 단위 정수를 천단위 구분해 표시한다', () => {
    expect(formatWon(1234567)).toBe('1,234,567원')
    expect(formatWon(0)).toBe('0원')
    expect(formatWon(-500000)).toBe('-500,000원')
  })

  it('소수를 받으면 거부한다 — 금액은 원 단위 정수다 (FR-NORM-003)', () => {
    expect(() => formatWon(1000.5)).toThrow()
  })

  it('큰 금액도 정확히 표시한다 (2^53 이내는 안전)', () => {
    expect(formatWon(9_007_199_254_740_991)).toBe('9,007,199,254,740,991원')
  })
})

describe('formatWonDelta', () => {
  it('증가에는 + 를 붙인다', () => {
    expect(formatWonDelta(30000)).toBe('+30,000원')
  })

  it('감소는 그대로 음수로 표시한다', () => {
    expect(formatWonDelta(-30000)).toBe('-30,000원')
  })
})

describe('wonToManWon · formatManWon', () => {
  it('정수 원을 만원 수치로 환산한다', () => {
    expect(wonToManWon(2_800_000)).toBe(280)
    expect(wonToManWon(15_000)).toBe(1.5)
    expect(wonToManWon(0)).toBe(0)
  })

  it('만원 표기는 천단위를 구분하고 불필요한 소수를 만들지 않는다', () => {
    expect(formatManWon(2_800_000)).toBe('280만원')
    expect(formatManWon(20_000_000)).toBe('2,000만원')
    expect(formatManWon(15_000)).toBe('1.5만원')
  })

  it('원 단위 정수가 아니면 거부한다', () => {
    expect(() => wonToManWon(1000.5)).toThrow()
  })
})

describe('parseManWonInput', () => {
  it('만원 입력을 정수 원으로 환산한다 (완료 기준 1)', () => {
    expect(parseManWonInput('280')).toEqual({ status: 'OK', won: 2_800_000 })
    expect(parseManWonInput('1.5')).toEqual({ status: 'OK', won: 15_000 })
    expect(parseManWonInput('2,000')).toEqual({ status: 'OK', won: 20_000_000 })
  })

  it('빈 값은 미완성이며 0 이 아니다', () => {
    expect(parseManWonInput('')).toEqual({ status: 'EMPTY' })
    expect(parseManWonInput('   ')).toEqual({ status: 'EMPTY' })
    expect(parseManWonInput('0')).toEqual({ status: 'OK', won: 0 })
  })

  it('잘못된 입력에서 숫자만 뽑아내지 않는다', () => {
    for (const text of ['-', '1.5.2', '280원', 'abc', '1 2', '.5', '1,00']) {
      expect(parseManWonInput(text).status).toBe('INVALID')
    }
  })

  it('부호를 받지 않는다 — 방향은 효과가 표현한다', () => {
    expect(parseManWonInput('-280').status).toBe('INVALID')
    expect(parseManWonInput('+280').status).toBe('INVALID')
  })

  it('원으로 정확히 환산되지 않는 소수는 거부한다', () => {
    expect(parseManWonInput('1.0001')).toEqual({ status: 'OK', won: 10_001 })
    expect(parseManWonInput('1.00001').status).toBe('INVALID')
  })

  it('안전 정수 범위를 넘으면 거부한다', () => {
    expect(parseManWonInput('999999999999999').status).toBe('INVALID')
  })
})
