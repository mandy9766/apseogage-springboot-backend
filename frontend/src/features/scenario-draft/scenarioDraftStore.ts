import { createStore } from 'zustand/vanilla'

export interface DraftScope {
  userId: string
  businessId: string
  storeId: string
}
/** FE-016 openEditor target. Internal boundary, not an HTTP DTO. */
export interface DraftTarget extends DraftScope {
  scenarioId: string
  scenarioVersion: string
}
export interface DraftSeed<T> {
  name: string
  input: T
}
export interface DraftSession<T> extends DraftSeed<T> {
  sessionId: number
  revision: number
  source?: DraftTarget & { etag: string }
}
export interface DraftLoader<T> {
  load: (target: DraftTarget, signal: AbortSignal) => Promise<unknown>
  /** Validate the complete SCN-03 editor input, never a history list projection. */
  validateInput: (input: unknown) => input is T
}
interface OpenOptions {
  discardChanges?: boolean
  signal?: AbortSignal
}
interface DraftState<T> {
  draft: DraftSession<T>
  loading: boolean
  error: string | null
  edit: (input: T) => void
  rename: (name: string) => boolean
  reset: (seed: DraftSeed<T>) => void
  cancelLoad: () => void
  open: (target: DraftTarget, loader: DraftLoader<T>, options?: OpenOptions) => Promise<boolean>
}
export const validDraftName = (name: string) => name.trim().length > 0 && name.trim().length <= 40
const copy = <T>(value: T): T => structuredClone(value)
const sameScope = (a: DraftScope, b: DraftScope) =>
  a.userId === b.userId && a.businessId === b.businessId && a.storeId === b.storeId

/** One store per authenticated workspace (or preview session), never a global draft list. */
export function createScenarioDraftStore<T>(scope: DraftScope, seed: DraftSeed<T>) {
  const owner = copy(scope)
  let sequence = 1
  let pending: AbortController | undefined
  return createStore<DraftState<T>>((set, get) => ({
    draft: { ...copy(seed), sessionId: sequence, revision: 0 },
    loading: false,
    error: null,
    cancelLoad: () => {
      pending?.abort()
      pending = undefined
      set({ loading: false })
    },
    edit: (input) => {
      if (JSON.stringify(get().draft.input) === JSON.stringify(input)) return
      get().cancelLoad()
      set((s) => ({
        draft: { ...s.draft, input: copy(input), revision: s.draft.revision + 1 },
        error: null,
      }))
    },
    rename: (name) => {
      if (!validDraftName(name)) return false
      if (get().draft.name === name.trim()) return true
      get().cancelLoad()
      set((s) => ({
        draft: { ...s.draft, name: name.trim(), revision: s.draft.revision + 1 },
        error: null,
      }))
      return true
    },
    reset: (next) => {
      get().cancelLoad()
      set({ draft: { ...copy(next), sessionId: ++sequence, revision: 0 }, error: null })
    },
    open: async (requested, loader, options = {}) => {
      const target = copy(requested)
      if (
        !sameScope(owner, target) ||
        !target.scenarioId ||
        !target.scenarioVersion ||
        (get().draft.revision > 0 && !options.discardChanges)
      ) {
        set({ error: '편집 중인 초안과 불러올 계획의 범위를 확인해주세요.' })
        return false
      }
      get().cancelLoad()
      if (options.signal?.aborted) return false
      const controller = new AbortController()
      pending = controller
      const abort = () => {
        controller.abort()
        if (pending === controller) {
          pending = undefined
          set({ loading: false })
        }
      }
      options.signal?.addEventListener('abort', abort, { once: true })
      set({ loading: true, error: null })
      try {
        const raw = await loader.load(copy(target), controller.signal)
        if (controller.signal.aborted || pending !== controller) return false
        const doc = raw as DraftTarget & {
          status: string
          name: string
          etag: string
          input: unknown
        }
        if (
          !doc ||
          !sameScope(doc, target) ||
          doc.scenarioId !== target.scenarioId ||
          doc.scenarioVersion !== target.scenarioVersion ||
          doc.status !== 'DRAFT' ||
          typeof doc.etag !== 'string' ||
          !doc.etag.trim() ||
          typeof doc.name !== 'string' ||
          !validDraftName(doc.name) ||
          !loader.validateInput(doc.input)
        ) {
          throw new Error('invalid draft detail')
        }
        set({
          draft: {
            sessionId: ++sequence,
            revision: 0,
            name: doc.name,
            input: copy(doc.input),
            source: { ...target, etag: doc.etag },
          },
        })
        return true
      } catch {
        if (!controller.signal.aborted && pending === controller) {
          set({
            error: '초안을 불러오지 못했어요. 현재 편집 내용은 유지됩니다. 다시 조회해주세요.',
          })
        }
        return false
      } finally {
        options.signal?.removeEventListener('abort', abort)
        if (pending === controller) {
          pending = undefined
          set({ loading: false })
        }
      }
    },
  }))
}
