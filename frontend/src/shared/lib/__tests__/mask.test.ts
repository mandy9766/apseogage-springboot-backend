import { describe, expect, it } from 'vitest'
import { maskAccountNumber, maskName } from '../mask'

describe('maskAccountNumber (NFR-006)', () => {
  it('마지막 4자리만 남긴다', () => {
    expect(maskAccountNumber('110-234-567890')).toBe('********7890')
  })

  it('하이픈 등 구분자를 제거하고 처리한다', () => {
    expect(maskAccountNumber('1102-34-567890')).toBe('********7890')
  })

  it('4자리 이하는 전부 가린다', () => {
    expect(maskAccountNumber('1234')).toBe('****')
  })

  it('전체 계좌번호가 결과에 남지 않는다', () => {
    const raw = '110234567890'
    expect(maskAccountNumber(raw)).not.toContain(raw)
  })
})

describe('maskName', () => {
  it('가운데를 가린다', () => {
    expect(maskName('홍길동')).toBe('홍*동')
    expect(maskName('김철수영')).toBe('김**영')
  })

  it('두 글자는 뒤를 가린다', () => {
    expect(maskName('이순')).toBe('이*')
  })
})
