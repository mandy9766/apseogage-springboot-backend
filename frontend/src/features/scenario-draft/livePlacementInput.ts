import type { Memo } from './layoutHistory'
import type { DraftScope } from './scenarioDraftStore'
import type { EditorScenario } from './scenarioEditorApi'

export type PlacementLayout = { span: Record<string, [number, number]>; locks: Record<string, boolean> }

/**
 * 판을 초안에 올릴 CARD-03 본문. 시작 월과 잠금만 보낸다 — `scheduleMode`·`allowedMonths` 를 보내지 않아
 * 후보 달이 남는다. 잠긴 카드는 후보 밖 달에 있을 수 있다 (BR-041, Spec 2026-09-25-placement-recommendation-flow F-10).
 */
export function placementChanges(draft: EditorScenario, months: string[], layout: PlacementLayout) {
  return draft.cards.filter(card => card.status !== 'INACTIVE').flatMap(card => {
    const span = layout.span[card.cardId]
    const saved = card.executionMonths[0] ? months.indexOf(card.executionMonths[0]) : -1
    const month = span ? months[span[0]] : undefined
    if (!span || !month || saved < 0 || !card.runDurationMonths ||
      span[1] - span[0] + 1 !== card.runDurationMonths) throw Error('저장된 실행 월과 기간을 확인해 주세요.')
    const locked = layout.locks[card.cardId] ?? false
    if (span[0] === saved && locked === card.locked) return []
    return [{ cardId: card.cardId, body: span[0] === saved ? { locked } : { executionMonths: [month], locked } }]
  })
}

/** Explicit search delegates unlocked cards; an ordinary save preserves their constraints. */
export function recommendationPlacementChanges(draft: EditorScenario, months: string[], layout: PlacementLayout) {
  const changes: { cardId: string; body: Record<string, unknown> }[] = placementChanges(draft, months, layout)
  for (const card of draft.cards) {
    if (card.status === 'INACTIVE' || layout.locks[card.cardId] || card.scheduleMode === 'AUTO_PLACED') continue
    const command = { cardId: card.cardId, body: {
      scheduleMode: 'AUTO_PLACED', allowedMonths: months,
      executionMonths: [months[layout.span[card.cardId]![0]]!], locked: false,
    } }
    const at = changes.findIndex(change => change.cardId === card.cardId)
    if (at < 0) changes.push(command)
    else changes[at] = command
  }
  return changes
}

/** 배치 버전 칩의 브라우저 보관 키 — 초안마다 따로 둔다 (F-11). */
export const placementVersionsKey = (scope: DraftScope, scenarioId: string) =>
  `apseogage:placement-versions:${scope.userId}:${scope.businessId}:${scope.storeId}:${scenarioId}`

/** 카드 구성 서명. 이것이 바뀌면 옛 버전의 판이 지금 카드에 맞지 않는다 — 금액·효과는 넣지 않는다. */
export const placementSignature = (cards: EditorScenario['cards']) =>
  JSON.stringify(cards.filter(card => card.status !== 'INACTIVE')
    .map(card => [card.cardId, card.runDurationMonths, [...card.allowedMonths].sort()])
    .sort((a, b) => String(a[0]).localeCompare(String(b[0]))))

type StoredVersion = { id: number; sig: string; starts: Record<string, [string, number]>; locks: Record<string, boolean> }

/**
 * 보관된 버전을 읽는다. 월은 인덱스가 아니라 `YYYY-MM` 으로 두어 기준 기간이 밀려도 뜻이 남는다.
 * 서명이 다르거나 지금 기간에 없는 달이면 지운다. 보관소를 쓸 수 없으면 `available=false` 다.
 */
export function readPlacementVersions(key: string, sig: string, months: string[]) {
  let raw: unknown
  try {
    raw = JSON.parse(localStorage.getItem(key) ?? '[]')
  } catch {
    return { memos: [] as Memo[], removed: 0, available: false }
  }
  const stored = Array.isArray(raw) ? (raw as StoredVersion[]) : []
  const memos: Memo[] = []
  for (const version of stored) {
    if (version?.sig !== sig || typeof version.starts !== 'object') continue
    const span: Record<string, [number, number]> = {}
    let fits = true
    for (const [cardId, [month, len]] of Object.entries(version.starts)) {
      const start = months.indexOf(month)
      if (start < 0 || !Number.isInteger(len) || len < 1) fits = false
      else span[cardId] = [start, start + len - 1]
    }
    if (fits) memos.push({ id: version.id, basis: sig, layout: { span, locks: version.locks ?? {} } })
  }
  return { memos, removed: stored.length - memos.length, available: true }
}

export function writePlacementVersions(key: string, sig: string, months: string[], memos: Memo[]) {
  const stored: StoredVersion[] = memos.map(memo => ({
    id: memo.id,
    sig,
    starts: Object.fromEntries(Object.entries(memo.layout.span).flatMap(([cardId, [a, b]]) =>
      months[a] ? [[cardId, [months[a]!, b - a + 1] as [string, number]]] : [])),
    locks: memo.layout.locks,
  }))
  try {
    if (stored.length) localStorage.setItem(key, JSON.stringify(stored))
    else localStorage.removeItem(key)
    return true
  } catch {
    return false
  }
}
