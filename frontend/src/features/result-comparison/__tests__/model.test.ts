import { describe, expect, it } from 'vitest'
import { comparisonMonths, validateComparison } from '../model'
import { demoComparison } from '../sample'

const request = {
  businessId: 'demo-business',
  storeId: 'demo-store',
  resultId: 'demo-result-01',
  signal: new AbortController().signal,
}
const copy = () => structuredClone(demoComparison)

describe('FE-009 비교 표시 모델', () => {
  it('리포트 표시 금액과 카드 개수가 잘못되면 안전한 판정을 노출하지 않는다', () => {
    const badCash = copy()
    badCash.report!.currentBalance = NaN
    expect(() => validateComparison(badCash, request)).toThrow()
    const badContribution = copy()
    badContribution.report!.contributions![0]!.amount = 0.5
    expect(() => validateComparison(badContribution, request)).toThrow()
    const badCount = copy()
    badCount.report!.cardCount = -1
    expect(() => validateComparison(badCount, request)).toThrow()
  })
  it('표시용 기여도 샘플은 연간 비교 차이와 일치한다', () => {
    const total = demoComparison.report!.contributions!.reduce((sum, c) => sum + c.amount, 0)
    expect(total).toBe(1_000_000)
    expect(demoComparison.report!.contributionTotal).toBe(1_000_000)
    expect(demoComparison.annualNetCashFlowDelta).toBe(1_000_000)
  })
  it('같은 12칸에 1년 전 실제와 계획·기본 예상을 대응한다', () => {
    validateComparison(demoComparison, request)
    const rows = comparisonMonths(demoComparison)
    expect(rows).toHaveLength(12)
    expect(rows[0]).toMatchObject({ month: '2026-09', actualMonth: '2025-09', actual: 1_800_000 })
    expect(rows[11]).toMatchObject({ month: '2027-08', actualMonth: '2026-08' })
  })

  it('누락 실적과 0원 기록은 서로 다르다', () => {
    const data = copy()
    data.historicalMonthly[0]!.netCashFlow = null
    data.historicalMonthly[1]!.netCashFlow = 0
    validateComparison(data, request)
    expect(comparisonMonths(data)[0]!.actual).toBeNull()
    expect(comparisonMonths(data)[1]!.actual).toBe(0)
  })

  it.each(['businessId', 'storeId'] as const)('%s가 다른 결과는 거부한다', (field) => {
    expect(() => validateComparison({ ...copy(), [field]: 'other' }, request)).toThrow()
  })
  it('요청한 결과 ID와 다르면 거부한다', () => {
    const data = copy()
    data.plan.id = 'other'
    expect(() => validateComparison(data, request)).toThrow()
  })
  it.each(['baseMonth', 'twinVersion', 'engineVersion'] as const)(
    '비교 기준 %s 불일치를 거부한다',
    (field) => {
      const data = copy()
      data.baseline.basis[field] = 'different'
      expect(() => validateComparison(data, request)).toThrow()
    },
  )
  it('불완전하거나 중복된 12개월 배열은 거부한다', () => {
    const data = copy()
    data.baseline.monthly.pop()
    expect(() => validateComparison(data, request)).toThrow()
    const duplicate = copy()
    duplicate.historicalMonthly[1]!.month = duplicate.historicalMonthly[0]!.month
    expect(() => validateComparison(duplicate, request)).toThrow()
  })
  it.each([1.5, NaN, Infinity, Number.MAX_SAFE_INTEGER + 1])(
    '안전 정수 아닌 금액 %s를 거부한다',
    (amount) => {
      const data = copy()
      data.plan.monthly[0]!.netCashFlow = amount
      expect(() => validateComparison(data, request)).toThrow()
    },
  )
  it('샘플 요약·월별 수치와 엔진 제공 차이값은 정합적이다', () => {
    for (const result of [demoComparison.plan, demoComparison.baseline]) {
      const total = result.monthly.reduce((sum, row) => sum + row.netCashFlow, 0)
      expect(result.summary.annualNetCashFlow).toBe(total)
      expect(result.summary.averageMonthlyNetCashFlow).toBe(Math.round(total / 12))
      expect(result.summary.negativeMonthCount).toBe(
        result.monthly.filter((m) => m.netCashFlow < 0).length,
      )
      result.monthly.forEach((row) => expect(row.netCashFlow).toBe(row.inflow - row.outflow))
    }
    comparisonMonths(demoComparison).forEach((row) =>
      expect(row.delta).toBe(row.plan.netCashFlow - row.baseline.netCashFlow),
    )
  })
})
