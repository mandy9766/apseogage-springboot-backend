import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { TwinAssumptionsDialog } from './TwinAssumptionsDialog'
import { PaymentFields } from './AssumptionFields'
import { settlementApi } from '@/features/settlement-review/api'
import { decimal } from './decimal'
import type { PaymentDraft } from './assumptions'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})
it('keeps details collapsed and confirms absent payments only on explicit action', async () => {
  dialog()
  for (const name of ['운영비', '매출 입금', '추가 지급']) {
    expect(screen.getByRole('heading', { name })).toBeVisible()
  }
  expect(screen.getByLabelText('현금 범위 확인')).toBeVisible()
  expect(screen.getByLabelText('당일 남은 매출 (원)')).toBeVisible()
  expect(screen.getByLabelText('대출 지급 확인')).toHaveValue('UNKNOWN')
  expect(screen.getByLabelText('월 매출 성장률 (%)').closest('details')).not.toHaveAttribute('open')
  await userEvent.click(screen.getByRole('button', { name: '추가 지급 없음' }))
  for (const label of ['대출 지급 확인', '세금 지급 확인', '기타 지급 확인']) {
    expect(screen.getByLabelText(label)).toHaveValue('NONE')
  }
  expect(screen.getByLabelText('현금 범위 확인')).toHaveValue('UNKNOWN')
  expect(
    screen.getByLabelText('불완전한 POS 과거 자료를 매출 전망에 사용하는 데 동의해요'),
  ).not.toBeChecked()
})
it('exposes an unresolved payment even after operating costs are confirmed', async () => {
  dialog()
  await userEvent.click(screen.getByText('운영비 상세 수정'))
  await userEvent.click(screen.getByRole('button', { name: '운영 비용 추가' }))
  fireEvent.change(screen.getByLabelText('월 고정 금액'), { target: { value: '250000' } })
  fireEvent.change(screen.getByLabelText('지급일'), { target: { value: '10' } })
  await userEvent.selectOptions(screen.getByLabelText('운영 비용 확인'), 'CONFIRMED')
  const card = within(screen.getByRole('region', { name: '운영비' }))
  expect(card.getByText('확인 필요')).toBeVisible()
  expect(card.getByText(/매월 10일 · 이번 달 지급 확인 필요/)).toBeVisible()
  await userEvent.click(card.getByText('지급 상태 1건 확인'))
  expect(screen.getByLabelText('기준월 지급 상태')).not.toBeVisible()
  await userEvent.click(card.getByText('지급 상태 1건 확인'))
  await userEvent.selectOptions(screen.getByLabelText('기준월 지급 상태'), 'PAID')
  expect(card.getByText('확인됨')).toBeVisible()
  expect(card.getByText(/매월 10일 · 이번 달 지급 완료/)).toBeVisible()
})
// 폼이 관측된 정산에서 조건을 역산해 제안하므로 REC-01 조회를 쓴다 (Spec 2026-09-22 §A).
// 실제 앱은 AppProviders 가 항상 감싼다. 조회가 실패해도 폼은 열려야 한다 — 그 상태로 검증한다.
function dialog(onClose = vi.fn(), basis?: unknown, provenance?: unknown, estimated?: unknown) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const view = render(
    <QueryClientProvider
      client={client}
    >
      <TwinAssumptionsDialog
        scope={{ userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }}
        twin={{ baseDate: '2026-09-16', twinVersion: 18 }}
        baseline={
          {
            minimumReserveAmount: 3000,
            forecastBasis: basis,
            estimationProvenance: provenance,
            estimatedAssumptions: estimated,
          } as never
        }
        onClose={onClose}
        onSaved={vi.fn()}
      />
    </QueryClientProvider>,
  )
  return { ...view, client }
}

