import { describe, expect, it } from 'vitest'
import { formatManWon } from '../format'

describe('프로토타입 만원 표시', () => {
  it('부호와 원 단위 정밀도를 보존한다', () => {
    expect(formatManWon(760_000, true)).toBe('+76만원')
    expect(formatManWon(-2_800_000, true)).toBe('-280만원')
    expect(formatManWon(15_001)).toBe('1.5001만원')
    expect(formatManWon(0, true)).toBe('0만원')
    expect(formatManWon(Number.MAX_SAFE_INTEGER)).toBe('900,719,925,474.0991만원')
    expect(() => formatManWon(1.5)).toThrow()
  })
})
