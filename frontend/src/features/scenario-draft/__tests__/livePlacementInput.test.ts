import { afterEach, expect, it, vi } from 'vitest'
import {
  placementChanges,
  recommendationPlacementChanges,
  placementSignature,
  readPlacementVersions,
  writePlacementVersions,
} from '../livePlacementInput'
import type { EditorScenario } from '../scenarioEditorApi'

const months = Array.from({ length: 12 }, (_, i) => `2026-${String(i + 1).padStart(2, '0')}`)
// BR-047 — 카드는 한 번 실행한다. 저장된 실행 월은 하나다.
const draft = { cards: [
  {cardId:'a', title:'광고 A', status:'READY', locked:false, executionMonths:['2026-02'], runDurationMonths:2, scheduleMode:'USER_SELECTED', allowedMonths:[], effects:[]},
  {cardId:'b', title:'광고 B', status:'READY', locked:true, executionMonths:['2026-02'], runDurationMonths:1, scheduleMode:'AUTO_PLACED', allowedMonths:['2026-02','2026-03'], effects:[]},
] } as unknown as EditorScenario
afterEach(() => { localStorage.clear(); vi.restoreAllMocks() })
it('delegates only unlocked manually scheduled cards when explicitly requesting recommendations', () => {
  expect(recommendationPlacementChanges(draft,months,{span:{a:[1,2],b:[1,1]},locks:{a:false,b:true}}))
    .toEqual([{cardId:'a',body:{scheduleMode:'AUTO_PLACED',allowedMonths:months,executionMonths:['2026-02'],locked:false}}])
  expect(recommendationPlacementChanges(draft,months,{span:{a:[1,2],b:[1,1]},locks:{a:true,b:true}}))
    .toEqual([{cardId:'a',body:{locked:true}}])
})
it('sends only the start month and lock — schedule mode and candidates stay on the server (F-10)', () => {
  expect(placementChanges(draft, months, {span:{a:[2,3], b:[1,1]},locks:{a:true,b:true}}))
    .toEqual([{cardId:'a', body:{executionMonths:['2026-03'], locked:true}}])
})
it('does not write an unchanged layout', () => {
  expect(placementChanges(draft, months, {span:{a:[1,2],b:[1,1]},locks:{a:false,b:true}})).toEqual([])
})
it('moves a locked card while keeping it locked — outside its candidates too (BR-041)', () => {
  expect(placementChanges(draft,months,{span:{a:[1,2],b:[6,6]},locks:{a:false,b:true}}))
    .toEqual([{cardId:'b', body:{executionMonths:['2026-07'], locked:true}}])
})
it('sends only the lock when the month is unchanged', () => {
  expect(placementChanges(draft,months,{span:{a:[1,2],b:[1,1]},locks:{a:true,b:true}}))
    .toEqual([{cardId:'a', body:{locked:true}}])
})
it('keeps a run that continues past the year instead of rejecting it', () => {
  expect(placementChanges(draft,months,{span:{a:[11,12],b:[1,1]},locks:{b:true}})[0]?.body).toMatchObject({executionMonths:['2026-12']})
})
it('supports explicitly unlocking and moving a card together', () => {
  expect(placementChanges(draft,months,{span:{a:[1,2],b:[2,2]},locks:{a:false,b:false}})[0]?.body).toEqual({executionMonths:['2026-03'],locked:false})
})
it('rejects a layout whose run length differs from the saved duration', () => {
  expect(() => placementChanges(draft,months,{span:{a:[1,3],b:[1,1]},locks:{}})).toThrow()
})

it('stores versions by month and restores them as indices (F-11)', () => {
  const sig = placementSignature(draft.cards)
  const memos = [{ id: 2, basis: sig, layout: { span: { a: [3, 4] as [number, number], b: [1, 1] as [number, number] }, locks: { a: true } } }]
  expect(writePlacementVersions('k', sig, months, memos)).toBe(true)
  expect(JSON.parse(localStorage.getItem('k')!)[0].starts).toEqual({ a: ['2026-04', 2], b: ['2026-02', 1] })
  // 기준 기간이 한 달 밀려도 같은 달을 가리킨다.
  const shifted = months.map((_, i) => `2026-${String(i + 2).padStart(2, '0')}`.replace('2026-13', '2027-01'))
  expect(readPlacementVersions('k', sig, shifted).memos[0]!.layout.span).toEqual({ a: [2, 3], b: [0, 0] })
})
it('drops versions saved for another card composition and reports how many', () => {
  const sig = placementSignature(draft.cards)
  writePlacementVersions('k', sig, months, [{ id: 1, basis: sig, layout: { span: { a: [1, 2] }, locks: {} } }])
  const changed = placementSignature(draft.cards.map(c => c.cardId === 'a' ? { ...c, runDurationMonths: 3 } : c))
  expect(readPlacementVersions('k', changed, months)).toEqual({ memos: [], removed: 1, available: true })
  // 금액·효과만 바뀐 경우는 서명이 같다.
  expect(placementSignature(draft.cards.map(c => ({ ...c, effects: [{} as never] })))).toBe(sig)
})
it('reports storage that cannot be written instead of throwing', () => {
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('quota') })
  expect(writePlacementVersions('k', 's', months, [{ id: 1, basis: 's', layout: { span: { a: [0, 0] }, locks: {} } }])).toBe(false)
})
