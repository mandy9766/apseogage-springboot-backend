import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import { PublicResultReport } from '../PublicResultReport'

const id = 'res_01JAV8Q3M7XKPZ9WY2RTBCDEFG'
const basis = {
  baseDate: '2026-09-01',
  baseMonth: '2026-09',
  twinVersion: 3,
  scenarioVersion: 2,
  engineVersion: '1',
}
const monthly = Array.from({ length: 12 }, (_, i) => ({
  month: `${i < 4 ? 2026 : 2027}-${String(((i + 8) % 12) + 1).padStart(2, '0')}`,
  cashIn: 500000,
  cashOut: 376544,
  netCashFlow: 123456,
  endingBalance: 456789,
}))
const report = {
  resultId: id,
  resultKind: 'FINAL',
  basis,
  verdict: { level: 'WARNING', reason: '서버가 계산한 최소 유지 잔액 미달' },
  summary: {
    annualNetCashFlow: 1481472,
    averageMonthlyNetCashFlow: 123456,
    negativeNetCashFlowMonthCount: 0,
    endingBalance: 456789,
  },
  dailyRisk: {
    riskBasis: { from: '2026-09-01', to: '2026-09-30', resolution: 'DAILY', limitations: [] },
    minimumBalance: 345678,
    minimumBalanceAt: '2026-09-10',
    minimumReserveAmount: 400000,
    maximumShortfall: 0,
    minimumReserveMargin: -54322,
  },
  monthlyRisk: {
    riskBasis: { from: '2026-09', to: '2027-08', resolution: 'MONTHLY', limitations: [] },
    minimumMonthEndBalance: 456789,
    minimumMonthEndBalanceMonth: '2026-09',
    reserveBreachMonthCount: 0,
    maximumMonthEndShortfall: 0,
  },
  currentMonthBasis: {},
  historicalActualMonthly: [],
  scenarioMonthly: monthly,
  baselineMonthly: monthly.map((m) => ({ ...m, netCashFlow: 223456 })),
  causeContributions: [
    { cardId: 'card_real', label: '계산된 카드 영향', impactAmount: -654321, share: 1 },
  ],
  improvementSuggestions: [
    {
      suggestionId: 'opt_real',
      candidateResultId: id,
      change: '저장된 개선안',
      minimumBalance: 555555,
      minimumBalanceDelta: 209877,
      evidence: ['저장된 탐색 근거'],
      limitations: [],
      rank: 1,
    },
  ],
  dataBasis: { limitations: ['과거 실적은 미제공'] },
}
function stub(read: () => Promise<Response> = async () => Response.json(report), explain?: () => Promise<Response>) {
  const fetcher = vi.fn((input: RequestInfo | URL, _init?: RequestInit) => {
    const url = String(input)
    if (url.endsWith('/businesses'))
      return Promise.resolve(
        Response.json({
          content: [
            {
              businessId: 'biz_real',
              primaryStoreId: 'str_real',
              name: '실제 가게',
              role: 'OWNER',
            },
          ],
        }),
      )
    if (url.endsWith('/explanation'))
      return explain ? explain() : Promise.resolve(Response.json({ code: 'AI_UNAVAILABLE' }, { status: 503 }))
    if (url.endsWith('/daily'))
      return Promise.resolve(
        Response.json({
          resultId: id,
          basis,
          granularity: 'DAILY',
          dailyRisk: report.dailyRisk,
          days: [
            {
              date: '2026-09-10',
              startingBalance: 345700,
              cashIn: 0,
              cashOut: 22,
              endingBalance: 345678,
              confidence: 'LOW',
              events: [
                {
                  eventId: 'cfe_real',
                  label: null,
                  direction: 'OUT',
                  amount: 22,
                  status: 'SCENARIO',
                  sourceType: 'USER_INPUT',
                },
              ],
            },
          ],
        }),
      )
    return read()
  })
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}
beforeEach(() => {
  useSession.getState().signIn(
    {
      accessToken: 'result-token',
      refreshToken: 'refresh',
      user: { userId: 'usr_result', email: null, nickname: '사장님' },
    },
    false,
  )
  useSelectedBusiness.getState().select('biz_real')
})
afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
})
const show = () =>
  render(
    <AppProviders>
      <PublicResultReport resultId={id} />
    </AppProviders>,
  )
