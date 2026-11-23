import { cleanup, render, screen, within, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, expect, it, vi } from 'vitest'
import { HistoryScreen } from '../HistoryScreen'
import { usePublicManagement } from '../usePublicManagement'
import { apiFetch } from '@/shared/api'
import { scenarioEditorApi } from '@/features/scenario-draft/scenarioEditorApi'
import type { EditorScenario } from '@/features/scenario-draft/scenarioEditorApi'
import type { HistorySnapshot } from '../model'

vi.mock('@/shared/api', async (original) => ({
  ...(await original<typeof import('@/shared/api')>()),
  apiFetch: vi.fn(),
}))
vi.mock('@/features/scenario-draft/scenarioEditorApi', () => ({
  scenarioEditorApi: { resume: vi.fn(), detail: vi.fn(), discard: vi.fn() },
}))
const scope = { userId: 'usr_own', businessId: 'biz_own', storeId: 'str_own' }
const snapshot: HistorySnapshot = {
  ...scope,
  isSample: false,
  plans: [
    {
      scenarioId: 'scn_source',
      name: '가을 계획',
      status: 'SAVED',
      scenarioVersion: '7',
      baseMonth: '2026-09',
      savedAt: '2026-09-18T00:00:00Z',
      policyLabel: '저장 당시 기준',
      stale: false,
      saved: {
        resultId: 'res_saved',
        evaluatedAt: null,
        scenarioVersion: '7',
        baseMonth: '2026-09',
        riskResolution: 'MONTHLY',
        minimumBalance: 10000,
        minimumBalanceAt: '2026-09',
        endingBalance: 20000,
      },
      latest: null,
      cards: [],
    },
  ],
}
const detail: EditorScenario = {
  scenarioId: 'scn_copy',
  name: '가을 계획 복사본',
  status: 'DRAFT',
  scenarioVersion: 1,
  twinVersion: 14,
  horizonMonths: 12,
  cards: [],
  operatingPolicy: null,
  etag: '"1"',
  evaluation: { saved: null, latest: null, stale: false, lastReevaluatedAt: null },
}
const receipt = {
  scenarioId: 'scn_copy',
  sourceScenarioId: 'scn_source',
  status: 'DRAFT',
  scenarioVersion: 1,
  cards: [],
  evaluation: null,
}
afterEach(() => {
  cleanup()
  vi.resetAllMocks()
})
function setup() {
  const opened = vi.fn()
  const load = vi.fn().mockResolvedValue(snapshot)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  function Screen() {
    const { management, replacementDialog } = usePublicManagement(scope, opened)
    return (
      <>
        <HistoryScreen {...scope} load={load} management={management} />
        {replacementDialog}
      </>
    )
  }
  const view = render(
    <QueryClientProvider client={client}>
      <Screen />
    </QueryClientProvider>,
  )
  return { opened, load, client, ...view }
}
async function submitCopy() {
  await userEvent.click(await screen.findByRole('button', { name: '계획 관리' }))
  await userEvent.click(screen.getByRole('button', { name: '복제하기' }))
  await userEvent.click(screen.getByRole('button', { name: '복제본 만들기' }))
}
it('real binding confirms copied detail outside SAVED list and seeds the editor cache', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(null)
  vi.mocked(apiFetch).mockResolvedValue(receipt)
  vi.mocked(scenarioEditorApi.detail).mockResolvedValue(detail)
  const { opened, client } = setup()
  await submitCopy()
  await waitFor(() => expect(opened).toHaveBeenCalledTimes(1))
  expect(
    client.getQueryData(['scenario-draft', scope.userId, scope.businessId, scope.storeId]),
  ).toEqual(detail)
  expect(apiFetch).toHaveBeenCalledTimes(1)
})
it('existing draft needs explicit confirmation and cancel never deletes or copies', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue({ ...detail, name: '작성 중' })
  setup()
  await submitCopy()
  const dialog = await screen.findByRole('dialog', { name: '작성 중인 초안을 교체할까요?' })
  await userEvent.click(within(dialog).getByRole('button', { name: '기존 초안 유지' }))
  expect(scenarioEditorApi.discard).not.toHaveBeenCalled()
  expect(apiFetch).not.toHaveBeenCalled()
  expect(screen.queryByText(/처리 결과를 확인하지 못했어요/)).not.toBeInTheDocument()
})
it('unknown copy result keeps editor closed and does not resend after refresh', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(null)
  vi.mocked(apiFetch).mockRejectedValue(new Error('lost response'))
  const { opened } = setup()
  await submitCopy()
  expect(await screen.findByText(/처리 결과를 확인하지 못했어요/)).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '계획 목록 새로 불러오기' }))
  expect(await screen.findByText(/처리 여부가 불확실해 같은 요청은 다시 보내지 않아요/)).toBeInTheDocument()
  expect(opened).not.toHaveBeenCalled()
  expect(apiFetch).toHaveBeenCalledTimes(1)
  expect(screen.getByRole('button', { name: '복제본 만들기' })).toBeDisabled()
})
it('delete confirms then reads the server list instead of optimistic removal', async () => {
  const { load } = setup()
  await userEvent.click(await screen.findByRole('button', { name: '계획 관리' }))
  await userEvent.click(screen.getByRole('button', { name: '삭제하기' }))
  expect(scenarioEditorApi.discard).not.toHaveBeenCalled()
  load.mockResolvedValue({ ...snapshot, plans: [] })
  await userEvent.click(screen.getByRole('button', { name: '계획 삭제' }))
  await waitFor(() => expect(scenarioEditorApi.discard).toHaveBeenCalledTimes(1))
  expect(await screen.findByText('아직 저장한 계획이 없어요')).toBeInTheDocument()
})
it('unmount cancels replacement before any destructive request', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(detail)
  const { unmount } = setup()
  await submitCopy()
  await screen.findByRole('dialog', { name: '작성 중인 초안을 교체할까요?' })
  unmount()
  expect(scenarioEditorApi.discard).not.toHaveBeenCalled()
  expect(apiFetch).not.toHaveBeenCalled()
})
