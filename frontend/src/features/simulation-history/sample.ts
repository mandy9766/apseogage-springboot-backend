import { demoAnalysisComparison } from '../result-comparison/analysis-sample'
import type { ComparisonLoader } from '../result-comparison/model'
import type { HistorySnapshot } from './model'

const result = demoAnalysisComparison
const saved = {
  resultId: result.plan.id,
  evaluatedAt: result.asOf,
  scenarioVersion: result.scenarioVersion,
  baseMonth: result.plan.basis.baseMonth,
  riskResolution: result.plan.summary.riskResolution,
  minimumBalance: result.plan.summary.minimumBalance,
  minimumBalanceAt: result.plan.summary.minimumBalanceAt,
  endingBalance: result.plan.monthly[11]!.endingBalance,
}

/** Explicit visual examples, not browser persistence, a simulation engine, or live-data fallbacks. */
export const demoHistory: HistorySnapshot = {
  businessId: result.businessId,
  storeId: result.storeId,
  isSample: true,
  plans: [
    {
      scenarioId: 'sample-scenario-1',
      name: '가을 채용과 장비 교체',
      status: 'ACTIVE',
      scenarioVersion: result.scenarioVersion,
      baseMonth: '2026-09',
      savedAt: result.asOf,
      policyLabel: '지키기형',
      stale: false,
      saved,
      latest: null,
      cards: [
        {
          cardId: 'price',
          title: '가격 인상',
          amount: 0,
          executionMonths: ['2026-10'],
          completed: false,
        },
        {
          cardId: 'hire',
          title: '직원 채용',
          amount: -2_800_000,
          executionMonths: ['2026-11'],
          completed: false,
        },
        {
          cardId: 'ad',
          title: '광고 집행',
          amount: -1_000_000,
          executionMonths: ['2026-12'],
          completed: false,
        },
        {
          cardId: 'menu',
          title: '신메뉴 출시',
          amount: -700_000,
          executionMonths: ['2027-02'],
          completed: false,
        },
        {
          cardId: 'loan',
          title: '대출 상환',
          amount: -3_000_000,
          executionMonths: ['2027-04'],
          completed: false,
        },
        {
          cardId: 'grinder',
          title: '그라인더 교체',
          amount: -2_600_000,
          executionMonths: ['2027-08'],
          completed: false,
        },
      ],
    },
    {
      scenarioId: 'sample-scenario-2',
      name: '광고부터 시작하는 계획',
      status: 'SAVED',
      scenarioVersion: 'sample-2',
      baseMonth: '2026-09',
      savedAt: '2026-09-08T09:00:00+09:00',
      policyLabel: '최고 매출형',
      stale: true,
      saved: {
        ...saved,
        resultId: 'sample-saved-2',
        scenarioVersion: 'sample-2',
        minimumBalance: 7_200_000,
        endingBalance: 31_500_000,
      },
      latest: null,
      cards: [
        {
          cardId: 'ad',
          title: '광고비 집행',
          amount: -1_000_000,
          executionMonths: ['2026-10', '2026-12'],
          completed: false,
        },
      ],
    },
    {
      scenarioId: 'sample-scenario-3',
      name: '봄 신메뉴 출시',
      status: 'SAVED',
      scenarioVersion: 'sample-3',
      baseMonth: '2026-03',
      savedAt: '2026-03-01T09:00:00+09:00',
      policyLabel: '지키기형',
      stale: false,
      saved: {
        ...saved,
        resultId: 'sample-saved-3',
        scenarioVersion: 'sample-3',
        baseMonth: '2026-03',
        minimumBalance: 9_800_000,
        minimumBalanceAt: '2026-05-25',
        endingBalance: 33_000_000,
      },
      latest: {
        ...saved,
        resultId: 'sample-latest-3',
        scenarioVersion: 'sample-3',
        baseMonth: '2026-03',
        minimumBalance: 8_600_000,
        minimumBalanceAt: '2026-05-25',
        endingBalance: 31_000_000,
      },
      cards: [
        {
          cardId: 'menu',
          title: '신메뉴 출시',
          amount: -700_000,
          executionMonths: ['2026-05'],
          completed: true,
        },
      ],
    },
  ],
}
export const loadSampleHistory = async () => structuredClone(demoHistory)
export const loadSampleHistoryResult: ComparisonLoader = async (request) =>
  request.businessId === result.businessId &&
  request.storeId === result.storeId &&
  request.resultId === result.plan.id
    ? structuredClone(result)
    : null
