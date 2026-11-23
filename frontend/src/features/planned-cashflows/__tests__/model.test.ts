import { expect, it } from 'vitest'
import { draftFrom, normalizeDraft } from '../model'

const draft = {
  direction: 'OUT',
  amount: '120000',
  plannedAt: '2026-10-25',
  category: 'FIXED_OPEX',
  description: '월세',
  recurrenceType: 'MONTHLY',
  dayOfMonth: '25',
  effectiveFrom: '',
  effectiveTo: '',
} as const
it('normalizes monthly input and defaults only its effective start to the chosen planned date', () => {
  expect(normalizeDraft(draft)).toEqual({
    direction: 'OUT',
    amount: 120000,
    plannedAt: '2026-10-25',
    category: 'FIXED_OPEX',
    description: '월세',
    recurrence: {
      frequency: 'MONTHLY',
      interval: 1,
      dayOfMonth: 25,
      effectiveFrom: '2026-10-25',
      effectiveTo: null,
      invalidDayPolicy: 'LAST_CALENDAR_DAY',
    },
  })
})
it('rejects impossible dates, unsafe money, and invalid monthly periods', () => {
  expect(() => normalizeDraft({ ...draft, plannedAt: '2026-02-30' })).toThrow(/날짜/)
  expect(() => normalizeDraft({ ...draft, amount: '9007199254740992' })).toThrow(/금액/)
  expect(() => normalizeDraft({ ...draft, amount: '1.5' })).toThrow(/금액/)
  expect(() => normalizeDraft({ ...draft, dayOfMonth: '32' })).toThrow(/반복일/)
  expect(() =>
    normalizeDraft({ ...draft, effectiveFrom: '2026-11-01', effectiveTo: '2026-10-31' }),
  ).toThrow(/종료일/)
  expect(() => normalizeDraft({ ...draft, description: 'x'.repeat(256) })).toThrow(/설명/)
})

it('retains a saved recurrence and its explicit effective period while editing', () => {
  const existing = {
    plannedId: 'cfe_2',
    direction: 'IN',
    amount: 4000,
    plannedAt: '2026-10-25',
    category: 'SALES',
    description: '정기 입금',
    flowStatus: 'PLANNED',
    excluded: false,
    recurrence: {
      frequency: 'MONTHLY',
      interval: 1,
      dayOfMonth: 31,
      effectiveFrom: '2026-11-01',
      effectiveTo: '2027-03-31',
      invalidDayPolicy: 'LAST_CALENDAR_DAY',
    },
    createdAt: '2026-09-18T00:00:00Z',
    updatedAt: '2026-09-18T00:00:00Z',
  } as const
  expect(normalizeDraft(draftFrom(existing))).toEqual({
    direction: 'IN',
    amount: 4000,
    plannedAt: '2026-10-25',
    category: 'SALES',
    description: '정기 입금',
    recurrence: existing.recurrence,
  })
})
