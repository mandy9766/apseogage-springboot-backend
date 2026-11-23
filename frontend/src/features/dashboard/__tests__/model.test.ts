import { describe, expect, it } from 'vitest'
import { createChartMonths, validateDashboard } from '../model'
import { demoDashboard } from '../sample'

describe('대시보드 표시 경계', () => {
  it('다른 결과의 일정이나 전망 기간 밖 일정을 섞지 않는다', () => {
    for (const schedule of [
      {
        id: 'schedule-1',
        resultId: 'other-result',
        month: '2026-11',
        title: '채용',
        cashDelta: -2_800_000,
      },
      {
        id: 'schedule-1',
        resultId: 'demo-result-01',
        month: '2027-09',
        title: '채용',
        cashDelta: -2_800_000,
      },
    ]) {
      expect(() =>
        validateDashboard(
          { ...demoDashboard, planSchedule: [schedule] },
          demoDashboard.businessId,
          demoDashboard.storeId,
        ),
      ).toThrow()
    }
  })

  it('9월부터 12칸에 이전 연도 같은 월을 겹치며 24칸으로 연결하지 않는다', () => {
    const points = createChartMonths(demoDashboard)
    expect(points).toHaveLength(12)
    expect(points[0]).toMatchObject({ month: '2026-09', actualMonth: '2025-09' })
    expect(points[4]).toMatchObject({ month: '2027-01', actualMonth: '2026-01' })
    expect(points[11]).toMatchObject({ month: '2027-08', actualMonth: '2026-08' })
  })

  it('누락 실적은 null로 남기고 실제 0원과 구분한다', () => {
    const data = { ...demoDashboard, historicalMonthly: [{ month: '2025-10', netCashFlow: 0 }] }
    const points = createChartMonths(data)
    expect(points[0]?.actual).toBeNull()
    expect(points[1]?.actual).toBe(0)
  })

  it('다른 사업장 응답과 잘못된 12개월 배열을 거절한다', () => {
    expect(() => validateDashboard(demoDashboard, 'other', demoDashboard.storeId)).toThrow()
    expect(() =>
      validateDashboard(
        { ...demoDashboard, forecastMonthly: demoDashboard.forecastMonthly.slice(1) },
        demoDashboard.businessId,
        demoDashboard.storeId,
      ),
    ).toThrow()
    expect(() =>
      validateDashboard(
        { ...demoDashboard, baseMonth: '2026-13' },
        demoDashboard.businessId,
        demoDashboard.storeId,
      ),
    ).toThrow()
  })

  it('금액에 소수·NaN·안전 정수 범위 밖의 값이 오면 표시하지 않는다', () => {
    for (const currentCashBalance of [1.5, NaN, Number.MAX_SAFE_INTEGER + 1]) {
      expect(() =>
        validateDashboard(
          { ...demoDashboard, currentCashBalance },
          demoDashboard.businessId,
          demoDashboard.storeId,
        ),
      ).toThrow()
    }
  })

  it('샘플의 다음 3개월 합계는 이번 달을 제외하고 원 단위로 일치한다', () => {
    expect(demoDashboard.summary.nextThreeMonthsNetCashFlow).toBe(3_800_000)
    expect(
      demoDashboard.forecastMonthly.slice(1, 4).reduce((sum, m) => sum + m.netCashFlow, 0),
    ).toBe(3_800_000)
    expect(demoDashboard.summary.thisMonthNetCashFlow).toBe(2_500_000)
    for (const month of demoDashboard.forecastMonthly) {
      expect(month.inflow - month.outflow).toBe(month.netCashFlow)
    }
  })
})
