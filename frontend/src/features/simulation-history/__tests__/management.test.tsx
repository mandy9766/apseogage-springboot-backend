import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { HistoryScreen } from '../HistoryScreen'
import type { HistoryPlan, HistorySnapshot } from '../model'
import type { ManagementBinding, ManagementConnection } from '../management'
import { mergeManagementSnapshot } from '../management'
import { ApiError } from '@/shared/api/client'

afterEach(cleanup)
const scope = { businessId: 'biz-1', storeId: 'store-1' }
const source: HistoryPlan = {
  scenarioId: 'source',
  name: '겨울 계획',
  status: 'SAVED',
  scenarioVersion: '7',
  baseMonth: '2026-09',
  savedAt: '2026-09-10T09:00:00+09:00',
  policyLabel: '지키기형',
  stale: false,
  saved: {
    resultId: 'saved-result',
    evaluatedAt: '2026-09-10T09:00:00+09:00',
    scenarioVersion: '7',
    baseMonth: '2026-09',
    riskResolution: 'MONTHLY',
    minimumBalance: 1000000,
    minimumBalanceAt: '2026-12',
    endingBalance: 2000000,
  },
  latest: null,
  cards: [
    {
      cardId: 'original-card',
      title: '광고',
      amount: -500000,
      executionMonths: ['2026-10', '2026-12'],
      completed: false,
    },
  ],
}
const draft: HistoryPlan = { ...source, status: 'DRAFT', saved: null, latest: null }
const snapshot = (plan = source): HistorySnapshot => ({
  ...scope,
  isSample: false,
  plans: [structuredClone(plan)],
})
const copied: HistoryPlan = {
  ...draft,
  scenarioId: 'new-draft',
  name: '겨울 계획 복사본',
  scenarioVersion: '1',
  cards: [{ ...source.cards[0]!, cardId: 'new-card' }],
}
const copyReceipt = {
  scenarioId: 'new-draft',
  sourceScenarioId: 'source',
  status: 'DRAFT' as const,
  scenarioVersion: '1',
}
function connect(plan = source, overrides: Partial<ManagementBinding> = {}): ManagementConnection {
  return {
    userId: 'user-1',
    bind: () => ({
      ...scope,
      userId: 'user-1',
      scenarioId: plan.scenarioId,
      scenarioVersion: plan.scenarioVersion,
      status: plan.status,
      ifMatch: '"7"',
      rename: vi.fn(),
      remove: vi.fn(),
      copy: vi.fn(),
      openEditor: vi.fn().mockResolvedValue(undefined),
      ...overrides,
    }),
  }
}
async function choose(name: string) {
  await userEvent.click(await screen.findByRole('button', { name: '계획 관리' }))
  await userEvent.click(screen.getByRole('button', { name }))
  return screen.getByRole('dialog')
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })
  return { promise, resolve }
}

