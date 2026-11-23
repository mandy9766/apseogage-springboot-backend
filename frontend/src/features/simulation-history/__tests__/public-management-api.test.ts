import { afterEach, expect, it, vi } from 'vitest'
import { createPublicManagement, ManagementCancelled } from '../public-management-api'
import { apiFetch } from '@/shared/api'
import { scenarioEditorApi } from '@/features/scenario-draft/scenarioEditorApi'
import type { HistoryPlan } from '../model'

vi.mock('@/shared/api', () => ({ apiFetch: vi.fn() }))
vi.mock('@/features/scenario-draft/scenarioEditorApi', () => ({
  scenarioEditorApi: { resume: vi.fn(), detail: vi.fn(), discard: vi.fn() },
}))
const scope = { userId: 'usr_own', businessId: 'biz_own', storeId: 'str_own' }
const source = {
  scenarioId: 'scn_source',
  name: '계획',
  status: 'SAVED',
  scenarioVersion: '7',
  cards: [],
} as unknown as HistoryPlan
const receipt = {
  scenarioId: 'scn_copy',
  sourceScenarioId: 'scn_source',
  status: 'DRAFT',
  scenarioVersion: 1,
  cards: [],
  evaluation: null,
}
const detail = {
  scenarioId: 'scn_copy',
  name: '계획 복사본',
  status: 'DRAFT' as const,
  scenarioVersion: 1,
  twinVersion: 14,
  horizonMonths: 12 as const,
  cards: [],
  operatingPolicy: null,
  etag: '"1"',
  evaluation: { saved: null, latest: null, stale: false as const, lastReevaluatedAt: null },
}
const signal = new AbortController().signal
const confirmed = vi.fn().mockResolvedValue(true)
const opened = vi.fn()
const binding = () => createPublicManagement(scope, confirmed, opened).bind(source)!
afterEach(() => {
  vi.resetAllMocks()
  confirmed.mockResolvedValue(true)
})

it('copies through the public scope with original Twin and validates its receipt', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(null)
  vi.mocked(apiFetch).mockResolvedValue(receipt)
  expect(await binding().copy!({ name: '계획 복사본', useLatestTwin: false, signal })).toEqual({
    ...receipt,
    scenarioVersion: '1',
    cards: undefined,
    evaluation: undefined,
  })
  expect(apiFetch).toHaveBeenCalledWith(
    '/businesses/biz_own/stores/str_own/scenarios/scn_source/copy',
    expect.objectContaining({
      method: 'POST',
      body: JSON.stringify({ name: '계획 복사본', useLatestTwin: false }),
    }),
  )
  expect(confirmed).not.toHaveBeenCalled()
})
it('cancelling replacement leaves the existing draft and source untouched', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(detail)
  confirmed.mockResolvedValue(false)
  await expect(
    binding().copy!({ name: 'copy', useLatestTwin: false, signal }),
  ).rejects.toBeInstanceOf(ManagementCancelled)
  expect(scenarioEditorApi.discard).not.toHaveBeenCalled()
  expect(apiFetch).not.toHaveBeenCalled()
})
it('rechecks the draft after confirmation and refuses to discard a changed version', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(detail)
  vi.mocked(scenarioEditorApi.detail).mockResolvedValue({
    ...detail,
    scenarioVersion: 2,
    etag: '"2"',
  })
  await expect(binding().copy!({ name: 'copy', useLatestTwin: false, signal })).rejects.toThrow()
  expect(scenarioEditorApi.discard).not.toHaveBeenCalled()
  expect(apiFetch).not.toHaveBeenCalled()
})
it('confirmed replacement discards only the inspected draft before a single copy', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(detail)
  vi.mocked(scenarioEditorApi.detail).mockResolvedValue(detail)
  vi.mocked(apiFetch).mockResolvedValue(receipt)
  await binding().copy!({ name: 'copy', useLatestTwin: false, signal })
  expect(scenarioEditorApi.discard).toHaveBeenCalledWith(scope, 'scn_copy', signal, '"1"')
  expect(vi.mocked(scenarioEditorApi.discard).mock.invocationCallOrder[0]).toBeLessThan(
    vi.mocked(apiFetch).mock.invocationCallOrder[0]!,
  )
  expect(apiFetch).toHaveBeenCalledTimes(1)
})
it('does not retry an unknown copy result', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(null)
  vi.mocked(apiFetch).mockRejectedValue(new Error('network lost'))
  await expect(binding().copy!({ name: 'copy', useLatestTwin: false, signal })).rejects.toThrow(
    'network lost',
  )
  expect(apiFetch).toHaveBeenCalledTimes(1)
})
it('rejects a receipt belonging to another source', async () => {
  vi.mocked(scenarioEditorApi.resume).mockResolvedValue(null)
  vi.mocked(apiFetch).mockResolvedValue({ ...receipt, sourceScenarioId: 'scn_other' })
  await expect(binding().copy!({ name: 'copy', useLatestTwin: false, signal })).rejects.toThrow()
  expect(opened).not.toHaveBeenCalled()
})
it('opens only complete matching DRAFT detail and rejects cross-scope or stale targets', async () => {
  vi.mocked(scenarioEditorApi.detail).mockResolvedValue(detail)
  const target = { ...scope, scenarioId: 'scn_copy', scenarioVersion: '1' }
  await binding().openEditor!(target, signal)
  expect(opened).toHaveBeenCalledWith(detail)
  opened.mockClear()
  await expect(
    binding().openEditor!({ ...target, businessId: 'biz_other' }, signal),
  ).rejects.toThrow()
  await expect(binding().openEditor!({ ...target, scenarioVersion: '2' }, signal)).rejects.toThrow()
  expect(opened).not.toHaveBeenCalled()
})
it('does not expose ACTIVE deletion and deletes SAVED through the public path', async () => {
  expect(
    createPublicManagement(scope, confirmed, opened).bind({ ...source, status: 'ACTIVE' })!.remove,
  ).toBeUndefined()
  await binding().remove!(signal)
  expect(scenarioEditorApi.discard).toHaveBeenCalledWith(scope, 'scn_source', signal)
})