it('opens the lowest month and restores the selectable monthly table without substituting missing actuals', async () => {
  stub(async () =>
    Response.json({
      ...report,
      monthlyRisk: { ...report.monthlyRisk, minimumMonthEndBalanceMonth: '2026-11' },
    }),
  )
  show()
  await screen.findByText('서버가 계산한 최소 유지 잔액 미달')
  expect(screen.getByRole('button', { name: '2026년 11월 상세 보기' })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
  expect(screen.queryByRole('table', { name: '월별 비교 수치' })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '달마다 숫자로 보기' }))
  const table = screen.getByRole('table', { name: '월별 비교 수치' })
  expect(within(table).getAllByText('자료 없음')).toHaveLength(12)
  await userEvent.click(within(table).getByRole('button', { name: '2027년 1월 선택' }))
  expect(screen.getByRole('button', { name: '2027년 1월 상세 보기' })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
  await userEvent.click(screen.getByRole('button', { name: '표 접기' }))
  expect(screen.queryByRole('table', { name: '월별 비교 수치' })).not.toBeInTheDocument()
})
it('reads SIM-02 independently of AI failures and renders stored cash metrics without invented observed cash or P&L', async () => {
  const fetcher = stub()
  show()
  expect(await screen.findByText('서버가 계산한 최소 유지 잔액 미달')).toBeVisible()
  // 만원 단위로 반올림해 적고, 정확한 원 단위는 title 에 남긴다.
  expect(screen.getByTitle('345,678원')).toHaveTextContent(/^35만원$/)
  expect(screen.getByTitle('456,789원')).toHaveTextContent(/^46만원$/)
  expect(screen.getByText('계산된 카드 영향')).toBeVisible()
  expect(screen.getByText('-654,321원')).toBeVisible()
  expect(screen.getByText('저장된 개선안')).toBeVisible()
  expect(screen.getByText('마지막 확인 잔액은 제공되지 않았어요.')).toBeVisible()
  expect(screen.getByRole('img', { name: /월별 순현금흐름/ })).toBeVisible()
  expect(screen.getByRole('checkbox', { name: '기본 예상도 보기' })).not.toBeChecked()
  expect(screen.getByRole('button', { name: '이 계획을 목표로 저장' })).toBeDisabled()
  const call = fetcher.mock.calls.find(([url]) => String(url).endsWith(id))!
  expect(call[0]).toBe(`/api/v1/businesses/biz_real/stores/str_real/simulation-results/${id}`)
  expect(new Headers(call[1]?.headers).get('Authorization')).toBe('Bearer result-token')
})
it('labels card impacts in plain words and says "no better placement" once (Spec 2026-09-26 3)', async () => {
  stub(async () => Response.json({ ...report, improvementSuggestions: [] }))
  show()
  expect(await screen.findByText('카드마다 1년 동안 통장에 주는 영향이에요.')).toBeVisible()
  expect(screen.getByText('이 카드로 달라지는 돈')).toBeVisible()
  expect(screen.queryByText('저장된 결과의 기여 금액')).not.toBeInTheDocument()
  expect(screen.queryByText('같은 저장 결과의 카드·요인별 기여 금액이에요.')).not.toBeInTheDocument()
  expect(screen.getAllByText('지금은 더 나은 배치를 찾지 못했어요.')).toHaveLength(1)
  expect(screen.queryByText(/개선안이 아직/)).not.toBeInTheDocument()
})
it('titles the panel "다른 후보 배치" and draws stored month-end bars per candidate (Spec 2026-09-28)', async () => {
  const candidateMonthly = (balances: number[]) =>
    monthly.map((m, i) => ({ month: m.month, endingBalance: balances[i] ?? 500000 }))
  const suggestion = report.improvementSuggestions[0]!
  stub(async () =>
    Response.json({
      ...report,
      improvementSuggestions: [
        { ...suggestion, monthlyEndingBalances: candidateMonthly([-10000, 300000]) },
        { ...suggestion, suggestionId: 'opt_2', change: '두 번째 후보', rank: 2, monthlyEndingBalances: null },
      ],
    }),
  )
  show()
  expect(await screen.findByRole('heading', { name: '다른 후보 배치' })).toBeVisible()
  const chart = await screen.findByRole('img', { name: '지금 배치와 이 후보의 월말 잔액 비교' })
  const fills = [...chart.querySelectorAll('rect')].map((r) => r.getAttribute('fill'))
  expect(fills).toHaveLength(24)
  // 0원 미만은 빨강, 최소 유지 잔액(400,000원) 미만은 주황, 나머지는 초록 — 지금 배치는 회색
  expect(fills.slice(0, 6)).toEqual(['#c9c4bc', '#e8442c', '#c9c4bc', '#e0903a', '#c9c4bc', '#0e7a50'])
  await userEvent.click(screen.getByRole('button', { name: '다음 안 보여주기' }))
  expect(screen.getByText('두 번째 후보')).toBeVisible()
  expect(screen.queryByRole('img', { name: '지금 배치와 이 후보의 월말 잔액 비교' })).not.toBeInTheDocument()
})
it.each([
  [{ monthStartBalance: 5_600_000, actualCashIn: 2_600_001, actualCashOut: 1_900_000 }, '6,300,001원'],
  [{ monthStartBalance: -100_000, actualCashIn: 10_001, actualCashOut: 20_000 }, '-109,999원'],
  [{ monthStartBalance: 0, actualCashIn: 0, actualCashOut: 0 }, '0원'],
])('shows exact frozen observed cash from SIM-02, including a negative balance', async (amounts, expected) => {
  const fetcher = stub(async () => Response.json({
    ...report,
    basis: { ...basis, baseDate: '2026-09-05' },
    currentMonthBasis: { month: '2026-09', actualThrough: '2026-09-04', ...amounts },
  }))
  show()
  const scenes = within(screen.getByRole('region', { name: '잔액 세 장면' }))
  expect(await scenes.findByTitle(expected)).toBeVisible()
  expect(scenes.getByText(/9월 4일까지 확인된 현금 잔액/)).toBeVisible()
  expect(fetcher.mock.calls.some(([url]) => String(url).includes('/twins/current'))).toBe(false)
})
it('uses the date portion of a frozen ISO timestamp without shifting the observed day', async () => {
  stub(async () => Response.json({
    ...report,
    basis: { ...basis, baseDate: '2026-09-05' },
    currentMonthBasis: {
      month: '2026-09', actualThrough: '2026-09-04T23:59:59+09:00',
      monthStartBalance: 5_600_000, actualCashIn: 2_600_001, actualCashOut: 1_900_000,
    },
  }))
  show()
  const scenes = within(screen.getByRole('region', { name: '잔액 세 장면' }))
  expect(await scenes.findByTitle('6,300,001원')).toBeVisible()
  expect(scenes.getByText(/9월 4일까지 확인된 현금 잔액/)).toBeVisible()
})
it.each([
  ['missing amount', { actualCashOut: null }],
  ['missing date', { actualThrough: undefined }],
  ['different basis month', { month: '2026-10' }],
  ['different observed month', { actualThrough: '2026-08-31' }],
  ['observed date after result date', { actualThrough: '2026-09-06' }],
  ['unsafe total', { monthStartBalance: Number.MAX_SAFE_INTEGER, actualCashIn: 1, actualCashOut: 0 }],
])('keeps last observed cash unknown when frozen basis has %s', async (_reason, patch) => {
  stub(async () => Response.json({
    ...report,
    basis: { ...basis, baseDate: '2026-09-05' },
    currentMonthBasis: {
      month: '2026-09', actualThrough: '2026-09-04',
      monthStartBalance: 5_600_000, actualCashIn: 2_600_000, actualCashOut: 1_900_000,
      ...patch,
    },
  }))
  show()
  await screen.findByText('서버가 계산한 최소 유지 잔액 미달')
  const first = screen.getByText('마지막으로 확인한 통장 잔액').closest('.rc-cash-card')!
  expect(within(first as HTMLElement).getByText('자료 없음')).toBeVisible()
  expect(within(first as HTMLElement).getByText('마지막 확인 잔액은 제공되지 않았어요.')).toBeVisible()
})
it('hides internal limitation codes and refs, maps known backend sentences and says dates in words', async () => {
  stub(async () =>
    Response.json({
      ...report,
      dailyRisk: {
        ...report.dailyRisk,
        minimumBalanceAt: '2026-10-12',
        riskBasis: {
          ...report.dailyRisk.riskBasis,
          limitations: ['CURRENT_DAY_COVERAGE_UNKNOWN', 'HELD_CARD_RECONCILIATION_UNCONFIRMED'],
        },
      },
      monthlyRisk: {
        ...report.monthlyRisk,
        riskBasis: { ...report.monthlyRisk.riskBasis, limitations: ['TWELVE_MONTH_ACCURACY_NOT_VALIDATED'] },
      },
      dataBasis: {
        limitations: [
          'AUTOMATIC_ESTIMATE_NOT_USER_APPROVAL',
          '부채 상환의 원금·이자 분리를 제공하지 않습니다. 상환 방식별 상각 규칙이 계약에 없어 추정하지 않았습니다. 잔액·이율·월 상환액으로 직접 전개하십시오',
          '반복 현금흐름이 비어 있습니다. 상대방명 정규화 규칙이 없어 반복 후보가 만들어지지 않습니다',
          '카드 정산 입금일은 과거 평균으로 잡았어요 (OI-053)',
        ],
      },
    }),
  )
  show()
  await screen.findByText('서버가 계산한 최소 유지 잔액 미달')
  // 코드뿐인 목록은 한 줄로만 알린다.
  expect(screen.queryAllByText('자동 예상이라 실제와 다를 수 있어요.')).toHaveLength(0)
  expect(screen.queryByText('대출 상환액은 원금과 이자를 나누지 않고 한 번에 반영했어요.')).not.toBeInTheDocument()
  expect(screen.queryByText('매달 반복되는 거래는 아직 따로 묶지 않았어요.')).not.toBeInTheDocument()
  expect(screen.queryByText('카드 정산 입금일은 과거 평균으로 잡았어요')).not.toBeInTheDocument()
  for (const hidden of [
    /CURRENT_DAY_COVERAGE_UNKNOWN/,
    /HELD_CARD_RECONCILIATION_UNCONFIRMED/,
    /TWELVE_MONTH_ACCURACY_NOT_VALIDATED/,
    /AUTOMATIC_ESTIMATE_NOT_USER_APPROVAL/,
    /OI-053/,
    /직접 전개하십시오/,
    /정규화 규칙/,
  ])
    expect(screen.queryByText(hidden)).not.toBeInTheDocument()
  expect(screen.getByText('2026년 9월 기준 · 최종 결과')).toBeInTheDocument()
  expect(screen.getByText('10월 12일 · 30일 일별 최저 잔액')).toBeInTheDocument()
  expect(screen.getByText('2027년 8월 · 월말 잔액')).toBeInTheDocument()
  expect(screen.queryByText(/기준월 2026-09/)).not.toBeInTheDocument()
})
it('keeps the result summary without removed evidence sections or daily drilldown', async () => {
  const fetcher = stub()
  show()
  await screen.findByText('서버가 계산한 최소 유지 잔액 미달')
  for (const label of ['월말 위험과 계산 기준 확인', '30일 일별 흐름 확인', '이 결과는 무엇을 바탕으로 했나요?', '계산 결과의 기준과 한계 보기', '계산에 사용한 자료와 조건 보기']) {
    expect(screen.queryByText(label)).not.toBeInTheDocument()
  }
  expect(fetcher.mock.calls.some(([u]) => String(u).endsWith('/daily'))).toBe(false)
})
it('failed revalidation hides prior financial facts and permits an explicit retry', async () => {
  let missing = false
  stub(async () =>
    missing ? Response.json({ code: 'RESULT_NOT_FOUND' }, { status: 404 }) : Response.json(report),
  )
  show()
  await screen.findByText('계산된 카드 영향')
  missing = true
  await act(async () => {
    await queryClient.invalidateQueries({ queryKey: ['simulation-result'] })
  })
  const retry = await screen.findByRole('button', { name: '계산 결과 다시 불러오기' })
  expect(screen.queryByText('계산된 카드 영향')).not.toBeInTheDocument()
  expect(screen.queryByTitle('345,678원')).not.toBeInTheDocument()
  missing = false
  await userEvent.click(retry)
  expect(await screen.findByText('계산된 카드 영향')).toBeVisible()
})
it.each([
  { resultId: 'res_other' },
  { summary: { ...report.summary, endingBalance: Number.MAX_SAFE_INTEGER + 1 } },
  { scenarioMonthly: [...monthly].reverse() },
])(
  'rejects invalid result identity, unsafe money or a mismatched month axis: %j',
  async (invalid) => {
    stub(async () =>
      Response.json({
        ...report,
        ...invalid,
      }),
    )
    show()
    await screen.findByRole('button', { name: '계산 결과 다시 불러오기' })
    expect(screen.queryByText('계산된 카드 영향')).not.toBeInTheDocument()
  },
)
it('does not label an unevaluable goal as zero shortfall months', async () => {
  stub(async () =>
    Response.json({
      ...report,
      goalEvaluation: {
        status: 'NOT_EVALUABLE',
        riskResolution: 'MONTHLY',
        shortfallMonthCount: 0,
        limitations: ['매출 없음'],
      },
    }),
  )
  show()
  expect(await screen.findByText('평가에 필요한 자료가 부족해요.')).toBeVisible()
  expect(screen.queryByText('목표 미달 0개월')).not.toBeInTheDocument()
})
it('names the net-cashflow reserve goal for V8 results instead of the month-end balance goal (BR-046)', async () => {
  stub(async () =>
    Response.json({
      ...report,
      operatingPolicy: {
        profileType: 'KEEP_RESERVE',
        reserveRatio: 0.3,
        basis: 'BASELINE_NET_CASHFLOW',
        targetMetric: 'MONTH_NET_CASHFLOW',
        policyVersion: 'V8_20260924',
      },
      goalEvaluation: {
        status: 'TARGET_SHORTFALL',
        riskResolution: 'MONTHLY',
        shortfallMonthCount: 5,
        limitations: [],
      },
    }),
  )
  show()
  expect(await screen.findByText('그 달 순현금흐름이 남길 목표에 못 미친 달이 있어요.')).toBeVisible()
  expect(screen.getByText('목표 미달 5개월')).toBeVisible()
  expect(screen.queryByText('월말 보유 목표에 미달하는 달이 있어요.')).not.toBeInTheDocument()
})
it('logout suppresses a late financial response', async () => {
  let resolve!: (r: Response) => void
  const fetcher = stub(
    () =>
      new Promise((r) => {
        resolve = r
      }),
  )
  show()
  await waitFor(() => expect(fetcher.mock.calls.some(([u]) => String(u).endsWith(id))).toBe(true))
  act(() => useSession.getState().clear())
  await act(async () => resolve(Response.json(report)))
  expect(screen.queryByText('계산된 카드 영향')).not.toBeInTheDocument()
})

