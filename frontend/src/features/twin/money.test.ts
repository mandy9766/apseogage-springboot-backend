import { expect, it } from 'vitest'
import { eokManwon, manwon, money } from './model'

it('formats won amounts in 만원 with rounding and keeps sub-만원 amounts in 원', () => {
  expect(manwon(15_300_000)).toBe('1,530만원')
  expect(manwon(2_000_000)).toBe('200만원')
  expect(manwon(1_623_750)).toBe('162만원')
  expect(manwon(366_250)).toBe('37만원')
  expect(manwon(-8_660_000)).toBe('-866만원')
  // 1만원 미만은 0만원으로 뭉개지 않는다.
  expect(manwon(5_000)).toBe('5,000원')
  expect(manwon(-4_999)).toBe('-4,999원')
  expect(manwon(0)).toBe('0만원')
  expect(manwon(null)).toBe('자료 부족')
  expect(manwon(undefined)).toBe('자료 부족')
  expect(money(10_000)).toBe('10,000원')
})

it('요약 리포트 금액을 억·만원으로 적는다', () => {
  expect(eokManwon(239_420_000)).toBe('2억3942만원')
  expect(eokManwon(239_424_999)).toBe('2억3942만원')
  expect(eokManwon(200_000_000)).toBe('2억원')
  expect(eokManwon(95_000_000)).toBe('9500만원')
  expect(eokManwon(-123_450_000)).toBe('-1억2345만원')
  expect(eokManwon(1_234_567_890_000)).toBe('12,345억6789만원')
  expect(eokManwon(5_000)).toBe('5,000원')
  expect(eokManwon(0)).toBe('0만원')
  expect(eokManwon(null)).toBe('자료 부족')
})
