import { expect, it } from 'vitest'
import { planningMonths } from '../planningMonths'
it('uses the frozen analysis calendar when no financial forecast is available', () => {
  expect(planningMonths([], '2026-09-22')).toEqual(['2026-09', '2026-10', '2026-11', '2026-12', '2027-01', '2027-02', '2027-03', '2027-04', '2027-05', '2027-06', '2027-07', '2027-08'])
  expect(planningMonths(['2025-01'], '2026-09-22')).toEqual(['2025-01'])
})
it.each([undefined, 'invalid', '2026-02-30', '2026-13-01'])('does not invent a calendar without a valid basis (%s)', baseDate => {
  expect(planningMonths([], baseDate)).toEqual([])
})
