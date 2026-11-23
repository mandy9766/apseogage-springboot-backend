import { describe, expect, it } from 'vitest'
import {
  IDLE_CLASSIFICATION,
  beginClassification,
  guessClassification,
  invalidateClassification,
  resolveClassification,
} from '../classification'
import type { CardClassification } from '../model'

const ai: CardClassification = {
  category: 'MARKETING',
  effectType: 'RECURRING_EXPENSE',
  limitations: ['카테고리는 제안이며 사용자가 확정합니다.'],
}

describe('로컬 규칙 — AI 없이도 초안을 만든다 (FR-AI-013)', () => {
  it('카드 이름의 단어로 카테고리와 일회/반복을 추정하고 값은 만들지 않는다', () => {
    expect(guessClassification('알바 한 명 더')).toMatchObject({
      category: 'STAFF',
      effectType: 'RECURRING_EXPENSE',
    })
    expect(guessClassification('제빙기 수리')).toMatchObject({
      category: 'FACILITY',
      effectType: 'ONE_TIME_EXPENSE',
    })
    expect(guessClassification('인스타 광고')).toMatchObject({ category: 'MARKETING' })
    expect(guessClassification('임대 보증금')).toMatchObject({
      category: 'FINANCE',
      effectType: 'ONE_TIME_EXPENSE',
    })
    expect(guessClassification('거래처 바꾸기')).toMatchObject({ category: 'OPERATION' })
    expect(guessClassification('정산 지연')).toMatchObject({ category: 'EXTERNAL' })
  })

  it('맞는 단어가 없으면 카테고리는 null 이고 사용자가 고른다', () => {
    const g = guessClassification('뭔가 새로운 일')
    expect(g.category).toBeNull()
    expect(g.limitations.length).toBeGreaterThan(0)
    expect(Object.keys(g)).not.toContain('amount')
  })
})

describe('분류 상태 기계 — 요청 컨텍스트와 늦은 응답 폐기 (CARD-10 §4)', () => {
  const classifying = beginClassification(IDLE_CLASSIFICATION, '인스타 광고', 1)

  it('요청을 시작하면 CLASSIFYING 이고 응답이 오면 SUGGESTED 다', () => {
    expect(classifying).toMatchObject({ status: 'CLASSIFYING', title: '인스타 광고', requestId: 1 })
    expect(resolveClassification(classifying, 1, ai)).toMatchObject({
      status: 'SUGGESTED',
      suggestion: ai,
      source: 'AI',
    })
  })

  it('다른 requestId 의 응답은 버린다', () => {
    const second = beginClassification(classifying, '인스타 광고 강화', 2)
    expect(resolveClassification(second, 1, ai)).toBe(second)
    expect(resolveClassification(second, 2, ai).status).toBe('SUGGESTED')
  })

  it('AI 실패(null)는 UNAVAILABLE 이고 로컬 규칙 초안을 갖는다', () => {
    const s = resolveClassification(classifying, 1, null)
    expect(s.status).toBe('UNAVAILABLE')
    expect(s.source).toBe('LOCAL')
    expect(s.suggestion?.category).toBe('MARKETING')
  })

  it('제목이 바뀌면 STALE 이 되고, 그 뒤 도착한 옛 응답은 버린다', () => {
    const suggested = resolveClassification(classifying, 1, ai)
    const stale = invalidateClassification(suggested, '인스타 광고 강화')
    expect(stale).toMatchObject({ status: 'STALE', title: '인스타 광고 강화', suggestion: ai })
    expect(resolveClassification(stale, 1, { ...ai, category: 'STAFF' })).toBe(stale)
  })

  it('진행 중에 제목이 바뀌어도 옛 요청의 응답은 버린다', () => {
    const stale = invalidateClassification(classifying, '다른 이름')
    expect(stale.status).toBe('STALE')
    expect(resolveClassification(stale, 1, ai)).toBe(stale)
  })

  it('같은 제목이면 아무것도 바뀌지 않고, IDLE 은 무효화할 것이 없다', () => {
    const suggested = resolveClassification(classifying, 1, ai)
    expect(invalidateClassification(suggested, '인스타 광고')).toBe(suggested)
    expect(invalidateClassification(IDLE_CLASSIFICATION, 'x')).toBe(IDLE_CLASSIFICATION)
  })
})