function delayedSettlement() {
  type Result = Awaited<ReturnType<typeof settlementApi.settlements>>
  let resolve!: (value: Result) => void
  const response = new Promise<Result>((complete) => { resolve = complete })
  const request = vi.spyOn(settlementApi, 'settlements').mockReturnValue(response)
  return {
    request,
    response,
    resolve: () => resolve({
      content: [{
        settlementId: 'sch_1', platform: 'CARD', salesDate: '2026-09-14',
        grossSalesAmount: 10000, feeAmount: 250, deductionAmount: 0,
        expectedSettlementAmount: 9750, expectedSettlementDate: '2026-09-16',
        actualDepositAmount: null, actualDepositDate: null, settlementDiffAmount: null,
        settlementLagDays: null, reconciliationStatus: 'PENDING', cashFlowStatus: 'EXPECTED',
      }],
      summary: { expectedTotal: 9750, depositedTotal: 0, unmatchedCount: 1, averageLagDays: null },
    }),
  }
}

const baselineEstimate = {
  effectiveFrom: '2026-09-01', effectiveTo: '2027-08-31',
  revenue: {
    monthlyGrowthRate: decimal('0.05'), seasonality: {}, closedDates: [],
    currentDay: { date: '2026-09-16', remainingRevenue: 1234 },
  },
  costs: [], receipts: [], otherPayments: [], taxReserveAmount: 0,
}

it.each([
  ['documented marker', {
    inputVersion: 3, origin: 'SYSTEM_ESTIMATED', scheduleMode: 'SOURCE_DOCUMENTED', evidence: [],
  }],
  ['baseline estimate without marker', undefined],
])('keeps %s receipts empty after manual replacement and a late settlement', async (_label, provenance) => {
  const query = delayedSettlement()
  const view = dialog(vi.fn(), undefined, provenance, baselineEstimate)
  await waitFor(() => expect(query.request).toHaveBeenCalledOnce())
  expect(screen.getByRole('button', { name: '직접 조건으로 바꾸기' })).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: '직접 조건으로 바꾸기' }))
  expect(screen.getByLabelText('당일 남은 매출 (원)')).toHaveValue('1234')
  const receipts = within(screen.getByRole('region', { name: '매출 입금' }))
  expect(receipts.getByText('입금 조건을 확인해 주세요')).toBeVisible()
  await act(async () => { query.resolve(); await query.response })
  await waitFor(() => expect(view.client.getQueryState([
    'assumption-settlement-evidence', 'biz_1', 'str_1',
  ])?.status).toBe('success'))
  await waitFor(() => expect(screen.getByText(/관측된 정산 1건에서 계산/)).toBeInTheDocument())
  expect(receipts.getByText('입금 조건을 확인해 주세요')).toBeVisible()
  expect(screen.getByLabelText('정산 조건 확인')).toHaveValue('UNKNOWN')
})

