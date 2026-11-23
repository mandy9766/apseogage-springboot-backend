export interface Layout {
  span: Record<string, [number, number]>
  locks: Record<string, boolean>
}
export interface Memo {
  id: number
  basis: string
  layout: Layout
}
interface LayoutHistory {
  present: Layout
  past: Layout[]
  future: Layout[]
  memos: Memo[]
  nextMemoId: number
  activeMemoId: number | null
  error: string | null
}
type Action =
  | { type: 'change'; layout: Layout }
  | { type: 'undo' | 'redo' }
  | { type: 'save'; basis: string }
  | { type: 'remove'; id: number }
  | { type: 'restore'; id: number; validate: (layout: Layout) => boolean }

/** `memos` 는 브라우저에 보관해 둔 배치 버전이다 (Spec 2026-09-25-placement-recommendation-flow F-11). */
export const createLayoutHistory = (layout: Layout, memos: Memo[] = []): LayoutHistory => ({
  present: structuredClone(layout),
  past: [],
  future: [],
  memos: structuredClone(memos),
  nextMemoId: memos.reduce((max, m) => Math.max(max, m.id), 0) + 1,
  activeMemoId: null,
  error: null,
})
export function layoutHistory(state: LayoutHistory, action: Action): LayoutHistory {
  switch (action.type) {
    case 'change':
      if (JSON.stringify(state.present) === JSON.stringify(action.layout)) return state
      return {
        ...state,
        present: structuredClone(action.layout),
        past: [...state.past.slice(-19), state.present],
        future: [],
        activeMemoId: null,
        error: null,
      }
    case 'undo': {
      const previous = state.past.at(-1)
      return previous
        ? {
            ...state,
            present: previous,
            past: state.past.slice(0, -1),
            future: [state.present, ...state.future.slice(0, 19)],
            activeMemoId: null,
            error: null,
          }
        : state
    }
    case 'redo': {
      const next = state.future[0]
      return next
        ? {
            ...state,
            present: next,
            past: [...state.past.slice(-19), state.present],
            future: state.future.slice(1),
            activeMemoId: null,
            error: null,
          }
        : state
    }
    case 'save':
      return {
        ...state,
        memos: [
          ...state.memos,
          { id: state.nextMemoId, basis: action.basis, layout: structuredClone(state.present) },
        ],
        activeMemoId: state.nextMemoId,
        nextMemoId: state.nextMemoId + 1,
        error: null,
      }
    case 'remove':
      return {
        ...state,
        memos: state.memos.filter((m) => m.id !== action.id),
        activeMemoId: state.activeMemoId === action.id ? null : state.activeMemoId,
      }
    case 'restore': {
      const memo = state.memos.find((m) => m.id === action.id)
      if (!memo || !action.validate(structuredClone(memo.layout)))
        return {
          ...state,
          error: '현재 카드·기간에 맞지 않는 배치 메모예요. 배치를 다시 확인해주세요.',
        }
      return {
        ...layoutHistory(state, { type: 'change', layout: memo.layout }),
        activeMemoId: memo.id,
        error: null,
      }
    }
  }
}
