import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/client'
import { RecurringReview } from '../RecurringReview'
import { modifiedDecision } from '../model'
import type { Candidate, CandidatePage, ReviewApi, Scope } from '../model'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})
const scope: Scope = { businessId: 'biz_1', storeId: 'str_1', contextKey: 'user_1' }
const candidate: Candidate = {
  candidateId: 'rp_1',
  status: 'DETECTED',
  suggestedCategory: 'UNCLASSIFIED',
  averageAmount: 12000,
  counterparty: '카페',
  needsReview: true,
  reviewReason: 'UNCLASSIFIED',
  frequency: { type: 'MONTHLY' },
  occurrenceCount: 3,
  evidenceTransactions: [],
}
const evidenceCandidate: Candidate = {
  ...candidate,
  suggestedCategory: 'RENT',
  evidenceTransactions: [
    { transactionId: 'cfe_1', occurredAt: '2026-09-01T09:00:00+09:00', amount: 12000 },
  ],
}
const evidenceTransaction = {
  eventId: 'cfe_1',
  eventType: 'BANK_TRANSACTION',
  direction: 'OUT',
  amount: 12000,
  status: 'OBSERVED',
  occurredAt: '2026-09-01T09:00:00+09:00',
  expectedAt: null,
  category: 'UNKNOWN',
  counterparty: '박○○',
  memo: '실제 거래',
  sourceType: 'BANK',
  sourceId: 'origin_1',
  recurringPatternId: 'rp_1',
  confidence: null,
  classificationSource: 'UNCLASSIFIED',
  needsReview: true,
  excluded: true,
  twinVersion: null,
  oneTime: false,
}
const exactTransactionPage = (transaction = evidenceTransaction) => ({
  content: [transaction],
  page: { number: 0, size: 1, totalElements: 1, totalPages: 1, hasNext: false },
  summary: { totalIn: 0, totalOut: 12000, unclassifiedCount: 1 },
})
const page = (rows: Candidate[] = [candidate]): CandidatePage => ({
  content: rows,
  page: { number: 0, size: 20, totalElements: rows.length, totalPages: 1 },
})
function api(): ReviewApi {
  return {
    list: vi.fn().mockResolvedValue(page()),
    decide: vi.fn().mockResolvedValue({ twinRebuildRequired: true }),
    bulk: vi
      .fn()
      .mockResolvedValue({
        confirmedCount: 1,
        failedCount: 0,
        failures: [],
        twinRebuildRequired: true,
      }),
  }
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })
  return { promise, resolve }
}

