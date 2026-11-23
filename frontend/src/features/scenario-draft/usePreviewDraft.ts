import { useCallback, useEffect, useState } from 'react'
import { useStore } from 'zustand'
import { createScenarioDraftStore } from './scenarioDraftStore'
import { reconcileCards, type CardDraft, type LegacyCardFields } from './cardDraft'
import { DEFAULT_OPERATING_POLICY, type OperatingPolicyDraft } from './operatingPolicy'
import type { Layout } from './layoutHistory'
import type { PreviewPlacement } from './previewPlacement'

/** Offline prototype input. Never a persisted scenario or a SIM/RES request. */
export interface PreviewDraftInput extends LegacyCardFields {
  /**
   * presetId · 정수 원 · 결제 조건 기준의 카드 초안 (FE-012). 이름·만원 필드와 `reconcileCards` 로
   * 항상 맞춰진다. 화면은 아직 이름·만원 필드를 쓰고, ⑤ 에서 화면별로 옮긴다.
   */
  cards: Record<string, CardDraft>
  spans: Layout['span'] | null
  /**
   * 운영 유형과 확인한 비율 (FE-013). 초안의 정본은 `KEEP_RESERVE`/`MAX_REVENUE` 코드이고
   * 한글 라벨은 화면이 표시할 때만 파생한다 (`operatingPolicy.ts`).
   */
  policy: OperatingPolicyDraft
  placement: (PreviewPlacement & { basis: string }) | null
}
export const createPreviewInput = (amounts: Record<string, number>): PreviewDraftInput => ({
  picked: null,
  amounts: structuredClone(amounts),
  pickState: { mine: [], chainEdit: {} },
  cards: {},
  spans: null,
  plans: null,
  autos: null,
  policy: { ...DEFAULT_OPERATING_POLICY },
  placement: null,
})

export function usePreviewDraft(amounts: Record<string, number>) {
  const [store] = useState(() =>
    createScenarioDraftStore(
      { userId: 'preview', businessId: 'preview', storeId: 'preview' },
      { name: '내 계획', input: createPreviewInput(amounts) },
    ),
  )
  const draft = useStore(store, (state) => state.draft)
  const update = useCallback(
    (patch: Partial<PreviewDraftInput>) => {
      store.getState().edit(reconcileCards(store.getState().draft.input, patch))
    },
    [store],
  )
  useEffect(() => {
    if (!draft.revision) return
    const warn = (event: BeforeUnloadEvent) => {
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [draft.revision])
  useEffect(() => () => store.getState().cancelLoad(), [store])
  return { draft, update, rename: store.getState().rename, reset: store.getState().reset }
}
