import { TwinCalculationState } from './TwinReport'
import userEvent from '@testing-library/user-event'
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { TwinPlanGate } from './TwinPlanEntry'
import { useTwin } from './useTwin'
vi.mock('./useTwin', () => ({ useTwin: vi.fn() }))
afterEach(cleanup)
vi.mock('./TwinAssumptionsDialog', () => ({
  TwinAssumptionsDialog: ({ onSaved }: { onSaved: (version: number) => void }) => (
    <button onClick={() => onSaved(12)}>서버 저장 완료</button>
  ),
}))

it('opens assumptions and only renders the plan after real readiness', async () => {
  const user = userEvent.setup()
  const selectVersion = vi.fn()
  const state = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: { twin: { twinVersion: 11 }, baseline: {} },
    simulationReady: false,
    selectVersion,
  } as unknown as ReturnType<typeof useTwin>
  vi.mocked(useTwin).mockReturnValue(state)
  const view = render(
    <TwinPlanGate>
      <div>실제 계획</div>
    </TwinPlanGate>,
  )
  await user.click(screen.getByRole('button', { name: '가정 확인하고 준비하기' }))
  await user.click(screen.getByRole('button', { name: '서버 저장 완료' }))
  expect(selectVersion).toHaveBeenCalledWith(12)
  expect(screen.queryByText('실제 계획')).not.toBeInTheDocument()
  vi.mocked(useTwin).mockReturnValue({ ...state, simulationReady: true })
  view.rerender(
    <TwinPlanGate>
      <div>실제 계획</div>
    </TwinPlanGate>,
  )
  expect(screen.getByText('실제 계획')).toBeVisible()
})

it('provides refresh during calculation and retry after a retryable failure', async () => {
  const user = userEvent.setup()
  const refresh = vi.fn()
  const retryCalculation = vi.fn()
  const state = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: { twin: { twinVersion: 11 }, baseline: { calculation: { status: 'PENDING' } } },
    simulationReady: false,
    refresh,
    retryCalculation,
  } as unknown as ReturnType<typeof useTwin>
  vi.mocked(useTwin).mockReturnValue(state)
  const view = render(
    <TwinPlanGate>
      <div>실제 계획</div>
    </TwinPlanGate>,
  )
  expect(screen.getByRole('status')).toHaveTextContent('계산')
  await user.click(screen.getByRole('button', { name: '계산 상태 새로고침' }))
  expect(refresh).toHaveBeenCalledOnce()
  vi.mocked(useTwin).mockReturnValue({
    ...state,
    data: {
      ...state.data!,
      baseline: {
        ...state.data!.baseline,
        calculation: { status: 'FAILED', retryable: true },
      },
    },
  } as ReturnType<typeof useTwin>)
  view.rerender(
    <TwinPlanGate>
      <div>실제 계획</div>
    </TwinPlanGate>,
  )
  await user.click(screen.getByRole('button', { name: '계산 다시 시도' }))
  expect(retryCalculation).toHaveBeenCalledOnce()
  expect(screen.queryByText('실제 계획')).not.toBeInTheDocument()
})
it.each([{ loading: true }, { error: new Error('network') }, {}])(
  'does not call an unresolved analysis context missing financial data: %j',
  (patch) => {
    vi.mocked(useTwin).mockReturnValue({
      simulationReady: false,
      refresh: vi.fn(),
      ...patch,
    } as unknown as ReturnType<typeof useTwin>)
    render(
      <TwinPlanGate>
        <div>계획</div>
      </TwinPlanGate>,
    )
    expect(screen.queryByText(/자료 부족/)).not.toBeInTheDocument()
  },
)
it('keeps the usable plan instead of a preparation screen', () => {
  vi.mocked(useTwin).mockReturnValue({ simulationReady: true } as ReturnType<typeof useTwin>)
  render(
    <TwinPlanGate>
      <div>실제 계획</div>
    </TwinPlanGate>,
  )
  expect(screen.getByText('실제 계획')).toBeInTheDocument()
})

