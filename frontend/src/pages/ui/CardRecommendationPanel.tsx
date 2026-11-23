import { useState } from 'react'
import { SOURCE_LABELS, useRecommendation } from '@/features/card-library'
import type { ClassifierContext } from '@/features/card-library'
import type { CardRecommender } from '@/features/card-library'
import type { EffectSuggestion } from '@/features/card-library'
import { confirmRecommendationDraft, suggestionUnit } from '@/features/card-library'
import type { ConfirmedRecommendationDraft, RecommendationFormInput } from '@/features/card-library'
import styles from './CardRecommendationPanel.module.css'

interface Props {
  context?: ClassifierContext | null
  presetId?: string | null
  title: string
  directEffects: Parameters<CardRecommender>[0]['directEffects']
  recommender?: CardRecommender
  onConfirm: (draft: ConfirmedRecommendationDraft) => void
}

const typeLabels: Record<EffectSuggestion['effectType'], string> = {
  ONE_TIME_EXPENSE: '일회 지출', RECURRING_EXPENSE: '반복 지출', ONE_TIME_INCOME: '일회 수입',
  RECURRING_INCOME: '반복 수입', REVENUE_RATE_CHANGE: '매출 비율 변화',
  EXPENSE_RATE_CHANGE: '비용 비율 변화', SETTLEMENT_DELAY: '정산 지연',
}
const field = { display: 'flex', flexDirection: 'column', gap: 6 } as const

/** 문맥이 바뀌면 인스턴스를 교체해 이전 매장·카드의 응답과 미확정 폼을 폐기한다. */
export function CardRecommendationPanel(props: Props) {
  const key = JSON.stringify([props.context, props.presetId, props.title, props.directEffects])
  return <RecommendationContent key={key} {...props} />
}

function RecommendationContent({ context, presetId, title, directEffects, recommender, onConfirm }: Props) {
  /* 요청 구동은 features/card-library 의 훅이 한다 — 나비효과 모달과 같은 절차를 쓴다. */
  const { state, request: ask, unavailable: noSource } = useRecommendation({
    context, recommender, presetId, title, directEffects,
  })
  const [selected, setSelected] = useState<EffectSuggestion | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)
  const [form, setForm] = useState<RecommendationFormInput>({
    value: '', direction: 'INCREASE', rateBasis: '', startOffsetMonths: '', durationMonths: '', confirmed: false,
  })
  const request = async () => {
    setSelected(null)
    setSaved(false)
    setError(null)
    await ask()
  }
  const choose = (suggestion: EffectSuggestion) => {
    setSelected(suggestion)
    setSaved(false)
    setError(null)
    setForm({ value: '', direction: suggestion.direction, rateBasis: suggestion.rateBasis ?? '',
      startOffsetMonths: '', durationMonths: '', confirmed: false })
  }
  const edit = (patch: Partial<RecommendationFormInput>) => {
    setForm(s => ({ ...s, ...patch, confirmed: false }))
    setError(null)
  }
  const unavailable = noSource || state.status === 'UNAVAILABLE_BASIS'
  const unit = selected ? suggestionUnit(selected.effectType) : 'KRW'
  return <section className={styles.panel} aria-label={`${title} 나비효과 추천`}>
    <h3>어떤 변화가 생길 수 있을까요?</h3>
    <p>추천은 가설이에요. 효과의 값과 기간은 직접 입력하고 확인해 주세요.</p>
    {unavailable && <p role="status">매장 기준 정보를 확인할 수 없어요. 매장 연결을 확인해 주세요. 카드 금액은 계속 직접 입력할 수 있어요.</p>}
    {state.status === 'UNAVAILABLE_AI' && <p role="status">지금은 추천을 만들지 못했어요. 잠시 후 다시 시도하거나 직접 입력해 주세요.</p>}
    {state.status === 'REQUESTING' && <p role="status">추천을 확인하고 있어요.</p>}
    <button type="button" disabled={noSource || state.status === 'REQUESTING'} onClick={request}>추천 받기</button>
    {state.basis && <p>근거 버전 {state.basis.twinVersion} · {state.basis.dataAsOf}</p>}
    {state.status === 'AVAILABLE' && <ul>{state.suggestions.map(suggestion => <li key={suggestion.suggestionId}>
      <h4>{suggestion.title}</h4><p>{suggestion.reason}</p>
      <ul>{suggestion.sourceRefs.map((ref, i) => <li key={i}>
        {SOURCE_LABELS[ref.type]}{ref.label ? ` · ${ref.label}` : ''}{ref.asOf ? ` · ${ref.asOf}` : ''}
      </li>)}</ul>
      {suggestion.limitations.map((text, i) => <p key={i}>{text}</p>)}
      <button type="button" onClick={() => choose(suggestion)}>{suggestion.title} 효과 입력</button>
    </li>)}</ul>}
    {state.limitations.map((text, i) => <p key={i}>{text}</p>)}
    {selected && <form aria-label="추천 효과 입력" onSubmit={event => {
      event.preventDefault()
      const result = confirmRecommendationDraft(selected, form)
      if (result.error) { setError(result.error); return }
      if (result.draft) { onConfirm(result.draft); setSelected(null); setSaved(true) }
    }} style={{ display: 'grid', gap: 12, maxWidth: 440, marginTop: 20 }}>
      <strong>{typeLabels[selected.effectType]}</strong>
      <label style={field}>방향<select value={form.direction} onChange={e => edit({ direction: e.target.value as RecommendationFormInput['direction'] })}>
        <option value="INCREASE">증가</option><option value="DECREASE">감소</option>
      </select></label>
      <label style={field}>{unit === 'RATE' ? '변화율 (%)' : unit === 'DAY' ? '지연 일수' : '금액 (원)'}
        <input inputMode="decimal" value={form.value} onChange={e => edit({ value: e.target.value })} />
      </label>
      {unit === 'RATE' && <label style={field}>비율 기준<select value={form.rateBasis} onChange={e => edit({ rateBasis: e.target.value })}>
        <option value="">기준 선택</option>
        {selected.effectType !== 'EXPENSE_RATE_CHANGE' && <option value="BASELINE_REVENUE">기준 매출</option>}
        <option value="BASELINE_OPERATING_EXPENSE">기준 운영비</option>
        {form.rateBasis === 'BASELINE_COST_ITEM' && <option value="BASELINE_COST_ITEM" disabled>개별 비용 항목 (대상 선택 필요)</option>}
      </select></label>}
      <label style={field}>실행 후 시작 (개월)<input inputMode="numeric" value={form.startOffsetMonths} onChange={e => edit({ startOffsetMonths: e.target.value })} /></label>
      <label style={field}>적용 기간 (개월)<input inputMode="numeric" value={form.durationMonths} onChange={e => edit({ durationMonths: e.target.value })} /></label>
      <label><input type="checkbox" checked={form.confirmed} onChange={e => setForm(s => ({ ...s, confirmed: e.target.checked }))} />값·방향·기준·기간을 확인했어요</label>
      {error && <p role="alert">{error}</p>}
      <button type="submit">초안에 반영</button>
      <button type="button" onClick={() => setSelected(null)}>취소</button>
      <p>이 화면에서는 초안만 보관해요. 서버 저장과 시뮬레이션 적용은 별도예요.</p>
    </form>}
    {saved && <p role="status">확인한 효과를 초안에 반영했어요.</p>}
  </section>
}
