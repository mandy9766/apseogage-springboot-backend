import { expect, it } from 'vitest'
import { customCardInput } from '../customCardInput'

it('requires explicit amount and application; zero is an intentional amount', () => {
  expect(() => customCardInput('새 광고', '', 'ONE_TIME_EXPENSE')).toThrow()
  expect(() => customCardInput('새 광고', '1', '')).toThrow()
  expect(() => customCardInput(' ', '1', 'ONE_TIME_EXPENSE')).toThrow()
  expect(() => customCardInput('가'.repeat(101), '1', 'ONE_TIME_EXPENSE')).toThrow()
  expect(() => customCardInput('광고', '-1', 'ONE_TIME_EXPENSE')).toThrow()
  expect(customCardInput('새 광고', '0', 'ONE_TIME_EXPENSE').effects[0]!.value).toBe(0)
})
it('creates a custom card without inventing preset, schedule or butterfly effects', () => {
  const body = customCardInput(' 커피 트럭 ', '1.5', 'ONE_TIME_EXPENSE')
  expect(body).toMatchObject({
    title: '커피 트럭',
    actionType: 'CUSTOM',
    kind: 'DECISION',
    executionMonths: [],
    runDurationMonths: null,
  })
  expect(body).not.toHaveProperty('presetId')
  expect(body.effects).toHaveLength(1)
  expect(body.effects[0]).toMatchObject({
    value: 15000,
    effectType: 'ONE_TIME_EXPENSE',
    source: 'USER_INPUT',
    durationMonths: null,
    paymentTerms: { mode: 'LUMP_SUM' },
  })
  expect(customCardInput('운영', '2', 'RECURRING_EXPENSE').effects[0]).toMatchObject({
    recurrence: 'MONTHLY',
    paymentTerms: null,
  })
  expect(customCardInput('판매', '2', 'ONE_TIME_INCOME').effects[0]).toMatchObject({
    effectType: 'ONE_TIME_INCOME',
    direction: 'INCREASE',
    paymentTerms: null,
  })
})
