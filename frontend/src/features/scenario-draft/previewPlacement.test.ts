import { describe, expect, it } from 'vitest'
import { reconcilePlacement, validPreviewLayout } from './previewPlacement'

describe('S15P21A308-305 / FR-SCN-016 최신 입력과 배치 복원', () => {
  it('다른 카드 기간 변경은 현재 카드의 이동·잠금·효과를 지우지 않는다', () => {
    const previous: Parameters<typeof reconcilePlacement>[4] = {
      span: { a: [7, 8], b: [3, 3], removed: [2, 4] },
      locks: { a: true, removed: true },
      rip: { a: { on: false }, removed: { on: true } },
      source: { a: 'same', b: 'before' },
    }
    const result = reconcilePlacement(
      ['a', 'b', 'new'],
      { a: [1, 2], b: [5, 6], new: [8, 8] },
      { a: 'same', b: 'changed', new: 'new' },
      { a: { on: true }, b: { on: false }, new: { on: true } },
      previous,
    )
    expect(result).toEqual({
      span: { a: [7, 8], b: [5, 6], new: [8, 8] },
      locks: { a: true },
      rip: { a: { on: false }, b: { on: false }, new: { on: true } },
    })
  })

  it('반복 계획의 추천 배치 메모는 한 회차 길이로도 복원된다', () => {
    expect(
      validPreviewLayout(
        { span: { a: [8, 9] }, locks: { a: true } },
        ['a'],
        { a: [2, 7] },
        { a: { starts: [2, 6], len: 2 } },
      ),
    ).toBe(true)
    expect(
      validPreviewLayout(
        { span: { a: [10, 12] }, locks: {} },
        ['a'],
        { a: [2, 7] },
        { a: { starts: [2, 6], len: 2 } },
      ),
    ).toBe(false)
    expect(
      validPreviewLayout({ span: { other: [2, 7] }, locks: {} }, ['a'], { a: [2, 7] }, null),
    ).toBe(false)
  })
})