describe('반복 후보 확인', () => {
  it('근거 거래를 정확 조회하고 후보 분류가 아닌 실제 거래 분류로 공용 편집기를 연다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(page([evidenceCandidate]))
    const fetcher = vi.fn().mockResolvedValue(Response.json(exactTransactionPage()))
    vi.stubGlobal('fetch', fetcher)
    render(<RecurringReview binding={{ scope, api: service }} />)

    await userEvent.click(await screen.findByText(/탐지 근거 보기/))
    await userEvent.click(screen.getByRole('button', { name: /근거 거래 수정/ }))

    expect(await screen.findByRole('dialog')).toHaveTextContent('실제 거래')
    expect(screen.getByRole('button', { name: /미분류/ })).toHaveAttribute('aria-pressed', 'true')
    expect(fetcher).toHaveBeenCalledWith(
      '/api/v1/businesses/biz_1/stores/str_1/transactions?eventId=cfe_1&excluded=true&page=0&size=1',
      expect.objectContaining({ signal: expect.any(AbortSignal) }),
    )
  })

  it('후보 상세에서 중첩 대화상자 없이 근거 거래 편집기로 전환한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(page([evidenceCandidate]))
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(exactTransactionPage())))
    render(<RecurringReview binding={{ scope, api: service }} />)

    await userEvent.click(await screen.findByText('확인·수정'))
    await userEvent.click(screen.getByRole('button', { name: /근거 거래 수정/ }))

    await waitFor(() => expect(screen.getAllByRole('dialog')).toHaveLength(1))
    expect(screen.getByRole('dialog')).toHaveTextContent('실제 거래')
  })

  it('후보 상세의 날짜·금액으로 구분된 두 번째 근거 거래를 정확히 선택한다', async () => {
    const service = api()
    const withTwoEvidence: Candidate = {
      ...evidenceCandidate,
      evidenceTransactions: [
        ...evidenceCandidate.evidenceTransactions,
        { transactionId: 'cfe_2', occurredAt: '2026-09-08T09:00:00+09:00', amount: 13000 },
      ],
    }
    vi.mocked(service.list).mockResolvedValue(page([withTwoEvidence]))
    const fetcher = vi.fn((input: RequestInfo | URL) => {
      const eventId = String(input).includes('eventId=cfe_2') ? 'cfe_2' : 'cfe_1'
      return Promise.resolve(
        Response.json(
          exactTransactionPage({ ...evidenceTransaction, eventId, amount: eventId === 'cfe_2' ? 13000 : 12000 }),
        ),
      )
    })
    vi.stubGlobal('fetch', fetcher)
    render(<RecurringReview binding={{ scope, api: service }} />)

    await userEvent.click(await screen.findByText('확인·수정'))
    await userEvent.click(
      screen.getByRole('button', { name: /근거 거래 수정.*2026-09-08.*13,000원/ }),
    )

    expect(await screen.findByRole('dialog')).toHaveTextContent('13,000원')
    expect(fetcher).toHaveBeenCalledWith(
      '/api/v1/businesses/biz_1/stores/str_1/transactions?eventId=cfe_2&excluded=true&page=0&size=1',
      expect.anything(),
    )
  })

  it('분류만 이번 거래에 저장하고 후보 목록과 선택을 새로고침한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(page([evidenceCandidate]))
    const fetcher = vi.fn((_input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'PATCH')
        return Promise.resolve(
          Response.json({
            transactionId: 'cfe_1',
            category: 'UNKNOWN',
            classificationSource: 'USER_INPUT',
            excluded: true,
            appliedScope: 'THIS_ONLY',
            affectedTransactionCount: 1,
            createdRule: null,
            memo: '실제 거래',
            twinRebuildRequired: true,
            oneTime: false,
          }),
        )
      return Promise.resolve(Response.json(exactTransactionPage()))
    })
    vi.stubGlobal('fetch', fetcher)
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByLabelText('카페 선택'))
    await userEvent.click(screen.getByText(/탐지 근거 보기/))
    await userEvent.click(screen.getByRole('button', { name: /근거 거래 수정/ }))
    await userEvent.click(await screen.findByRole('button', { name: '인건비' }))
    await userEvent.click(screen.getByRole('button', { name: '이번 거래만 변경' }))

    await waitFor(() => expect(service.list).toHaveBeenCalledTimes(2))
    expect(screen.getByText('0건 선택')).toBeInTheDocument()
    const patch = fetcher.mock.calls.find(([, init]) => init?.method === 'PATCH')?.[1]
    expect(JSON.parse(patch?.body as string)).toEqual({ applyScope: 'THIS_ONLY', category: 'PAYROLL' })
  })

  it('불확실한 저장은 재전송하지 않고 편집기를 닫아 실제 거래와 후보를 다시 읽는다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(page([evidenceCandidate]))
    let exactReads = 0
    let patches = 0
    const fetcher = vi.fn((_input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'PATCH') {
        patches += 1
        return Promise.reject(new TypeError('network'))
      }
      exactReads += 1
      return Promise.resolve(
        Response.json(
          exactTransactionPage(
            exactReads === 1 ? evidenceTransaction : { ...evidenceTransaction, oneTime: false },
          ),
        ),
      )
    })
    vi.stubGlobal('fetch', fetcher)
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText(/탐지 근거 보기/))
    await userEvent.click(screen.getByRole('button', { name: /근거 거래 수정/ }))
    await userEvent.click(await screen.findByRole('button', { name: '인건비' }))
    await userEvent.click(screen.getByRole('button', { name: '이번 거래만 변경' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    await waitFor(() => expect(service.list).toHaveBeenCalledTimes(2))
    expect(await screen.findByText(/실제 거래 상태를 다시 확인했습니다/)).toBeInTheDocument()
    expect(patches).toBe(1)
    expect(exactReads).toBe(2)
    expect(screen.queryByText(/건을 저장했습니다/)).not.toBeInTheDocument()
  })

  it('근거 조회의 같은 틱 중복 클릭과 매장 전환 뒤 늦은 응답을 모두 폐기한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(page([evidenceCandidate]))
    const read = deferred<Response>()
    const fetcher = vi.fn().mockReturnValue(read.promise)
    vi.stubGlobal('fetch', fetcher)
    const view = render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText(/탐지 근거 보기/))
    const edit = screen.getByRole('button', { name: /근거 거래 수정/ })
    fireEvent.click(edit)
    fireEvent.click(edit)
    expect(fetcher).toHaveBeenCalledTimes(1)

    view.rerender(
      <RecurringReview binding={{ scope: { ...scope, storeId: 'str_2' }, api: service }} />,
    )
    read.resolve(Response.json(exactTransactionPage()))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it('근거 조회 중 후보 편집 전환을 직렬화하고 거래 저장 뒤 이전 후보 편집을 남기지 않는다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(page([evidenceCandidate]))
    const read = deferred<Response>()
    vi.stubGlobal(
      'fetch',
      vi.fn((_input: RequestInfo | URL, init?: RequestInit) => {
        if (init?.method === 'PATCH')
          return Promise.resolve(
            Response.json({
              transactionId: 'cfe_1',
              category: 'UNKNOWN',
              classificationSource: 'USER_INPUT',
              excluded: true,
              appliedScope: 'THIS_ONLY',
              affectedTransactionCount: 1,
              createdRule: null,
              memo: '실제 거래',
              twinRebuildRequired: false,
              oneTime: false,
            }),
          )
        return read.promise
      }),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)

    await userEvent.click(await screen.findByText(/탐지 근거 보기/))
    fireEvent.click(screen.getByRole('button', { name: /근거 거래 수정/ }))
    const candidateEdit = screen.getByRole('button', { name: '확인·수정' })
    expect(candidateEdit).toBeDisabled()
    fireEvent.click(candidateEdit)
    read.resolve(Response.json(exactTransactionPage()))

    await waitFor(() => expect(screen.getAllByRole('dialog', { hidden: true })).toHaveLength(1))
    expect(screen.getByRole('dialog')).toHaveTextContent('실제 거래')
    await userEvent.click(screen.getByRole('button', { name: '인건비' }))
    await userEvent.click(screen.getByRole('button', { name: '이번 거래만 변경' }))

    await waitFor(() => expect(service.list).toHaveBeenCalledTimes(2))
    expect(screen.queryByRole('dialog', { hidden: true })).not.toBeInTheDocument()
  })

  it('확정된 후보에서도 근거 거래 편집 경로를 유지한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(
      page([{ ...evidenceCandidate, status: 'CONFIRMED', confirmedCategory: 'RENT' }]),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText(/탐지 근거 보기/))
    expect(screen.getByRole('button', { name: /근거 거래 수정/ })).toBeEnabled()
    expect(screen.getByRole('button', { name: '확인·수정' })).toBeDisabled()
  })

  it('근거 변경 후보는 일괄 확인을 막지만 기존 일괄 제외는 유지한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(
      page([{ ...evidenceCandidate, reviewReason: 'EVIDENCE_CHANGED', needsReview: true }]),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)

    expect(await screen.findByText(/이전 확정값과 근거는 과거 기록/)).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText('카페 선택'))
    expect(screen.getByRole('button', { name: '선택 후보 확인' })).toBeDisabled()
    expect(screen.getByRole('button', { name: '선택 후보 제외' })).toBeEnabled()
  })
  it('미확정 AI 후보에만 분류 신뢰도와 사용자 확인 필요를 근거 옆에 표시한다', async () => {
    const service = api()
    const aiCandidate: Candidate & { detectionConfidence: number } = {
      ...candidate,
      classificationSource: 'AI_INTERPRETED',
      categoryConfidence: 0.78,
      detectionConfidence: 0.94,
      categoryReason: '비식별 거래 특징과 일치합니다.',
    }
    vi.mocked(service.list).mockResolvedValue(page([aiCandidate]))
    render(<RecurringReview binding={{ scope, api: service }} />)
    expect(
      await screen.findByText(/AI 제안 · 분류 신뢰도 78% · 사용자 확인 필요/),
    ).toHaveTextContent('비식별 거래 특징과 일치합니다.')
    expect(screen.queryByText(/분류 신뢰도 94%/)).not.toBeInTheDocument()
  })
  it.each([
    [0, 'AI 제안 · 분류 신뢰도 0% · 사용자 확인 필요'],
    [null, 'AI 제안 · 사용자 확인 필요'],
    [undefined, 'AI 제안 · 사용자 확인 필요'],
    [Number.NaN, 'AI 제안 · 사용자 확인 필요'],
    [1.5, 'AI 제안 · 사용자 확인 필요'],
  ])('AI 분류 신뢰도 %s를 허위 점수 없이 표시한다', async (confidence, message) => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(
      page([
        { ...candidate, classificationSource: 'AI_INTERPRETED', categoryConfidence: confidence },
      ]),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)
    expect(await screen.findByText(new RegExp(message))).toBeInTheDocument()
    expect(screen.queryByText(/분류 신뢰도 (?:NaN|150|undefined|null)%/)).not.toBeInTheDocument()
  })
  it.each([
    ['MERCHANT_RULE', 'DETECTED', null],
    ['USER_INPUT', 'DETECTED', null],
    ['AI_INTERPRETED', 'CONFIRMED', 'RENT'],
    ['AI_INTERPRETED', 'DETECTED', 'RENT'],
  ] as const)(
    '%s 출처의 %s 후보를 미확정 AI 제안으로 표시하지 않는다',
    async (source, status, confirmedCategory) => {
      const service = api()
      vi.mocked(service.list).mockResolvedValue(
        page([
          {
            ...candidate,
            status,
            classificationSource: source,
            confirmedCategory,
            categoryConfidence: 0.78,
            categoryReason: '분류 근거입니다.',
          },
        ]),
      )
      render(<RecurringReview binding={{ scope, api: service }} />)
      expect(await screen.findByText('분류 근거입니다.')).toBeInTheDocument()
      expect(screen.queryByText(/AI 제안|분류 신뢰도|사용자 확인 필요/)).not.toBeInTheDocument()
    },
  )
  it('금액 변동은 서로 다른 거래의 혼합으로 단정하지 않는다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(
      page([{ ...candidate, reviewReason: 'MIXED_AMOUNTS' }]),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)
    expect(
      await screen.findByText('검토 필요: 금액 변동이 커 확인이 필요합니다.'),
    ).toBeInTheDocument()
    expect(screen.queryByText(/서로 다른 금액이 섞여/)).not.toBeInTheDocument()
  })
  it('문맥이 없으면 조회하지 않고 미연결을 알린다', () => {
    render(<RecurringReview />)
    expect(screen.getByRole('status')).toHaveTextContent(
      '아직 실제 후보를 조회하거나 저장하지 않았습니다',
    )
    expect(screen.queryByText('확인·수정')).not.toBeInTheDocument()
  })
  it('조회·열기·닫기는 저장하지 않으며 확정값을 우선 표시한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(
      page([{ ...candidate, confirmedCategory: 'LEASE', confirmedAmount: 0 }]),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)
    expect(await screen.findByText('리스')).toBeInTheDocument()
    expect(screen.getByText('0원')).toBeInTheDocument()
    await userEvent.click(screen.getByText('확인·수정'))
    await userEvent.click(screen.getByRole('button', { name: '닫기' }))
    expect(service.decide).not.toHaveBeenCalled()
  })
  it('수정 값과 후보 ID를 전송하고 저장 후 재조회한다', async () => {
    const service = api()
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText('확인·수정'))
    await userEvent.selectOptions(screen.getByLabelText('분류'), 'PAYROLL')
    fireEvent.change(screen.getByLabelText('확정 금액(원)'), { target: { value: '0' } })
    fireEvent.change(screen.getByLabelText('직접 입력 명칭'), { target: { value: '급여 확인' } })
    await userEvent.click(screen.getByText('수정 내용 저장'))
    await waitFor(() =>
      expect(service.decide).toHaveBeenCalledWith(scope, 'rp_1', {
        status: 'MODIFIED',
        category: 'PAYROLL',
        amount: 0,
        label: '급여 확인',
      }),
    )
    expect(await screen.findByText(/후보 결정을 저장했습니다/)).toHaveTextContent(
      '분석 기준선 반영은 아직 완료되지 않았습니다',
    )
    await waitFor(() => expect(service.list).toHaveBeenCalledTimes(2))
  })
  it('저장 중 중복 제출을 막고 실패하면 초안을 보존한다', async () => {
    const service = api()
    const saving = deferred<{ twinRebuildRequired: boolean }>()
    vi.mocked(service.decide).mockReturnValue(saving.promise)
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText('확인·수정'))
    fireEvent.click(screen.getByText('수정 내용 저장'))
    fireEvent.click(screen.getByText('수정 내용 저장'))
    expect(service.decide).toHaveBeenCalledTimes(1)
    expect(screen.getByRole('button', { name: '닫기' })).toBeDisabled()
    saving.resolve({ twinRebuildRequired: false })
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })
  it('네트워크 실패는 성공으로 표시하지 않고 편집 초안을 남긴다', async () => {
    const service = api()
    vi.mocked(service.decide).mockRejectedValue(new Error('offline'))
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText('확인·수정'))
    fireEvent.change(screen.getByLabelText('직접 입력 명칭'), { target: { value: '보존할 초안' } })
    await userEvent.click(screen.getByText('수정 내용 저장'))
    await waitFor(() =>
      expect(within(screen.getByRole('dialog')).getByRole('alert')).toHaveTextContent(
        '목록을 새로고침',
      ),
    )
    expect(screen.getByLabelText('직접 입력 명칭')).toHaveValue('보존할 초안')
    expect(service.list).toHaveBeenCalledTimes(1)
  })
  it('서버가 검증한 수정 오류는 일반 오류로 덮지 않고 표시한다', async () => {
    const service = api()
    vi.mocked(service.decide).mockRejectedValue(
      new ApiError(400, {
        code: 'VALIDATION_ERROR',
        message: '수정 상태에는 분류가 필요합니다.',
        requestId: 'req_1',
      }),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText('확인·수정'))
    await userEvent.click(screen.getByText('수정 내용 저장'))
    await waitFor(() =>
      expect(within(screen.getByRole('dialog')).getByRole('alert')).toHaveTextContent(
        '수정 상태에는 분류가 필요합니다.',
      ),
    )
  })
  it('저장 성공 뒤 재조회 실패는 저장 실패와 구분한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValueOnce(page()).mockRejectedValue(new Error('offline'))
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText('확인·수정'))
    await userEvent.click(screen.getByText('탐지 내용 그대로 확인'))
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('저장은 완료됐지만'))
    expect(screen.getByText(/후보 결정을 저장했습니다/)).toBeInTheDocument()
  })
  it('409는 현재 후보를 재조회하고 다시 판단하게 한다', async () => {
    const service = api()
    vi.mocked(service.decide).mockRejectedValue(
      new ApiError(409, { code: 'CONFLICT', message: 'changed', requestId: 'req' }),
    )
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByText('확인·수정'))
    await userEvent.click(screen.getByText('탐지 내용 그대로 확인'))
    await waitFor(() => expect(service.list).toHaveBeenCalledTimes(2))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByText(/후보 상태가 바뀌었습니다/)).toBeInTheDocument()
  })
  it('선택된 후보만 일괄 전송하고 부분 실패를 알린다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue(
      page([candidate, { ...candidate, candidateId: 'rp_2', counterparty: '가게2' }]),
    )
    vi.mocked(service.bulk).mockResolvedValue({
      confirmedCount: 0,
      failedCount: 1,
      failures: [{ candidateId: 'rp_1', reason: '이미 처리됨' }],
      twinRebuildRequired: false,
    })
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByLabelText('카페 선택'))
    await userEvent.click(screen.getByText('선택 후보 제외'))
    expect(service.bulk).toHaveBeenCalledWith(scope, ['rp_1'], 'EXCLUDED', expect.any(String))
    expect(await screen.findByText(/0건 처리, 1건 실패/)).toHaveTextContent('이미 처리됨')
  })
  it('매장 전환 후 이전 응답을 무시한다', async () => {
    const service = api()
    const old = deferred<CandidatePage>()
    vi.mocked(service.list)
      .mockReturnValueOnce(old.promise)
      .mockResolvedValue(page([{ ...candidate, counterparty: '새 매장' }]))
    const view = render(<RecurringReview binding={{ scope, api: service }} />)
    view.rerender(
      <RecurringReview binding={{ scope: { ...scope, storeId: 'str_2' }, api: service }} />,
    )
    await screen.findByText('새 매장')
    old.resolve(page())
    await waitFor(() => expect(screen.queryByText('카페')).not.toBeInTheDocument())
  })
  it('페이지 전환 시 선택을 초기화한다', async () => {
    const service = api()
    vi.mocked(service.list).mockResolvedValue({
      ...page(),
      page: { number: 0, size: 20, totalElements: 21, totalPages: 2 },
    })
    render(<RecurringReview binding={{ scope, api: service }} />)
    await userEvent.click(await screen.findByLabelText('카페 선택'))
    await userEvent.click(screen.getByText('다음'))
    await waitFor(() => expect(screen.getByText('선택 후보 확인')).toBeDisabled())
    expect(service.list).toHaveBeenLastCalledWith(scope, 1, 'DETECTED', expect.any(AbortSignal))
  })
})

describe('수정 입력 경계', () => {
  it.each(['-1', '0.5', '1e3', '', '9007199254740992'])(
    '잘못된 원 단위 금액 %s를 거부한다',
    (value) => expect(() => modifiedDecision('RENT', value, '')).toThrow(),
  )
  it('0원은 허용하고 잘못된 분류와 긴 명칭은 거부한다', () => {
    expect(modifiedDecision('RENT', '0', '').amount).toBe(0)
    expect(() => modifiedDecision('FAKE', '1', '')).toThrow()
    expect(() => modifiedDecision('RENT', '1', 'a'.repeat(101))).toThrow()
  })
})
