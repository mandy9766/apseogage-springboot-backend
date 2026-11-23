import { describe, expect, it } from 'vitest'
import { createLayoutHistory, layoutHistory } from './layoutHistory'

const first = { span: { cardA: [2, 3] as [number, number] }, locks: {} }
const locked = { ...first, locks: { cardA: true } }
describe('S15P21A308-305 / FR-SCN-016 배치 메모', () => {
  it('잠금 변경도 되돌리고 다시 실행하며 새 변경은 redo를 비운다', () => {
    const changed = layoutHistory(createLayoutHistory(first), { type: 'change', layout: locked })
    const undone = layoutHistory(changed, { type: 'undo' })
    expect(undone.present.locks).toEqual({})
    expect(layoutHistory(undone, { type: 'redo' }).present.locks).toEqual({ cardA: true })
    const moved = layoutHistory(undone, {
      type: 'change',
      layout: { ...first, span: { cardA: [7, 8] } },
    })
    expect(layoutHistory(moved, { type: 'redo' }).present.span.cardA).toEqual([7, 8])
  })

  it('메모 삭제 후 저장해도 ID가 겹치지 않고 계산값을 저장하지 않는다', () => {
    let state = createLayoutHistory(first)
    state = layoutHistory(state, { type: 'save', basis: 'input-v1' })
    state = layoutHistory(state, { type: 'save', basis: 'input-v1' })
    state = layoutHistory(state, { type: 'remove', id: 1 })
    state = layoutHistory(state, { type: 'save', basis: 'input-v2' })
    expect(state.memos.map((m) => m.id)).toEqual([2, 3])
    expect(state.memos[1]).toEqual({ id: 3, basis: 'input-v2', layout: first })
    expect(state.present).toEqual(first)
  })

  it('현재 입력과 맞지 않는 메모는 복원하지 않고 현재 배치를 보존한다', () => {
    let state = layoutHistory(createLayoutHistory(first), { type: 'save', basis: 'old-period' })
    state = layoutHistory(state, { type: 'change', layout: locked })
    const result = layoutHistory(state, { type: 'restore', id: 1, validate: () => false })
    expect(result.present).toEqual(locked)
    expect(result.error).toBeTruthy()
  })

  it('입력 버전이 바뀌어도 배치만 복원하여 현재 금액/효과 계산을 다시 하도록 한다', () => {
    let state = layoutHistory(createLayoutHistory(first), { type: 'save', basis: 'old-amount' })
    state = layoutHistory(state, {
      type: 'change',
      layout: { span: { cardA: [8, 9] }, locks: { cardA: true } },
    })
    const restored = layoutHistory(state, {
      type: 'restore',
      id: 1,
      validate: (layout) => layout.span.cardA?.[1] === 3,
    })
    expect(restored.present).toEqual(first)
    expect(restored.past).toHaveLength(2)
    expect(layoutHistory(restored, { type: 'undo' }).present.span.cardA).toEqual([8, 9])
    expect(restored.error).toBeNull()
  })
})