it('still fills an ordinary unapproved legacy proposal from a late settlement', async () => {
  const query = delayedSettlement()
  dialog()
  await waitFor(() => expect(query.request).toHaveBeenCalledOnce())
  query.resolve()
  const receipts = within(screen.getByRole('region', { name: '매출 입금' }))
  expect(await receipts.findByText('입금 2일 · 수수료 2.5% · 비중 100%')).toBeVisible()
  expect(screen.getByLabelText('정산 조건 확인')).toHaveValue('UNKNOWN')
})
it('keeps documented automatic schedules read-only until explicit manual replacement', async () => {
  dialog(vi.fn(), undefined, {
    inputVersion: 3,
    origin: 'SYSTEM_ESTIMATED',
    scheduleMode: 'SOURCE_DOCUMENTED',
    evidence: [],
  })
  expect(screen.getByText(/원본의 주간 정산·카드 청구 일정/)).toBeVisible()
  expect(screen.queryByLabelText('입력한 가정을 확인했어요')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '이 조건으로 시작하기' })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '직접 조건으로 바꾸기' }))
  expect(screen.getByLabelText('입력한 가정을 확인했어요')).not.toBeChecked()
  expect(screen.getByLabelText('현금 범위 확인')).toHaveValue('UNKNOWN')
})
it('explains automatic evidence without treating it as user confirmation', async () => {
  dialog(vi.fn(), undefined, {
    inputVersion: 3,
    origin: 'SYSTEM_ESTIMATED',
    evidence: [
      {
        itemId: 'materials',
        origin: 'SYSTEM_ESTIMATED',
        method: '최근 재료 구매 비율',
        sourceRefs: [{ sourceRef: 'opaque-reference', observedAt: '2026-09-16T01:00:00Z' }],
        limitations: ['구매액은 실제 재료 소비액과 다를 수 있어요.'],
      },
    ],
  })
  await userEvent.click(screen.getByText('자동 예상의 근거'))
  expect(screen.getByText('최근 재료 구매 비율')).toBeVisible()
  expect(screen.getByText(/구매액은 실제 재료 소비액과/)).toBeVisible()
  expect(screen.queryByText('opaque-reference')).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '직접 조건으로 바꾸기' }))
  expect(screen.getByLabelText('현금 범위 확인')).toHaveValue('UNKNOWN')
  expect(screen.getByLabelText('입력한 가정을 확인했어요')).not.toBeChecked()
})
it('groups repeated evidence, translates caveats, and hides raw schedule structs', async () => {
  const sourceRefs = (count: number) => Array.from({ length: count }, (_, index) => ({
    sourceRef: `opaque-${index}`, observedAt: '2026-09-16T01:00:00Z',
  }))
  const repeated = (itemId: string, count: number) => ({
    itemId, origin: 'SYSTEM_ESTIMATED', method: '같은 달의 관측을 평균했어요.',
    sourceRefs: sourceRefs(count), limitations: ['RECURRENCE_CONTINUATION_ESTIMATED'],
  })
  dialog(vi.fn(), undefined, {
    inputVersion: 3, origin: 'SYSTEM_ESTIMATED', scheduleMode: 'SOURCE_DOCUMENTED',
    evidence: [
      repeated('utility-2026-09', 1),
      repeated('utility-2026-10', 1),
      repeated('utility-2026-11', 2),
      { itemId: 'confirmed-2026-09', origin: 'USER_CONFIRMED',
        method: '같은 달의 관측을 평균했어요.', sourceRefs: sourceRefs(1), limitations: [] },
      { itemId: 'source-schedules', origin: 'SOURCE_DOCUMENTED',
        method: '원본 정산 기간·영업일 지연과 카드 마감일·다음 달 결제일을 사용합니다. 실행에는 날짜별 futureCash만 사용합니다. [SettlementTerms[channel=CARD]] [CardTerms[cardRef=hidden]]',
        sourceRefs: sourceRefs(2), limitations: ['SYNTHETIC_WEEKEND_ONLY_CALENDAR'] },
      { itemId: 'new-caveat', origin: 'SYSTEM_ESTIMATED', method: '새 계산 방식',
        sourceRefs: [], limitations: ['NEW_RATE_LIMITATION'] },
    ],
  })
  await userEvent.click(screen.getByText('자동 예상의 근거'))
  expect(screen.getAllByText('같은 달의 관측을 평균했어요.')).toHaveLength(2)
  expect(screen.getByText(/항목 3개 · 근거 연결 4건/)).toBeVisible()
  expect(screen.getByText('반복 지출이 앞으로도 이어진다고 추정했어요.')).toBeVisible()
  expect(screen.getByText(/원본 정산 기간과 카드 마감·결제일/)).toBeVisible()
  expect(screen.getByText(/영업일 달력은 주말만 비영업일/)).toBeVisible()
  expect(screen.queryByText(/합성/)).not.toBeInTheDocument()
  expect(screen.getByText(/NEW_RATE_LIMITATION/)).toBeVisible()
  expect(screen.queryByText(/SettlementTerms\[|CardTerms\[|futureCash/)).not.toBeInTheDocument()
})
it('keeps an empty documented source schedule readable without exposing futureCash', async () => {
  dialog(vi.fn(), undefined, {
    inputVersion: 3, origin: 'SYSTEM_ESTIMATED', scheduleMode: 'SOURCE_DOCUMENTED',
    evidence: [{
      itemId: 'source-schedules', origin: 'SOURCE_DOCUMENTED',
      method: '원본 정산 기간·영업일 지연과 카드 마감일·다음 달 결제일을 사용합니다. 실행에는 날짜별 futureCash만 사용하며 요약 지연일·지급일은 수동 조건이 아닙니다. [] []',
      sourceRefs: [], limitations: ['SYNTHETIC_WEEKEND_ONLY_CALENDAR'],
    }],
  })
  await userEvent.click(screen.getByText('자동 예상의 근거'))
  expect(screen.getByText(/원본 정산 기간과 카드 마감·결제일/)).toBeVisible()
  expect(screen.queryByText(/futureCash|\[\] \[\]/)).not.toBeInTheDocument()
  expect(screen.getByText(/영업일 달력은 주말만 비영업일/)).toBeVisible()
  expect(screen.queryByText(/합성/)).not.toBeInTheDocument()
})
it('does not claim documented schedules when automatic schedule evidence is unknown', async () => {
  dialog(vi.fn(), undefined, {
    inputVersion: 3,
    origin: 'SYSTEM_ESTIMATED',
    scheduleMode: 'UNKNOWN',
    evidence: [{ itemId: 'source-schedules', origin: 'SYSTEM_ESTIMATED',
      method: '정산·카드·납부 일정의 원본 근거 또는 지원 조건이 부족합니다. 수치 요약을 실제 지급 조건으로 사용하지 않습니다.',
      sourceRefs: [], limitations: ['SOURCE_SCHEDULE_UNKNOWN'] }],
  })
  expect(screen.getByText('지급 일정의 근거가 부족해요')).toBeVisible()
  await userEvent.click(screen.getByText('자동 예상의 근거'))
  expect(screen.getByText(/정산·카드·납부 일정의 원본 근거 또는 지원 조건이 부족합니다/)).toBeVisible()
  expect(screen.getByText('정산·카드·납부 일정의 근거를 확인하지 못했어요.')).toBeVisible()
  expect(screen.queryByText(/자동 예상은 확인 없이 사용할 수 있어요/)).not.toBeInTheDocument()
  expect(screen.queryByText('원본 지급 일정을 사용하고 있어요')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '이 조건으로 시작하기' })).not.toBeInTheDocument()
})
it('offers only frozen opaque held-card evidence with explicit treatment and cost occurrence', async () => {
  dialog(vi.fn(), {
    heldCardEvidence: [
      {
        evidenceKey: 'hce_revision_1',
        sourceId: 'ds_1',
        kind: 'TRANSACTION',
        amount: 30000,
        date: '2026-09-12',
        status: 'APPROVED',
        billed: false,
        paymentStatus: 'UNPAID',
      },
    ],
    dataProvenance: {
      kinds: ['TEST_FIXTURE'],
      testDataBased: true,
      datasets: [{ datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) }],
    },
  })
  expect(screen.queryByText(/테스트 자료 기반/)).not.toBeInTheDocument()
  expect(screen.queryByText(/Twin 18/)).not.toBeInTheDocument()
  await userEvent.click(screen.getByText('추가 지급 상세 수정'))
  await userEvent.click(screen.getByRole('button', { name: '지급 일정 추가' }))
  expect(screen.getByLabelText('보유 카드 근거')).toHaveTextContent('30,000원')
  expect(screen.queryByRole('button', { name: '추가 지급 없음' })).not.toBeInTheDocument()
  await userEvent.selectOptions(screen.getByLabelText('보유 카드 근거'), 'hce_revision_1')
  expect(screen.getByLabelText('보유 카드 처리 방식')).toHaveValue('')
})
it('clears treatment as an omitted optional field before reselecting frozen evidence', async () => {
  const update = vi.fn()
  const payment: PaymentDraft = {
    id: 'pay_1',
    category: 'OTHER',
    amount: '30000',
    dueDate: '2026-09-20',
    state: 'PENDING',
    heldCardEvidenceKey: 'hce_old',
    heldCardPaymentTreatment: 'ADDITIONAL_OBLIGATION',
  }
  const evidence = [
    {
      evidenceKey: 'hce_old',
      sourceId: 'ds_1',
      kind: 'TRANSACTION' as const,
      amount: 30000,
      date: '2026-09-12',
      status: 'APPROVED',
      billed: false,
      paymentStatus: 'UNPAID',
    },
    {
      evidenceKey: 'hce_new',
      sourceId: 'ds_2',
      kind: 'TRANSACTION' as const,
      amount: 30000,
      date: '2026-09-13',
      status: 'APPROVED',
      billed: false,
      paymentStatus: 'UNPAID',
    },
  ]
  const view = render(
    <PaymentFields
      payment={payment}
      update={update}
      remove={vi.fn()}
      twin={{} as never}
      evidence={evidence}
    />,
  )
  await userEvent.selectOptions(screen.getByLabelText('보유 카드 근거'), '')
  expect(update).toHaveBeenCalledOnce()
  expect(update.mock.calls[0]![0].heldCardPaymentTreatment).toBeUndefined()
  view.rerender(
    <PaymentFields
      payment={update.mock.calls[0]![0]}
      update={update}
      remove={vi.fn()}
      twin={{} as never}
      evidence={evidence}
    />,
  )
  await userEvent.selectOptions(screen.getByLabelText('보유 카드 근거'), 'hce_new')
  expect(update.mock.calls[1]![0].heldCardPaymentTreatment).toBeUndefined()
  expect(update.mock.calls[1]![0].heldCardEvidenceKey).toBe('hce_new')
})
it('shows unsupported decimal precision visibly and never sends a silently rounded value', async () => {
  const fetcher = vi.fn()
  vi.stubGlobal('fetch', fetcher)
  dialog()
  await userEvent.click(screen.getByText('매출 전망·기간 상세 설정'))
  fireEvent.change(screen.getByLabelText('월 매출 성장률 (%)'), {
    target: { value: '12.123456789012345678901234567890123456789' },
  })
  fireEvent.click(screen.getByLabelText('입력한 가정을 확인했어요'))
  fireEvent.click(screen.getByRole('button', { name: '이 조건으로 시작하기' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('정밀도')
  expect(screen.getByLabelText('월 매출 성장률 (%)')).toHaveValue(
    '12.123456789012345678901234567890123456789',
  )
  // 폼은 열릴 때 REC-01 을 읽어 정산 조건을 제안한다. 여기서 막아야 하는 것은 **저장**이다 —
  // 지원하지 않는 정밀도가 서버로 나가지 않는다는 것이 이 테스트의 단정이다.
  expect(fetcher.mock.calls.some(([url]) => String(url).includes('/assumptions'))).toBe(false)
  expect(screen.getByText(/서버가 확인한 최소 유지 잔액: 3,000원/)).toBeInTheDocument()
  expect(screen.getByRole('link', { name: '설정에서 확인' })).toHaveAttribute('href', '#mypage')
})
it('uses the shared focus trap, keyboard escape and opener focus restoration', async () => {
  const user = userEvent.setup()
  const close = vi.fn()
  const opener = document.createElement('button')
  opener.textContent = '열기'
  document.body.append(opener)
  opener.focus()
  const view = dialog(close)
  expect(screen.getByRole('dialog', { name: '기본 예상 가정 확인' })).toContainElement(
    document.activeElement as HTMLElement,
  )
  await user.keyboard('{Escape}')
  expect(close).toHaveBeenCalledOnce()
  view.unmount()
  await waitFor(() => expect(opener).toHaveFocus())
  opener.remove()
})
// 엔진 예정 항목은 공개 ID 가 없는 표시 전용이라 대체 선택지가 아니다 (S15P21A308-493).
it('never offers upcoming estimated cashflows as a replaceable scheduled payment', () => {
  const payment: PaymentDraft = { id: 'pay_1', category: 'OTHER', amount: '1', dueDate: '2026-10-20', state: 'PENDING' }
  render(
    <PaymentFields
      payment={payment}
      update={vi.fn()}
      remove={vi.fn()}
      twin={
        {
          scheduledCashflows: [
            { scheduledCashflowId: 'cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG', direction: 'OUT', category: 'RENT', amount: 500000, expectedAt: '2026-10-05T00:00:00Z', reconciliationStatus: 'UNMATCHED' },
          ],
          upcomingEstimatedCashflows: [
            { date: '2026-10-20', direction: 'OUT', amount: 1125000, kind: 'LOAN_REPAYMENT', label: '대출 상환' },
          ],
        } as never
      }
    />,
  )
  const options = within(screen.getByLabelText('대체할 예정 지급')).getAllByRole('option')
  expect(options.map((option) => option.getAttribute('value'))).toEqual(['', 'cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG'])
  expect(screen.queryByText(/대출 상환|1125000/)).not.toBeInTheDocument()
})
