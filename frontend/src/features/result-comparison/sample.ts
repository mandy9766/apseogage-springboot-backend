import { demoDashboard } from '../dashboard/sample'
import { monthAt } from '../dashboard/model'
import type { ComparisonLoader, ComparisonSnapshot } from './model'

// Hand-authored display fixture. Reuse the dashboard's SAME plan result, not a simulation.
const basis = {
  baseMonth: '2026-09',
  twinVersion: 'sample-twin-1',
  engineVersion: 'sample-engine-1',
}
const baselineRows = [
  [20_000_000, 17_800_000, 2_200_000, 13_600_000],
  [20_200_000, 17_800_000, 2_400_000, 16_000_000],
  [19_800_000, 18_000_000, 1_800_000, 17_800_000],
  [21_000_000, 18_200_000, 2_800_000, 20_600_000],
  [18_000_000, 17_000_000, 1_000_000, 21_600_000],
  [18_500_000, 17_100_000, 1_400_000, 23_000_000],
  [19_500_000, 17_400_000, 2_100_000, 25_100_000],
  [20_200_000, 17_700_000, 2_500_000, 27_600_000],
  [21_000_000, 18_100_000, 2_900_000, 30_500_000],
  [20_500_000, 17_900_000, 2_600_000, 33_100_000],
  [21_500_000, 18_300_000, 3_200_000, 36_300_000],
  [20_800_000, 18_400_000, 2_400_000, 38_700_000],
] as const

export const demoComparison: ComparisonSnapshot = {
  businessId: demoDashboard.businessId,
  storeId: demoDashboard.storeId,
  storeName: demoDashboard.storeName,
  asOf: demoDashboard.asOf,
  isSample: true,
  runType: 'FINAL',
  scenarioVersion: 'sample-1',
  plan: {
    id: demoDashboard.result.id,
    label: demoDashboard.result.label,
    basis: { ...basis },
    monthly: demoDashboard.forecastMonthly.map((m) => ({ ...m })),
    summary: {
      annualNetCashFlow: 28_300_000,
      averageMonthlyNetCashFlow: 2_358_333,
      negativeMonthCount: 2,
      minimumBalance: 4_200_000,
      minimumBalanceAt: '2026-11-25',
      riskResolution: 'DAILY',
      firstCashGapAt: null,
      reserveBreachMonthCount: 0,
    },
  },
  baseline: {
    id: 'demo-baseline-01',
    label: '기본 예상',
    basis: { ...basis },
    monthly: baselineRows.map(([inflow, outflow, netCashFlow, endingBalance], i) => ({
      month: monthAt(basis.baseMonth, i),
      inflow,
      outflow,
      netCashFlow,
      endingBalance,
    })),
    summary: {
      annualNetCashFlow: 27_300_000,
      averageMonthlyNetCashFlow: 2_275_000,
      negativeMonthCount: 0,
      minimumBalance: 6_000_000,
      minimumBalanceAt: '2026-11-25',
      riskResolution: 'DAILY',
      firstCashGapAt: null,
      reserveBreachMonthCount: 0,
    },
  },
  historicalMonthly: demoDashboard.historicalMonthly.map((m) => ({ ...m })),
  monthlyDeltas: [
    300_000, 1_000_000, -5_000_000, 800_000, -2_400_000, -1_400_000, 700_000, 1_400_000, 1_700_000,
    600_000, 1_900_000, 1_400_000,
  ].map((netCashFlow, i) => ({ month: monthAt(basis.baseMonth, i), netCashFlow })),
  annualNetCashFlowDelta: 1_000_000,
  report: {
    currentBalance: 12_800_000,
    policyLabel: '지키기형',
    cardCount: 6,
    verdict: {
      label: '계산 범위에서 자금 부족 없음',
      headline: '계획대로 해도 괜찮지만, 11월은 한 번 더 살펴보세요.',
      description:
        '고른 카드 6장을 놓은 대로 계산한 샘플이에요. 일별로 가장 적게 남는 날에는 420만원, 1년 뒤에는 3,970만원이 남는 조건이에요.',
      tone: 'positive',
    },
    goalChecks: [
      { label: '일별 예상 잔액이 0원 아래로 내려가지 않아요', passed: true },
      { label: '월말 보유 목표를 지켜요', passed: true },
    ],
    schedule: [
      { month: '2026-10', label: '가격 인상' },
      { month: '2026-11', label: '직원 채용' },
      { month: '2026-12', label: '광고 집행' },
      { month: '2027-02', label: '신메뉴 출시' },
      { month: '2027-04', label: '대출 상환' },
      { month: '2027-08', label: '그라인더 교체' },
    ],
    cause: {
      title: '11월 25일에는 420만원까지 내려가요',
      description:
        '직원 채용과 기존 지급 일정이 겹치는 샘플이에요. 월말에는 회복되지만 월중 최저 잔액과는 달라요.',
      rows: [
        { label: '10월 말 잔액', amount: 17_300_000 },
        { label: '11월 순현금흐름', amount: -3_200_000 },
        { label: '11월 말 잔액', amount: 14_100_000 },
      ],
    },
    // Hand-authored annual net contributions, not causal estimates or client calculations.
    contributions: [
      { name: '가격 인상', amount: 8_000_000, note: '가격·수수료 변화 반영' },
      { name: '직원 채용', amount: -4_500_000, note: '급여와 추가 매출의 순효과' },
      { name: '광고 집행', amount: 3_000_000, note: '광고비·추가 매출·변동비 반영' },
      { name: '신메뉴 출시', amount: 100_000, note: '개발비와 판매 효과 반영' },
      { name: '대출 상환', amount: -3_000_000, note: '원금 상환 현금 유출' },
      { name: '그라인더 교체', amount: -2_600_000, note: '구매비와 운영 효과 반영' },
    ],
    contributionTotal: 1_000_000,
  },
  limitations: [
    '샘플 계산 결과이며 실제 가게의 미래를 예측한 값이 아닙니다.',
    '순현금흐름이 음수인 달과 잔액이 부족한 날은 다릅니다.',
    '전년도 실제와의 차이가 전부 계획의 효과는 아닙니다. 계획 효과는 같은 기준의 기본 예상과 비교합니다.',
  ],
}
export const loadSampleComparison: ComparisonLoader = async () => demoComparison
