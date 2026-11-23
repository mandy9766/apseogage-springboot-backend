import { expect, it } from 'vitest'
import { recentPlan } from '../useAiChat'

const staff = { title: '직원 채용', presetId: 'hire-staff', amount: 1200000, startMonth: '2026-12', durationMonths: null, missing: [] }
const rent = { title: '장비 렌탈', presetId: 'rent-equipment', amount: null, startMonth: null, durationMonths: null, missing: ['AMOUNT'] }
const answer = (collect: unknown) => ({ kind: 'answer', response: { collect }, context: {} }) as never

it('sends the previous what-if basket so a bare "월 30만원" keeps the other plans', () => {
  const plan = recentPlan([
    { kind: 'user', content: '아 장비 렌탈도 같이' } as never,
    answer({ tool: 'WHAT_IF_SIMULATE', ...rent, items: [staff, rent] }),
  ])
  expect(plan).toEqual([
    { presetId: 'hire-staff', title: '직원 채용', amount: 1200000, startMonth: '2026-12', durationMonths: null },
    { presetId: 'rent-equipment', title: '장비 렌탈', amount: null, startMonth: null, durationMonths: null },
  ])
})

it('uses the single collect when the answer has no items', () => {
  expect(recentPlan([answer({ tool: 'WHAT_IF_SIMULATE', ...staff })])).toHaveLength(1)
})

it('sends nothing when the last answer was not a what-if calculation or the user spoke last', () => {
  expect(recentPlan([answer({ tool: 'WHAT_IF_LIMIT', ...staff, items: [staff] })])).toEqual([])
  expect(recentPlan([answer(null)])).toEqual([])
  expect(recentPlan([answer({ tool: 'WHAT_IF_SIMULATE', ...staff }), { kind: 'user', content: 'x' } as never])).toEqual([])
  expect(recentPlan([])).toEqual([])
})
