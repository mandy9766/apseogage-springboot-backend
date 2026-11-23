import { HistoryScreen } from './HistoryScreen'
import type { Evaluation, HistoryPlan, HistorySnapshot } from './model'

const exampleScope = { businessId: 'example-business', storeId: 'example-store' }
const evaluation = (id: string, baseMonth: string, minimum: number): Evaluation => ({
  resultId: `example-result-${id}`,
  evaluatedAt: '2026-09-22T09:12:00+09:00',
  scenarioVersion: 'example-1',
  baseMonth,
  riskResolution: 'MONTHLY',
  minimumBalance: minimum * 10_000,
  minimumBalanceAt: baseMonth,
  endingBalance: (minimum + 500) * 10_000,
})
const plan = (
  id: string,
  name: string,
  status: HistoryPlan['status'],
  baseMonth: string,
  before: number,
  after: number | null,
  cards: [string, string[]][],
): HistoryPlan => ({
  scenarioId: `example-plan-${id}`,
  name,
  status,
  baseMonth,
  scenarioVersion: 'example-1',
  savedAt: `2026-09-${23 - Number(id)}T09:00:00+09:00`,
  policyLabel: '예시 계획',
  stale: false,
  saved: evaluation(`${id}-saved`, baseMonth, before),
  latest: after === null ? null : evaluation(`${id}-latest`, baseMonth, after),
  cards: cards.map(([title, executionMonths], index) => ({
    cardId: `example-card-${id}-${index}`,
    title,
    executionMonths,
    amount: null,
    completed: status === 'ARCHIVED',
  })),
})

/** Display-only examples. These IDs never enter result, activation or management APIs. */
export const exampleHistory: HistorySnapshot = {
  ...exampleScope,
  isSample: true,
  plans: [
    plan('1', '11월 직원 채용 + 12월 광고비 집행', 'ACTIVE', '2026-09', 830, 830, [
      ['직원 채용', ['2026-11']],
      ['광고비 집행', ['2026-12']],
      ['커피트럭 운영', ['2027-01']],
    ]),
    plan('2', '11월 채용 + 12월 장비 교체', 'SAVED', '2026-09', 391, 370, [
      ['직원 채용', ['2026-11', '2026-12']],
      ['교육', ['2026-12', '2027-01']],
      ['커피머신 교체', ['2027-02', '2027-03']],
      ['메뉴 테스트', ['2027-03', '2027-04']],
    ]),
    plan('3', '9월 채용, 장비는 내년', 'SAVED', '2026-09', -124, 720, [
      ['직원 채용', ['2026-09', '2026-10']],
      ['교육', ['2026-10', '2026-11', '2026-12']],
      ['장비 교체', ['2027-01', '2027-02']],
    ]),
    plan('4', '가격 인상만 하기', 'SAVED', '2026-09', 620, 1076, [
      ['가격 인상', ['2026-09', '2026-10']],
      ['메뉴판 교체', ['2027-02', '2027-03']],
    ]),
    plan('5', '성수기 알바 2명 + 신메뉴', 'ARCHIVED', '2026-01', 1020, null, [
      ['여름 아르바이트', ['2026-07', '2026-08']],
      ['여름 신메뉴', ['2026-07', '2026-08']],
    ]),
  ],
}
const loadExamples = async () => structuredClone(exampleHistory)

export function ExampleHistory() {
  return (
    <details className="sh-examples" open>
      <summary>
        <span className="sh-example-kicker">예시</span>
        <span>이렇게 계획을 비교할 수 있어요</span>
        <span className="sh-example-toggle" aria-hidden="true">
          ⌄
        </span>
      </summary>
      <p className="sh-example-note">
        화면을 둘러보기 위한 예시 5개예요. 내 가게에 저장한 계획과 별개이며, 금액은 예시입니다.
      </p>
      <HistoryScreen {...exampleScope} load={loadExamples} exampleList />
    </details>
  )
}
