import { describe, expect, it, vi } from 'vitest'
import { createScenarioDraftStore } from './scenarioDraftStore'

const scope = { userId: 'user-1', businessId: 'business-1', storeId: 'store-1' }
const target = { ...scope, scenarioId: 'copy-1', scenarioVersion: '7' }
const input = () => ({ cards: [{ id: 'card-1', amount: 1000000, locked: true }], months: [2, 4] })
type Input = ReturnType<typeof input>
const document = () => ({
  ...target,
  name: '복제한 계획',
  status: 'DRAFT',
  etag: '"7"',
  input: input(),
})
const validateInput = (value: unknown): value is Input =>
  !!value && Array.isArray((value as Input).cards) && Array.isArray((value as Input).months)
const create = () => createScenarioDraftStore(scope, { name: '내 계획', input: input() })
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { resolve, promise }
}

describe('S15P21A308-305 / FR-SCN-015·016 단일 초안', () => {
  it('새 계획은 기존 카드·잠금·기간을 전체 교체하고 입력 원본과 독립적이다', () => {
    const store = create()
    const next = { cards: [{ id: 'card-2', amount: 3000000, locked: false }], months: [9] }
    store.getState().reset({ name: '새 계획', input: next })
    next.cards[0]!.amount = 9000000
    expect(store.getState().draft.input).toEqual({
      cards: [{ id: 'card-2', amount: 3000000, locked: false }],
      months: [9],
    })
    expect(store.getState().draft.source).toBeUndefined()
    expect(store.getState().draft.revision).toBe(0)
  })

  it('다른 store의 편집과 이름이 섞이지 않고 빈/긴 이름은 거부한다', () => {
    const a = create(),
      b = create()
    a.getState().edit({ cards: [], months: [] })
    expect(a.getState().rename('  계획 A  ')).toBe(true)
    expect(a.getState().rename('   ')).toBe(false)
    expect(a.getState().rename('가'.repeat(41))).toBe(false)
    expect(a.getState().draft.name).toBe('계획 A')
    expect(b.getState().draft.input.cards[0]!.locked).toBe(true)
    expect(b.getState().draft.name).toBe('내 계획')
  })

  it('확인 없이 편집 중 초안을 불러오기로 덮지 않는다', async () => {
    const store = create(),
      load = vi.fn().mockResolvedValue(document())
    store.getState().edit({ cards: [], months: [8] })
    expect(await store.getState().open(target, { load, validateInput })).toBe(false)
    expect(load).not.toHaveBeenCalled()
    expect(
      await store.getState().open(target, { load, validateInput }, { discardChanges: true }),
    ).toBe(true)
    expect(store.getState().draft.name).toBe('복제한 계획')
    expect(store.getState().draft.source).toMatchObject(target)
    expect(store.getState().draft.revision).toBe(0)
  })

  it.each([
    { userId: 'other' },
    { businessId: 'other' },
    { storeId: 'other' },
    { scenarioId: 'original' },
    { scenarioVersion: '8' },
    { status: 'ACTIVE' },
    { status: 'SAVED' },
    { etag: '' },
    { input: { cards: [] } },
  ])('다른 맥락·구형/불완전 상세를 받으면 기존 초안을 유지한다: %j', async (patch) => {
    const store = create()
    expect(
      await store
        .getState()
        .open(target, { load: async () => ({ ...document(), ...patch }), validateInput }),
    ).toBe(false)
    expect(store.getState().draft.name).toBe('내 계획')
    expect(store.getState().error).toBeTruthy()
  })

  it('다른 계정/사업장 target은 조회 자체를 하지 않는다', async () => {
    const store = create(),
      load = vi.fn()
    expect(
      await store.getState().open({ ...target, userId: 'other' }, { load, validateInput }),
    ).toBe(false)
    expect(load).not.toHaveBeenCalled()
  })

  it('늦게 도착한 이전 불러오기 응답은 새 초안을 덮지 않는다', async () => {
    const store = create(),
      first = deferred<ReturnType<typeof document>>()
    const waiting = store.getState().open(target, { load: () => first.promise, validateInput })
    const other = { ...target, scenarioId: 'copy-2' }
    await store
      .getState()
      .open(other, {
        load: async () => ({ ...document(), ...other, name: '두 번째' }),
        validateInput,
      })
    first.resolve(document())
    expect(await waiting).toBe(false)
    expect(store.getState().draft.name).toBe('두 번째')
  })

  it('편집·취소·새 초안 후 늦은 응답을 반영하지 않는다', async () => {
    const store = create(),
      response = deferred<ReturnType<typeof document>>()
    const controller = new AbortController()
    const waiting = store
      .getState()
      .open(target, { load: () => response.promise, validateInput }, { signal: controller.signal })
    controller.abort()
    store.getState().edit({ cards: [], months: [11] })
    response.resolve(document())
    expect(await waiting).toBe(false)
    expect(store.getState().draft.input.months).toEqual([11])
    expect(store.getState().loading).toBe(false)
  })

  it('조회 실패는 이전 입력을 보존하며 재조회 성공만 초안을 바꾼다', async () => {
    const store = create()
    expect(
      await store.getState().open(target, {
        load: async () => {
          throw new Error('offline')
        },
        validateInput,
      }),
    ).toBe(false)
    expect(store.getState().draft.input).toEqual(input())
    expect(
      await store.getState().open(target, { load: async () => document(), validateInput }),
    ).toBe(true)
    expect(store.getState().error).toBeNull()
  })
})