describe('S15P21A308-307 / FE-016 plan management', () => {
  it('allows management after activating a plan while no management operation was in progress', async () => {
    const active: HistoryPlan = { ...source, status: 'ACTIVE' }
    const load = vi.fn().mockResolvedValueOnce(snapshot()).mockResolvedValueOnce(snapshot(active))
    const connection: ManagementConnection = { userId: 'user-1', bind: (p) => connect(p).bind(p) }
    render(
      <HistoryScreen
        {...scope}
        load={load}
        management={connection}
        activate={async () => ({ scenarioId: 'source', status: 'ACTIVE' })}
      />,
    )
    await userEvent.click(await screen.findByRole('button', { name: '이 계획을 목표로' }))
    await userEvent.click(screen.getByRole('button', { name: '목표 계획으로 선택' }))
    await screen.findByText('현재 적용 중')
    const dialog = await choose('복제하기')
    expect(within(dialog).getByRole('button', { name: '복제본 만들기' })).toBeEnabled()
    expect(within(dialog).queryByRole('alert')).not.toBeInTheDocument()
  })

  it('does not cancel a copied draft editor when conflict recovery changed the source status', async () => {
    const active: HistoryPlan = { ...source, status: 'ACTIVE' }
    const copy = vi
      .fn()
      .mockRejectedValueOnce(
        new ApiError(409, { code: 'VERSION_CONFLICT', message: '', requestId: '' }),
      )
      .mockResolvedValueOnce(copyReceipt)
    const opening = deferred<void>()
    const openEditor = vi.fn().mockReturnValue(opening.promise)
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce(snapshot(active))
      .mockResolvedValueOnce({ ...snapshot(), plans: [active, copied] })
    const connection: ManagementConnection = {
      userId: 'user-1',
      bind: (p) => connect(p, { copy, openEditor }).bind(p),
    }
    render(<HistoryScreen {...scope} load={load} management={connection} />)
    const dialog = await choose('복제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
    await userEvent.click(await screen.findByRole('button', { name: '계획 목록 새로 불러오기' }))
    await userEvent.click(screen.getByRole('button', { name: '복제본 만들기' }))
    expect(openEditor.mock.calls[0]![1].aborted).toBe(false)
    await act(async () => opening.resolve())
    expect(await screen.findByRole('button', { name: /계획 선택: 겨울 계획 복사본/ })).toBeVisible()
  })

  it('does not unlock an uncertain copy merely because the latest list was fetched', async () => {
    const copy = vi.fn().mockRejectedValue(new Error('response lost after persistence'))
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce({ ...snapshot(), plans: [source, copied] })
    render(<HistoryScreen {...scope} load={load} management={connect(source, { copy })} />)
    const dialog = await choose('복제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
    await userEvent.click(await screen.findByRole('button', { name: '계획 목록 새로 불러오기' }))
    expect(screen.getByRole('button', { name: '복제본 만들기' })).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: '목록에서 확인하기' }))
    expect(await screen.findByRole('button', { name: /계획 선택: 겨울 계획 복사본/ })).toBeVisible()
    expect(copy).toHaveBeenCalledTimes(1)
  })

  it('preserves a server stale flag even when keeping a newer evaluation locally', () => {
    const latest = { ...source.saved!, evaluatedAt: '2026-09-10T12:00:00+09:00' }
    const merged = mergeManagementSnapshot(
      snapshot({ ...source, latest, stale: false }),
      snapshot({ ...source, stale: true }),
    )
    expect(merged.plans[0]!.latest).toEqual(latest)
    expect(merged.plans[0]!.stale).toBe(true)
  })

  it('retains a newer reevaluation when merging delayed management data without restoring deleted plans', () => {
    const latest = {
      ...source.saved!,
      resultId: 'newest-result',
      evaluatedAt: '2026-09-10T12:00:00+09:00',
    }
    const previous = {
      ...snapshot(),
      plans: [
        { ...source, latest },
        { ...draft, scenarioId: 'deleted' },
      ],
    }
    const next = { ...snapshot(), plans: [source, copied] }
    const merged = mergeManagementSnapshot(previous, next)
    expect(merged.plans.map((p) => p.scenarioId)).toEqual(['source', 'new-draft'])
    expect(merged.plans[0]!.latest?.resultId).toBe('newest-result')
    expect(merged.plans[0]!.saved?.resultId).toBe('saved-result')
    expect(next.plans[0]!.latest).toBeNull()
    const changedVersion = mergeManagementSnapshot(
      previous,
      snapshot({ ...source, scenarioVersion: '8' }),
    )
    expect(changedVersion.plans[0]!.latest).toBeNull()
  })

  it('pins the remaining selection after a deletion before opening a newer copy', async () => {
    const first = {
      ...source,
      scenarioId: 'delete-first',
      name: '먼저 삭제',
      savedAt: '2026-09-10T10:00:00+09:00',
    }
    const opening = deferred<void>()
    const remove = vi.fn().mockResolvedValue(undefined)
    const copy = vi.fn().mockResolvedValue(copyReceipt)
    const openEditor = vi.fn().mockReturnValue(opening.promise)
    const load = vi
      .fn()
      .mockResolvedValueOnce({ ...snapshot(), plans: [first, source] })
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce({
        ...snapshot(),
        plans: [source, { ...copied, savedAt: '2026-09-10T11:00:00+09:00' }],
      })
    const connection: ManagementConnection = {
      userId: 'user-1',
      bind: (p) => connect(p, { remove, copy, openEditor }).bind(p),
    }
    render(<HistoryScreen {...scope} load={load} management={connection} />)
    const deletion = await choose('삭제하기')
    await userEvent.click(within(deletion).getByRole('button', { name: '계획 삭제' }))
    await screen.findByRole('heading', { name: '겨울 계획' })
    const copyDialog = await choose('복제하기')
    await userEvent.click(within(copyDialog).getByRole('button', { name: '복제본 만들기' }))
    expect(openEditor.mock.calls[0]![1].aborted).toBe(false)
    await act(async () => opening.resolve())
    expect(await screen.findByRole('heading', { name: '겨울 계획' })).toBeVisible()
  })

  it.each(['copy', 'edit'] as const)(
    'blocks ARCHIVED %s without changing the source',
    async (action) => {
      const archived: HistoryPlan = { ...source, status: 'ARCHIVED' }
      const copy = vi.fn()
      render(
        <HistoryScreen
          {...scope}
          load={async () => snapshot(archived)}
          management={connect(archived, { copy })}
        />,
      )
      const dialog = await choose(action === 'copy' ? '복제하기' : '배치 편집')
      expect(
        within(dialog).getByRole('button', {
          name: action === 'copy' ? '복제본 만들기' : '복제해서 편집',
        }),
      ).toBeDisabled()
      expect(copy).not.toHaveBeenCalled()
    },
  )

  it.each([
    { ...source, cards: [{ ...source.cards[0]!, amount: -600000 }] },
    { ...source, saved: { ...source.saved!, resultId: 'wrong-result' } },
  ])(
    'rejects a copy readback that changed the immutable source snapshot',
    async (changedSource) => {
      const copy = vi.fn().mockResolvedValue(copyReceipt)
      const openEditor = vi.fn()
      const load = vi
        .fn()
        .mockResolvedValueOnce(snapshot())
        .mockResolvedValueOnce({ ...snapshot(), plans: [changedSource, copied] })
      render(
        <HistoryScreen {...scope} load={load} management={connect(source, { copy, openEditor })} />,
      )
      const dialog = await choose('복제하기')
      await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
      await screen.findByRole('alert')
      expect(openEditor).not.toHaveBeenCalled()
    },
  )

  it('keeps the selected source mounted while a newer copy opens asynchronously', async () => {
    const opening = deferred<void>()
    const copy = vi.fn().mockResolvedValue(copyReceipt)
    const openEditor = vi.fn().mockReturnValue(opening.promise)
    const newer = { ...copied, savedAt: '2026-09-10T10:00:00+09:00' }
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce({ ...snapshot(), plans: [source, newer] })
    render(
      <HistoryScreen {...scope} load={load} management={connect(source, { copy, openEditor })} />,
    )
    const dialog = await choose('복제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
    expect(openEditor).toHaveBeenCalledTimes(1)
    expect(openEditor.mock.calls[0]![1].aborted).toBe(false)
    await act(async () => opening.resolve())
    expect(await screen.findByRole('heading', { name: '겨울 계획' })).toBeVisible()
  })

  it('preserves name and old list through a failed conflict refresh and retries with the new ETag', async () => {
    const updatedDraft = { ...draft, scenarioVersion: '8' }
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot(draft))
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(snapshot(updatedDraft))
      .mockResolvedValueOnce(snapshot({ ...draft, name: '내 이름', scenarioVersion: '9' }))
    const rename = vi
      .fn()
      .mockRejectedValueOnce(
        new ApiError(409, { code: 'VERSION_CONFLICT', message: '', requestId: '' }),
      )
      .mockResolvedValueOnce({ scenarioId: 'source', name: '내 이름', scenarioVersion: '9' })
    const connection: ManagementConnection = {
      userId: 'user-1',
      bind: (p) => ({
        ...scope,
        userId: 'user-1',
        scenarioId: p.scenarioId,
        scenarioVersion: p.scenarioVersion,
        status: p.status,
        ifMatch: p.scenarioVersion === '8' ? '"8"' : '"7"',
        rename,
      }),
    }
    render(<HistoryScreen {...scope} load={load} management={connection} />)
    const dialog = await choose('이름 변경')
    await userEvent.clear(within(dialog).getByLabelText('계획 이름'))
    await userEvent.type(within(dialog).getByLabelText('계획 이름'), '내 이름')
    await userEvent.click(within(dialog).getByRole('button', { name: '이름 저장' }))
    await userEvent.click(await screen.findByRole('button', { name: '계획 목록 새로 불러오기' }))
    expect(screen.getByLabelText('계획 이름')).toHaveValue('내 이름')
    expect(screen.getByRole('heading', { name: '겨울 계획', hidden: true })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: '계획 목록 새로 불러오기' }))
    expect(screen.getByLabelText('계획 이름')).toHaveValue('내 이름')
    await userEvent.click(screen.getByRole('button', { name: '이름 저장' }))
    expect(await screen.findByRole('heading', { name: '내 이름' })).toBeVisible()
    expect(rename.mock.calls[1]![0].ifMatch).toBe('"8"')
  })

  it('allows an independent reevaluation update while preserving the saved source of a copy', async () => {
    const latest = {
      ...source.saved!,
      resultId: 'reevaluated',
      evaluatedAt: '2026-09-10T11:00:00+09:00',
    }
    const copy = vi.fn().mockResolvedValue(copyReceipt)
    const openEditor = vi.fn().mockResolvedValue(undefined)
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce({ ...snapshot(), plans: [{ ...source, latest, stale: true }, copied] })
    render(
      <HistoryScreen {...scope} load={load} management={connect(source, { copy, openEditor })} />,
    )
    const dialog = await choose('복제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
    expect(openEditor).toHaveBeenCalledTimes(1)
    expect(await screen.findByRole('button', { name: /계획 선택: 겨울 계획 복사본/ })).toBeVisible()
  })

  it('focuses the name field, returns to management choices and restores the trigger on cancel', async () => {
    render(
      <HistoryScreen {...scope} load={async () => snapshot(draft)} management={connect(draft)} />,
    )
    const dialog = await choose('이름 변경')
    expect(within(dialog).getByLabelText('계획 이름')).toHaveFocus()
    await userEvent.click(within(dialog).getByRole('button', { name: /관리 메뉴로/ }))
    await userEvent.click(screen.getByRole('button', { name: '삭제하기' }))
    await userEvent.click(screen.getByRole('button', { name: '취소' }))
    expect(screen.getByRole('button', { name: '계획 관리' })).toHaveFocus()
    await userEvent.click(screen.getByRole('button', { name: '계획 관리' }))
    expect(screen.getByRole('button', { name: '복제하기' })).toBeVisible()
  })

  it.each([
    { userId: 'user-2' },
    { scenarioId: 'elsewhere' },
    { scenarioVersion: '6' },
    { status: 'SAVED' as const },
    { businessId: 'another-business' },
    { ifMatch: '' },
  ])('rejects stale or incomplete rename binding %j', async (override) => {
    const rename = vi.fn()
    render(
      <HistoryScreen
        {...scope}
        load={async () => snapshot(draft)}
        management={connect(draft, { ...override, rename })}
      />,
    )
    const dialog = await choose('이름 변경')
    expect(within(dialog).getByRole('button', { name: '이름 저장' })).toBeDisabled()
    expect(rename).not.toHaveBeenCalled()
  })

  it.each([
    { ...copied, cards: source.cards },
    { ...copied, saved: source.saved },
    { ...copied, cards: [{ ...copied.cards[0]!, executionMonths: ['2026-10'] }] },
  ])('does not open an invalid copy or present it as successful', async (invalidCopy) => {
    const copy = vi.fn().mockResolvedValue(copyReceipt)
    const openEditor = vi.fn()
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce({ ...snapshot(), plans: [source, invalidCopy] })
    render(
      <HistoryScreen {...scope} load={load} management={connect(source, { copy, openEditor })} />,
    )
    const dialog = await choose('복제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/결과를 확인하지 못/)
    expect(screen.queryByText(/복제본을 작성 중인 초안으로 만들었/)).not.toBeInTheDocument()
    expect(openEditor).not.toHaveBeenCalled()
  })

  it('keeps an uncertain failure locked even after closing and reopening its dialog', async () => {
    const copy = vi.fn().mockRejectedValue(new Error('connection lost'))
    render(
      <HistoryScreen
        {...scope}
        load={async () => snapshot()}
        management={connect(source, { copy })}
      />,
    )
    const dialog = await choose('복제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
    await screen.findByRole('alert')
    await userEvent.click(screen.getByRole('button', { name: '취소' }))
    await userEvent.click(screen.getByRole('button', { name: '계획 관리' }))
    expect(screen.getByRole('button', { name: '복제본 만들기' })).toBeDisabled()
    expect(copy).toHaveBeenCalledTimes(1)
  })

  it.each([401, 403, 404])(
    'provides a safe access error for HTTP %i while preserving the plan',
    async (status) => {
      const remove = vi.fn().mockRejectedValue(
        new ApiError(status, {
          code: 'RESOURCE_NOT_FOUND',
          message: 'secret internal data',
          requestId: 'r',
        }),
      )
      render(
        <HistoryScreen
          {...scope}
          load={async () => snapshot()}
          management={connect(source, { remove })}
        />,
      )
      const dialog = await choose('삭제하기')
      await userEvent.click(within(dialog).getByRole('button', { name: '계획 삭제' }))
      expect(await screen.findByRole('alert')).toHaveTextContent(status === 401 ? /로그인/ : /접근/)
      expect(screen.getByRole('button', { name: '계획 삭제' })).toBeDisabled()
      expect(screen.queryByText('secret internal data')).not.toBeInTheDocument()
    },
  )

  it('keeps sample operations disabled even when command adapters are supplied', async () => {
    const copy = vi.fn()
    render(
      <HistoryScreen
        {...scope}
        load={async () => ({ ...snapshot(), isSample: true })}
        management={connect(source, { copy })}
      />,
    )
    const dialog = await choose('복제하기')
    expect(within(dialog).getByRole('button', { name: '복제본 만들기' })).toBeDisabled()
    expect(within(dialog).getByText(/샘플 계획은 변경하지/)).toBeVisible()
    expect(copy).not.toHaveBeenCalled()
  })

  it('requires a matching user, store, scenario and version before enabling writes', async () => {
    render(
      <HistoryScreen
        {...scope}
        load={async () => snapshot(draft)}
        management={connect(draft, { storeId: 'another-store' })}
      />,
    )
    const dialog = await choose('이름 변경')
    await userEvent.clear(within(dialog).getByLabelText('계획 이름'))
    await userEvent.type(within(dialog).getByLabelText('계획 이름'), '새 이름')
    expect(within(dialog).getByRole('button', { name: '이름 저장' })).toBeDisabled()
  })

  it('does not assume that the draft-only rename API supports saved plans', async () => {
    const rename = vi.fn()
    render(
      <HistoryScreen
        {...scope}
        load={async () => snapshot()}
        management={connect(source, { rename })}
      />,
    )
    const dialog = await choose('이름 변경')
    expect(within(dialog).getByRole('button', { name: '이름 저장' })).toBeDisabled()
    expect(within(dialog).getByText(/작성 중인 초안만/)).toBeVisible()
    expect(rename).not.toHaveBeenCalled()
  })

  it('validates a trimmed name, sends the server ETag and reflects only confirmed rename data', async () => {
    const readback = deferred<HistorySnapshot>()
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot(draft))
      .mockReturnValueOnce(readback.promise)
    const rename = vi
      .fn()
      .mockResolvedValue({ scenarioId: 'source', name: '새 이름', scenarioVersion: '8' })
    render(<HistoryScreen {...scope} load={load} management={connect(draft, { rename })} />)
    const dialog = await choose('이름 변경')
    const input = within(dialog).getByLabelText('계획 이름')
    await userEvent.clear(input)
    await userEvent.type(input, ' '.repeat(2))
    expect(within(dialog).getByRole('button', { name: '이름 저장' })).toBeDisabled()
    await userEvent.type(input, '가'.repeat(41))
    expect(input).toHaveAttribute('aria-invalid', 'true')
    expect(within(dialog).getByRole('button', { name: '이름 저장' })).toBeDisabled()
    await userEvent.clear(input)
    await userEvent.type(input, '  새 이름  ')
    await userEvent.dblClick(within(dialog).getByRole('button', { name: '이름 저장' }))
    expect(rename).toHaveBeenCalledExactlyOnceWith({
      name: '새 이름',
      ifMatch: '"7"',
      signal: expect.any(AbortSignal),
    })
    expect(within(dialog).getByRole('button', { name: '닫기' })).toBeDisabled()
    expect(screen.getByRole('heading', { name: '겨울 계획', hidden: true })).toBeInTheDocument()
    await act(async () =>
      readback.resolve(snapshot({ ...draft, name: '새 이름', scenarioVersion: '8' })),
    )
    expect(await screen.findByRole('heading', { name: '새 이름' })).toBeVisible()
    expect(screen.getByRole('button', { name: /계획 선택: 새 이름/ })).toBeVisible()
  })

  it('requires explicit deletion confirmation and shows the empty state after verified removal', async () => {
    const remove = vi.fn().mockResolvedValue(undefined)
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce({ ...scope, isSample: false, plans: [] })
    render(<HistoryScreen {...scope} load={load} management={connect(source, { remove })} />)
    const dialog = await choose('삭제하기')
    expect(within(dialog).getByText('겨울 계획')).toBeVisible()
    expect(remove).not.toHaveBeenCalled()
    await userEvent.click(within(dialog).getByRole('button', { name: '계획 삭제' }))
    expect(await screen.findByRole('heading', { name: '아직 저장한 계획이 없어요' })).toBeVisible()
    expect(remove).toHaveBeenCalledTimes(1)
  })

  it('blocks ACTIVE deletion before calling the adapter', async () => {
    const plan: HistoryPlan = { ...source, status: 'ACTIVE' }
    const remove = vi.fn()
    render(
      <HistoryScreen
        {...scope}
        load={async () => snapshot(plan)}
        management={connect(plan, { remove })}
      />,
    )
    const dialog = await choose('삭제하기')
    expect(within(dialog).getByRole('button', { name: '계획 삭제' })).toBeDisabled()
    expect(within(dialog).getByText(/목표 계획은 삭제할 수 없/)).toBeVisible()
    expect(remove).not.toHaveBeenCalled()
  })

  it('copies to a new draft, preserves the source and opens only the confirmed draft identity', async () => {
    const original = snapshot()
    const copy = vi.fn().mockResolvedValue(copyReceipt)
    const openEditor = vi.fn().mockResolvedValue(undefined)
    const load = vi
      .fn()
      .mockResolvedValueOnce(original)
      .mockResolvedValueOnce({ ...snapshot(), plans: [source, copied] })
    render(
      <HistoryScreen {...scope} load={load} management={connect(source, { copy, openEditor })} />,
    )
    const dialog = await choose('복제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제본 만들기' }))
    expect(await screen.findByRole('button', { name: /계획 선택: 겨울 계획 복사본/ })).toBeVisible()
    expect(copy).toHaveBeenCalledExactlyOnceWith({
      name: '겨울 계획 복사본',
      useLatestTwin: false,
      signal: expect.any(AbortSignal),
    })
    expect(openEditor).toHaveBeenCalledExactlyOnceWith(
      { ...scope, userId: 'user-1', scenarioId: 'new-draft', scenarioVersion: '1' },
      expect.any(AbortSignal),
    )
    expect(original).toEqual(snapshot())
    expect(screen.getByRole('heading', { name: '겨울 계획' })).toBeVisible()
  })

  it('opens an existing draft for editing without making another copy', async () => {
    const copy = vi.fn()
    const openEditor = vi.fn().mockResolvedValue(undefined)
    render(
      <HistoryScreen
        {...scope}
        load={async () => snapshot(draft)}
        management={connect(draft, { copy, openEditor })}
      />,
    )
    const dialog = await choose('배치 편집')
    await userEvent.click(within(dialog).getByRole('button', { name: '초안 열기' }))
    expect(openEditor).toHaveBeenCalledExactlyOnceWith(
      { ...scope, userId: 'user-1', scenarioId: 'source', scenarioVersion: '7' },
      expect.any(AbortSignal),
    )
    expect(copy).not.toHaveBeenCalled()
  })

  it('retries only readback after a successful delete whose list refresh failed', async () => {
    const remove = vi.fn().mockResolvedValue(undefined)
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ ...scope, isSample: false, plans: [] })
    render(<HistoryScreen {...scope} load={load} management={connect(source, { remove })} />)
    const dialog = await choose('삭제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '계획 삭제' }))
    await userEvent.click(await screen.findByRole('button', { name: '결과 다시 확인' }))
    expect(await screen.findByRole('heading', { name: '아직 저장한 계획이 없어요' })).toBeVisible()
    expect(remove).toHaveBeenCalledTimes(1)
  })

  it('does not duplicate a created draft when opening its editor fails', async () => {
    const copy = vi.fn().mockResolvedValue(copyReceipt)
    const openEditor = vi
      .fn()
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(undefined)
    const load = vi
      .fn()
      .mockResolvedValueOnce(snapshot())
      .mockResolvedValueOnce({ ...snapshot(), plans: [source, copied] })
    render(
      <HistoryScreen {...scope} load={load} management={connect(source, { copy, openEditor })} />,
    )
    const dialog = await choose('배치 편집')
    await userEvent.click(within(dialog).getByRole('button', { name: '복제해서 편집' }))
    await userEvent.click(await screen.findByRole('button', { name: '초안 다시 열기' }))
    expect(copy).toHaveBeenCalledTimes(1)
    expect(openEditor).toHaveBeenCalledTimes(2)
    expect(openEditor.mock.calls[1]![0].scenarioId).toBe('new-draft')
  })

  it('preserves the entered name and blocks blind resubmission after a version conflict', async () => {
    const rename = vi
      .fn()
      .mockRejectedValue(
        new ApiError(409, { code: 'VERSION_CONFLICT', message: 'internal detail', requestId: 'r' }),
      )
    render(
      <HistoryScreen
        {...scope}
        load={async () => snapshot(draft)}
        management={connect(draft, { rename })}
      />,
    )
    const dialog = await choose('이름 변경')
    await userEvent.clear(within(dialog).getByLabelText('계획 이름'))
    await userEvent.type(within(dialog).getByLabelText('계획 이름'), '보존할 이름')
    await userEvent.click(within(dialog).getByRole('button', { name: '이름 저장' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/다른 곳에서 변경/)
    expect(within(dialog).getByLabelText('계획 이름')).toHaveValue('보존할 이름')
    expect(within(dialog).getByRole('button', { name: '이름 저장' })).toBeDisabled()
    expect(screen.queryByText('internal detail')).not.toBeInTheDocument()
  })

  it('aborts work and ignores a late response after changing store', async () => {
    const pending = deferred<void>()
    const remove = vi.fn().mockReturnValue(pending.promise)
    const load = vi.fn().mockResolvedValue(snapshot())
    const view = render(
      <HistoryScreen {...scope} load={load} management={connect(source, { remove })} />,
    )
    const dialog = await choose('삭제하기')
    await userEvent.click(within(dialog).getByRole('button', { name: '계획 삭제' }))
    const secondScope = { businessId: 'biz-2', storeId: 'store-2' }
    view.rerender(
      <HistoryScreen {...secondScope} load={async () => ({ ...snapshot(), ...secondScope })} />,
    )
    expect(remove.mock.calls[0]![0].aborted).toBe(true)
    await act(async () => pending.resolve())
    expect(await screen.findByRole('heading', { name: '겨울 계획' })).toBeVisible()
    expect(load).toHaveBeenCalledTimes(1)
  })
})
