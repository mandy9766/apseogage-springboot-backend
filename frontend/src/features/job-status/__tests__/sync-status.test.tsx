import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { SyncStatus, SyncView } from '../SyncStatus'
import type { JobAdapter, JobBinding, JobSnapshot } from '../model'
import { checkedJob, JobReadError } from '../model'

const scope = {
  userId: 'user-a',
  businessId: 'biz-a',
  storeId: 'store-a',
  kind: 'INITIAL_SYNC',
  contextKey: 'connection-v1',
} as const
function snapshot(overrides: Partial<JobSnapshot> = {}): JobSnapshot {
  return {
    scope,
    jobId: 'job-a',
    status: 'RUNNING',
    retryable: false,
    failureReason: null,
    result: null,
    staleInput: false,
    currentStepLabel: '거래 분류하기',
    count: { processed: 25, total: 100, unitLabel: '건' },
    steps: [
      {
        id: 'pos',
        title: '주문·결제 내역 불러오기',
        caption: '연결한 POS의 자료',
        status: 'SUCCEEDED',
        count: { processed: 100, total: 100, unitLabel: '건' },
      },
      {
        id: 'classify',
        title: '거래 분류하기',
        caption: '거래의 종류를 확인해요',
        status: 'RUNNING',
        count: { processed: 25, total: 100, unitLabel: '건' },
      },
    ],
    ...overrides,
  }
}
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: unknown) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { promise, resolve, reject }
}
function setup(adapterOverrides: Partial<JobAdapter> = {}, props: Record<string, unknown> = {}) {
  const adapter: JobAdapter = {
    restore: vi.fn(async () => snapshot()),
    read: vi.fn(async () => snapshot()),
    retry: vi.fn(async () => ({
      job: snapshot({ jobId: 'job-b', status: 'QUEUED' }),
      retryOfJobId: 'job-a',
    })),
    ...adapterOverrides,
  }
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const binding: JobBinding = { scope, adapter }
  const result = render(
    <QueryClientProvider client={client}>
      <SyncStatus binding={binding} {...props} />
    </QueryClientProvider>,
  )
  return {
    ...result,
    adapter,
    client,
    binding,
    rerenderBinding: (next: JobBinding) =>
      result.rerender(
        <QueryClientProvider client={client}>
          <SyncStatus binding={next} {...props} />
        </QueryClientProvider>,
      ),
  }
}
async function tick(ms = 1) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms)
  })
}
beforeEach(() => {
  vi.useFakeTimers()
  sessionStorage.clear()
})
it('moves once even when the parent rerenders during completion', async () => {
  const first = vi.fn()
  const latest = vi.fn()
  const state = { job: snapshot({ status: 'SUCCEEDED', result: { kind: 'TWIN', id: '3' } }) } as unknown as ReturnType<typeof import('../useJobStatus').useJobStatus>
  const view = render(<SyncView state={state} onDone={first} />)
  await tick(1000)
  view.rerender(<SyncView state={{ ...state, job: { ...state.job!, result: { kind: 'TWIN', id: '3' } } }} onDone={latest} />)
  await tick(1100)
  expect(latest).toHaveBeenCalledExactlyOnceWith({ kind: 'TWIN', id: '3' })
  expect(first).not.toHaveBeenCalled()
})
it('offers recovery for a long job without declaring failure', async () => {
  const recheck = vi.fn()
  const back = vi.fn()
  const state = { job: snapshot(), recheck } as unknown as ReturnType<typeof import('../useJobStatus').useJobStatus>
  render(<SyncView state={state} onConnections={back} />)
  await tick(60000)
  fireEvent.click(screen.getByRole('button', { name: '진행 상태 다시 확인' }))
  fireEvent.click(screen.getByRole('button', { name: '이전 화면으로 돌아가기' }))
  expect(recheck).toHaveBeenCalledOnce()
  expect(back).toHaveBeenCalledOnce()
})
afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.useRealTimers()
})