// 운영 응답 그대로: dataSyncedAt null, whatIf 빈 문자열. 이 모양을 거절해 "결과 설명을 불러오지 못했어요" 가 떴다.
it('shows a verified explanation even when the data sync time is missing', async () => {
  stub(undefined, async () =>
    Response.json({
      resultId: id,
      explanationStatus: 'VERIFIED',
      when: '최저 잔액 시점: 2026-09-10',
      howMuch: '최저 잔액은 345,678원이며, 최대 부족액은 0원입니다.',
      why: [{ cardId: 'card_real', label: '계산된 카드 영향', impactAmount: -654321, share: 1 }],
      whatIf: '',
      basis: { twinVersion: 3, scenarioVersion: 2, engineVersion: '1', dataSyncedAt: null, assumptions: [] },
      verification: { checkedFigures: 4, mismatchCount: 0 },
      limitations: ['이 설명은 시뮬레이션 결과에 기반한 것입니다.'],
      notice: '개선안은 아직 제공되지 않습니다.',
    }),
  )
  show()
  expect(await screen.findByText(/최저 잔액 시점: 2026-09-10/)).toBeVisible()
  expect(screen.queryByText('결과 설명을 불러오지 못했어요.')).not.toBeInTheDocument()
  expect(screen.queryByText(/자료 기준/)).not.toBeInTheDocument()
})