it('opens a ready automatic plan without extra assumption controls', async () => {
  const state = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: {
      twin: { twinVersion: 11 },
      baseline: {
        calculation: { status: 'SUCCEEDED' },
        estimationProvenance: { inputVersion: 3, origin: 'SYSTEM_ESTIMATED', evidence: [] },
        forecastBasis: { dataProvenance: { testDataBased: true } },
      },
    },
    simulationReady: true,
    selectVersion: vi.fn(),
  } as unknown as ReturnType<typeof useTwin>
  vi.mocked(useTwin).mockReturnValue(state)
  render(
    <TwinPlanGate>
      <div>실제 계획</div>
    </TwinPlanGate>,
  )
  expect(screen.getByText('실제 계획')).toBeVisible()
  expect(screen.queryByRole('button', { name: '가정 확인하고 준비하기' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '서버 저장 완료' })).not.toBeInTheDocument()
  expect(screen.queryByText(/테스트 자료 기반/)).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '예상 근거·가정 수정' })).not.toBeInTheDocument()
})

it.each([
  ['business', { userId: 'u', businessId: 'other', storeId: 's' }, 11],
  ['version', { userId: 'u', businessId: 'b', storeId: 's' }, 12],
])('discards an open edit after a %s switch and return', async (_label, otherScope, otherVersion) => {
  const user = userEvent.setup()
  const original = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: { twin: { twinVersion: 11 }, baseline: {} },
    simulationReady: false,
  } as ReturnType<typeof useTwin>
  const renderGate = () => <TwinPlanGate><div>계획</div></TwinPlanGate>
  vi.mocked(useTwin).mockReturnValue(original)
  const view = render(renderGate())
  await user.click(screen.getByRole('button', { name: '가정 확인하고 준비하기' }))
  expect(screen.getByRole('button', { name: '서버 저장 완료' })).toBeVisible()

  vi.mocked(useTwin).mockReturnValue({
    ...original,
    scope: otherScope,
    data: { ...original.data!, twin: { twinVersion: otherVersion } },
  } as ReturnType<typeof useTwin>)
  view.rerender(renderGate())
  expect(screen.queryByRole('button', { name: '서버 저장 완료' })).not.toBeInTheDocument()

  vi.mocked(useTwin).mockReturnValue(original)
  view.rerender(renderGate())
  expect(screen.queryByRole('button', { name: '서버 저장 완료' })).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: '가정 확인하고 준비하기' }))
  expect(screen.getByRole('button', { name: '서버 저장 완료' })).toBeVisible()
})

it.each([
  ['loading', { loading: true }],
  ['scope unset', { scope: undefined, data: undefined }],
])('does not resurrect an edit after %s and recovery', async (_label, interruption) => {
  const user = userEvent.setup()
  const original = {
    scope: { userId: 'u', businessId: 'b', storeId: 's' },
    data: { twin: { twinVersion: 11 }, baseline: {} },
    simulationReady: false,
  } as ReturnType<typeof useTwin>
  const renderGate = () => <TwinPlanGate><div>계획</div></TwinPlanGate>
  vi.mocked(useTwin).mockReturnValue(original)
  const view = render(renderGate())
  await user.click(screen.getByRole('button', { name: '가정 확인하고 준비하기' }))
  expect(screen.getByRole('button', { name: '서버 저장 완료' })).toBeVisible()

  vi.mocked(useTwin).mockReturnValue({ ...original, ...interruption } as ReturnType<typeof useTwin>)
  view.rerender(renderGate())
  expect(screen.queryByRole('button', { name: '서버 저장 완료' })).not.toBeInTheDocument()

  vi.mocked(useTwin).mockReturnValue(original)
  view.rerender(renderGate())
  expect(screen.queryByRole('button', { name: '서버 저장 완료' })).not.toBeInTheDocument()
})

it.each([true, false])(
  'keeps unknown provenance visible, test provenance hidden (OQ-060), while technical details are collapsed: %s',
  (testDataBased) => {
    const state = {
      data: {
        twin: { availability: 'INCOMPLETE' },
        baseline: {
          forecastBasis: { dataProvenance: { testDataBased, kinds: ['UNKNOWN'] } },
        },
      },
    } as unknown as ReturnType<typeof useTwin>
    render(<TwinCalculationState state={state} />)
    expect(screen.getByText('출처 미확인 자료')).toBeVisible()
    expect(screen.queryByText(/테스트 자료 기반/)).not.toBeInTheDocument()
    expect(screen.getByText('계산 상태·자료 범위').closest('details')).not.toHaveAttribute('open')
  },
)