describe('Sync status connected display', () => {
  it.each(['CONNECTION', 'INPUT'] as const)(
    '자료 문제에서 연결 화면으로 복귀한다: %s',
    async (failureReason) => {
      const onConnections = vi.fn()
      setup(
        { restore: async () => snapshot({ status: 'FAILED', failureReason }) },
        { onConnections },
      )
      await tick()
      fireEvent.click(screen.getByRole('button', { name: '연결 화면으로 가기' }))
      expect(onConnections).toHaveBeenCalledOnce()
    },
  )
  it('접근 오류에서도 연결 화면으로 복귀할 수 있다', async () => {
    const onConnections = vi.fn()
    setup(
      {
        restore: async () => {
          throw new JobReadError('UNAUTHORIZED')
        },
      },
      { onConnections },
    )
    await tick()
    fireEvent.click(screen.getByRole('button', { name: '연결 화면으로 가기' }))
    expect(onConnections).toHaveBeenCalledOnce()
  })
  it('재시도 키를 보관할 수 없으면 실행 요청을 보내지 않고 기존 조회는 유지한다', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('storage denied')
    })
    const { adapter } = setup({
      restore: async () => snapshot({ status: 'FAILED', retryable: true }),
    })
    await tick()
    fireEvent.click(screen.getByRole('button', { name: '분석 다시 시도' }))
    await tick()
    expect(adapter.retry).not.toHaveBeenCalled()
    expect(screen.getByRole('alert')).toHaveTextContent('재시도 상태를 보관할 수 없어요')
    expect(screen.getByText('100건')).toBeInTheDocument()
  })
  it('느린 조회를 중복하지 않고 성공이 확인되면 폴링을 끝낸다', async () => {
    const pending = deferred<JobSnapshot>()
    const read = vi.fn(() => pending.promise)
    setup({ read })
    await tick(6500)
    expect(read).toHaveBeenCalledTimes(1)
    pending.resolve(snapshot({ status: 'SUCCEEDED', result: { kind: 'TWIN', id: 'twin-a' } }))
    await tick(6500)
    expect(read).toHaveBeenCalledTimes(1)
    // 끝난 화면은 제목을 두지 않는다. 100% 진행바가 그 상태를 말한다.
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuetext', '100%')
  })
  it('화면을 떠난 뒤 늦은 재시도 응답이 복원 정보를 덮어쓰지 않는다', async () => {
    const pending = deferred<{ job: JobSnapshot; retryOfJobId: string }>()
    const failed = snapshot({ status: 'FAILED', retryable: true })
    const retry = vi.fn(() => pending.promise)
    const first = setup({ restore: async () => failed, retry })
    await tick()
    fireEvent.click(screen.getByRole('button', { name: '분석 다시 시도' }))
    await tick()
    const stored = sessionStorage.getItem(sessionStorage.key(0)!)
    first.unmount()
    pending.resolve({ job: snapshot({ jobId: 'job-b' }), retryOfJobId: 'job-a' })
    await tick()
    expect(sessionStorage.getItem(sessionStorage.key(0)!)).toBe(stored)
  })
  it('재시도 응답의 원본 관계가 다르면 새 작업을 따라가지 않는다', async () => {
    const failed = snapshot({ status: 'FAILED', retryable: true })
    const { adapter } = setup({
      restore: async () => failed,
      retry: async () => ({ job: snapshot({ jobId: 'job-b' }), retryOfJobId: 'someone-else-job' }),
    })
    await tick()
    fireEvent.click(screen.getByRole('button', { name: '분석 다시 시도' }))
    await tick(5000)
    expect(screen.getByRole('alert')).toHaveTextContent(
      '다시 분석 요청이 전달됐는지 확인하지 못했어요',
    )
    expect(adapter.read).not.toHaveBeenCalled()
    expect(screen.getByRole('heading', { name: '분석을 마치지 못했어요' })).toBeInTheDocument()
  })
  it('복원 목록이 비어 있으면 대기 중인 가짜 작업을 생성하지 않는다', async () => {
    const { adapter } = setup({ restore: async () => null })
    await tick(6000)
    expect(screen.getByText('진행 중인 분석 없음')).toBeInTheDocument()
    expect(adapter.read).not.toHaveBeenCalled()
    expect(adapter.retry).not.toHaveBeenCalled()
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
  })
  it('접근할 수 없는 Job이면 이전 진행 값과 실행 버튼을 숨긴다', async () => {
    const { adapter } = setup({
      read: async () => {
        throw new JobReadError('NOT_FOUND')
      },
    })
    await tick(2100)
    expect(screen.getByRole('alert')).toHaveTextContent('이 가게의 작업인지 확인할 수 없어요')
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
    expect(screen.queryByText('25건')).not.toBeInTheDocument()
    expect(adapter.retry).not.toHaveBeenCalled()
  })
  it.each([
    { status: 'SUCCEEDED', result: { kind: 'TWIN', id: null } },
    { count: { processed: 1, total: 2, unitLabel: null } },
    { steps: [null] },
    { steps: [{ ...snapshot().steps[0], status: 'UNKNOWN_SERVER_STATUS' }] },
    { retryable: 'false' },
  ])('손상된 projection은 표시 전에 거부한다: %j', (value) => {
    expect(() => checkedJob(snapshot(value as Partial<JobSnapshot>), scope)).toThrow(JobReadError)
  })
  it('최초 접수 ID가 유지돼도 성공한 재시도의 새 Job을 다시 복원한다', async () => {
    const failed = snapshot({ status: 'FAILED', retryable: true })
    const retry = vi.fn(async () => ({
      job: snapshot({ jobId: 'job-b', status: 'QUEUED' }),
      retryOfJobId: 'job-a',
    }))
    const firstAdapter: JobAdapter = {
      restore: async () => failed,
      read: async () => failed,
      retry,
    }
    const binding = { scope, adapter: firstAdapter, jobId: 'job-a' }
    const first = setup({}, { binding })
    await tick()
    fireEvent.click(screen.getByRole('button', { name: '분석 다시 시도' }))
    await tick()
    first.unmount()
    first.client.clear()
    const read = vi.fn(async (_scope, id) =>
      snapshot({ jobId: id, status: id === 'job-b' ? 'RUNNING' : 'FAILED', retryable: true }),
    )
    setup({}, { binding: { ...binding, adapter: { ...firstAdapter, read } } })
    await tick()
    expect(read).toHaveBeenCalledWith(scope, 'job-b', expect.any(AbortSignal))
    expect(screen.queryByRole('button', { name: '분석 다시 시도' })).not.toBeInTheDocument()
  })
  it('주입된 처리 건수만 보여주고 현재 단계의 비율을 전체 진행률로 말하지 않는다', async () => {
    setup()
    await tick()
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '25')
    expect(screen.getByRole('progressbar')).toHaveAccessibleName('거래 분류하기 진행률')
    expect(screen.getByText(/25 \/ 100건/)).toBeInTheDocument()
    expect(screen.queryByText(/초 남음/)).not.toBeInTheDocument()
  })
  it.each([null, 0, -1, NaN, 1.5, 20])('전체 수 %s로 진행률을 만들지 않는다', async (total) => {
    setup({ restore: async () => snapshot({ count: { processed: 25, total, unitLabel: '건' } }) })
    await tick()
    expect(screen.getByRole('progressbar')).not.toHaveAttribute('aria-valuenow')
    expect(screen.getByText('처리할 자료 수를 확인하고 있어요')).toBeInTheDocument()
  })
  it('완료된 단계와 실패 범위를 나누고 결과 화면으로 자동 이동하지 않는다', async () => {
    const onDone = vi.fn()
    setup(
      {
        restore: async () =>
          snapshot({
            status: 'FAILED',
            retryable: true,
            failureReason: 'CONNECTION',
            steps: [snapshot().steps[0]!, { ...snapshot().steps[1]!, status: 'FAILED' }],
          }),
      },
      { onDone },
    )
    await tick(10000)
    expect(screen.getByRole('heading', { name: '분석을 마치지 못했어요' })).toBeInTheDocument()
    expect(
      within(screen.getByRole('listitem', { name: '주문·결제 내역 불러오기' })).getByText('완료'),
    ).toBeInTheDocument()
    expect(
      within(screen.getByRole('listitem', { name: '거래 분류하기' })).getByText('실패'),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '분석 다시 시도' })).toBeEnabled()
    expect(onDone).not.toHaveBeenCalled()
  })
  it.each(['CANCELLED', 'SUCCEEDED', 'FAILED'] as const)(
    '%s이면 자동 폴링과 부적절한 재실행을 멈춘다',
    async (status) => {
      const { adapter } = setup({ restore: async () => snapshot({ status }) })
      await tick(10000)
      // 성공은 제목 없이 100% 로, 나머지는 제목으로 확인한다.
      if (status === 'SUCCEEDED') {
        expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuetext', '100%')
      } else {
        expect(
          screen.getByRole('heading', {
            name: status === 'CANCELLED' ? '분석이 취소됐어요' : '분석을 마치지 못했어요',
          }),
        ).toBeInTheDocument()
      }
      expect(adapter.read).not.toHaveBeenCalled()
      expect(screen.queryByRole('button', { name: '분석 다시 시도' })).not.toBeInTheDocument()
    },
  )
  it('성공한 TWIN 참조를 확인한 후에만 사용자가 결과로 이동한다', async () => {
    const onDone = vi.fn()
    setup(
      {
        restore: async () =>
          snapshot({ status: 'SUCCEEDED', result: { kind: 'TWIN', id: 'twin-a' } }),
      },
      { onDone },
    )
    // 확인된 TWIN 참조가 있으면 누를 것 없이 결과로 보낸다.
    await tick()
    await tick(2500)
    expect(onDone).toHaveBeenCalledWith({ kind: 'TWIN', id: 'twin-a' })
  })
  it.each([null, { kind: 'SIMULATION_RESULT', id: 'result-a' }, { kind: 'TWIN', id: '' }])(
    '성공이어도 잘못된 결과 참조는 이동을 허용하지 않는다: %j',
    async (result) => {
      const onDone = vi.fn()
      setup(
        {
          restore: async () =>
            snapshot({ status: 'SUCCEEDED', result: result as JobSnapshot['result'] }),
        },
        { onDone },
      )
      await tick()
      expect(screen.getByRole('button', { name: '분석 결과 보기' })).toBeDisabled()
      expect(onDone).not.toHaveBeenCalled()
    },
  )
  it('조회 실패는 실행 실패로 바꾸지 않고 같은 작업의 조회만 재시도한다', async () => {
    const read = vi
      .fn()
      .mockRejectedValueOnce(new Error('secret account 123-456'))
      .mockResolvedValue(snapshot())
    const { adapter } = setup({ read })
    await tick(2100)
    expect(screen.getByRole('alert')).toHaveTextContent('상태를 확인하지 못했어요')
    expect(screen.queryByText(/123-456|secret/)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '분석 다시 시도' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '상태 다시 확인' }))
    await tick()
    expect(read).toHaveBeenLastCalledWith(scope, 'job-a', expect.any(AbortSignal))
    expect(adapter.retry).not.toHaveBeenCalled()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
  it('재시도 중 중복 클릭을 차단하고 새 Job을 따라간다', async () => {
    const pending = deferred<{ job: JobSnapshot; retryOfJobId: string }>()
    const { adapter } = setup({
      restore: async () => snapshot({ status: 'FAILED', retryable: true }),
      retry: vi.fn(() => pending.promise),
      read: vi.fn(async () => snapshot({ jobId: 'job-b', status: 'SUCCEEDED' })),
    })
    await tick()
    const button = screen.getByRole('button', { name: '분석 다시 시도' })
    fireEvent.click(button)
    fireEvent.click(button)
    await tick()
    expect(adapter.retry).toHaveBeenCalledTimes(1)
    expect(button).toBeDisabled()
    pending.resolve({ job: snapshot({ jobId: 'job-b', status: 'QUEUED' }), retryOfJobId: 'job-a' })
    await tick(2100)
    expect(adapter.read).toHaveBeenLastCalledWith(scope, 'job-b', expect.any(AbortSignal))
    // 끝난 화면은 제목을 두지 않는다. 100% 진행바가 그 상태를 말한다.
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuetext', '100%')
  })
  it('새로고침 후에는 저장된 식별자의 작업을 조회하고 새 Job을 만들지 않는다', async () => {
    const first = setup()
    await tick()
    first.unmount()
    first.client.clear()
    const next = setup()
    await tick()
    expect(next.adapter.restore).not.toHaveBeenCalled()
    expect(next.adapter.read).toHaveBeenCalledWith(scope, 'job-a', expect.any(AbortSignal))
    expect(next.adapter.retry).not.toHaveBeenCalled()
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '25')
    expect(sessionStorage.getItem(sessionStorage.key(0)!)).not.toContain('거래')
  })
  it('사업장 전환 때 이전 응답을 취소하고 교차 맥락 결과를 보여주지 않는다', async () => {
    const pending = deferred<JobSnapshot | null>()
    const first = setup({ restore: vi.fn(() => pending.promise) })
    await tick()
    const oldSignal = vi.mocked(first.adapter.restore).mock.calls[0]![1]
    const otherScope = { ...scope, businessId: 'biz-b' }
    first.rerenderBinding({
      scope: otherScope,
      adapter: { ...first.adapter, restore: async () => snapshot() },
    })
    pending.resolve(snapshot({ status: 'SUCCEEDED', result: { kind: 'TWIN', id: 'twin-a' } }))
    await tick()
    expect(oldSignal.aborted).toBe(true)
    expect(screen.getByRole('alert')).toHaveTextContent('이 가게의 작업인지 확인할 수 없어요')
    expect(screen.queryByRole('button', { name: '분석 결과 보기' })).not.toBeInTheDocument()
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
  })
  it('재시도 응답 유실 후 다시 진입해도 같은 멱등 키를 사용한다', async () => {
    const failed = snapshot({ status: 'FAILED', retryable: true })
    const retry = vi.fn().mockRejectedValue(new Error('network lost'))
    const first = setup({ restore: async () => failed, read: async () => failed, retry })
    await tick()
    fireEvent.click(screen.getByRole('button', { name: '분석 다시 시도' }))
    await tick()
    const key = retry.mock.calls[0]![2]
    first.unmount()
    first.client.clear()
    setup({ read: async () => failed, retry })
    await tick()
    fireEvent.click(screen.getByRole('button', { name: '분석 다시 시도' }))
    await tick()
    expect(retry.mock.calls[1]![2]).toBe(key)
    expect(screen.getByRole('alert')).toHaveTextContent(
      '다시 분석 요청이 전달됐는지 확인하지 못했어요',
    )
  })
})

