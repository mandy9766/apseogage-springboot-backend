export const resultId = 'res_01JAV8Q3M7XKPZ9WY2RTBCDEFG'
export const scenarioId = 'scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG'
export const scope = { userId: '7', businessId: 'biz_real', storeId: 'str_real' }
export function activePlan() {
  return {
    scenarioId,
    name: '실제 운영 계획',
    status: 'ACTIVE',
    scenarioVersion: 2,
    savedEvaluation: {
      resultId,
      twinVersion: 3,
      minimumMonthEndBalance: 400000,
      firstCashGapMonth: null,
    },
    latestReevaluation: null,
    stale: true,
    lastReevaluatedAt: null,
    cardTimeline: [
      { cardId: 'card_real', title: '직원 채용', executionMonths: ['2026-10'], completed: null },
    ],
  }
}
export function page(content: unknown[] = [activePlan()]) {
  return {
    content,
    page: {
      number: 0,
      size: 20,
      totalElements: content.length,
      totalPages: content.length ? 1 : 0,
    },
  }
}
export function report() {
  const monthly = Array.from({ length: 12 }, (_, i) => ({
    month: `${i < 4 ? 2026 : 2027}-${String(((i + 8) % 12) + 1).padStart(2, '0')}`,
    cashIn: 500000,
    cashOut: 400000,
    netCashFlow: 100000,
    endingBalance: 400000 + i * 100000,
  }))
  return {
    resultId,
    scenarioId,
    resultKind: 'FINAL',
    basis: {
      baseDate: '2026-09-01',
      baseMonth: '2026-09',
      twinVersion: 3,
      scenarioVersion: 2,
      engineVersion: '1',
    },
    verdict: { level: 'WARNING', reason: '월중 잔액 확인 필요' },
    summary: {
      annualNetCashFlow: 1200000,
      averageMonthlyNetCashFlow: 100000,
      negativeNetCashFlowMonthCount: 0,
      endingBalance: 1500000,
    },
    dailyRisk: {
      riskBasis: { from: '2026-09-01', to: '2026-09-30', resolution: 'DAILY', limitations: [] },
      minimumReserveAmount: 100000,
      minimumBalance: 50000,
      minimumBalanceAt: '2026-09-10',
      maximumShortfall: 0,
      minimumReserveMargin: -50000,
    },
    monthlyRisk: {
      riskBasis: { from: '2026-09', to: '2027-08', resolution: 'MONTHLY', limitations: [] },
      minimumMonthEndBalance: 400000,
      minimumMonthEndBalanceMonth: '2026-09',
      firstCashGapMonth: null,
      reserveBreachMonthCount: 0,
      maximumMonthEndShortfall: 0,
    },
    currentMonthBasis: {},
    historicalActualMonthly: [],
    scenarioMonthly: monthly,
    baselineMonthly: [],
    causeContributions: [],
    improvementSuggestions: [],
    dataBasis: { limitations: ['테스트 자료 기반'] },
  }
}
