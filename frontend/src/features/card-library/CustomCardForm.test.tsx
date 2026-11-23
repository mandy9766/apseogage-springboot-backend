import { cleanup, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import userEvent from '@testing-library/user-event'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { CustomCardForm } from './CustomCardForm'
import type { EditorCard } from '@/features/scenario-draft/scenarioEditorApi'
import type { CardClassifier } from './model'

afterEach(cleanup)
it('retains failed input and retry key, but uses a fresh key for an intentional second identical card', async () => {
  const keys: string[] = []
  const create = vi.fn(async (_body: unknown, key: string) => {
    keys.push(key)
    return keys.length === 1 ? null : ({ cardId: 'card_' + keys.length } as EditorCard)
  })
  const classifier: CardClassifier = async () => ({
    category: 'MARKETING', effectType: 'ONE_TIME_EXPENSE', limitations: [],
  })
  renderPrototype(<CustomCardForm busy={false} classifier={classifier} onCreate={create} onAdded={() => {}} />)
  const fill = async () => {
    await userEvent.type(screen.getByLabelText('카드 이름'), '광고')
    await userEvent.click(screen.getByRole('button', { name: '카드 만들기' }))
    expect(await screen.findByLabelText('카드 분류')).toHaveValue('MARKETING')
    await userEvent.type(screen.getByLabelText('직접 카드 금액 (만원)'), '0')
    await userEvent.selectOptions(screen.getByLabelText('적용 방식'), 'ONE_TIME_EXPENSE')
  }
  await fill()
  await userEvent.click(screen.getByRole('button', { name: '카드 저장' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('저장하지 못했어요')
  expect(screen.getByLabelText('카드 이름')).toHaveValue('광고')
  await userEvent.click(screen.getByRole('button', { name: '카드 저장' }))
  expect(screen.getByLabelText('카드 이름')).toHaveValue('')
  await fill()
  await userEvent.click(screen.getByRole('button', { name: '카드 저장' }))
  expect(keys).toHaveLength(3)
  expect(keys[1]).toBe(keys[0])
  expect(keys[2]).not.toBe(keys[0])
})