it.each(['QUEUED', 'FAILED', 'CANCELLED'] as const)('does not render %s as completed progress', (status) => {
  render(<SyncView state={{job: snapshot({status, steps: []})} as never} />)
  expect(screen.getByRole('progressbar')).not.toHaveAttribute('aria-valuenow', '100')
  expect(screen.getByRole('progressbar').querySelectorAll('[data-lit]')).toHaveLength(0)
  expect(screen.queryByText('100%')).not.toBeInTheDocument()
})

it('순서를 기다리는 동안에는 제목만 두고 작은 설명 글씨를 보이지 않는다', () => {
  render(<SyncView state={{job: snapshot({status: 'QUEUED'})} as never} />)
  expect(screen.getByText('분석 순서를 기다리고 있어요')).toBeInTheDocument()
  expect(screen.queryByText(/요청을 접수했어요/)).not.toBeInTheDocument()
  expect(screen.getByText('주문·결제 내역 불러오기')).toBeInTheDocument()
  expect(screen.queryByText('연결한 POS의 자료')).not.toBeInTheDocument()
})

it('진행 중에는 단계 설명을 그대로 보인다', () => {
  render(<SyncView state={{job: snapshot()} as never} />)
  expect(screen.getByText('연결한 POS의 자료')).toBeInTheDocument()
})

it('단계 이름과 건수가 없으면 진행 중 설명 줄을 두지 않는다', () => {
  render(<SyncView state={{job: snapshot({currentStepLabel: '', count: null, steps: []})} as never} />)
  expect(screen.queryByText(/현재 단계 확인 중/)).not.toBeInTheDocument()
  expect(screen.queryByText(/저장된 자료로 분석 만들기/)).not.toBeInTheDocument()
})
