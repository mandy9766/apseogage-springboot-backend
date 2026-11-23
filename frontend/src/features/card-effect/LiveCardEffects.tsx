import { useEffect, useState, type CSSProperties } from 'react'
import type { EditorCard, EditorEffect } from '@/features/scenario-draft/scenarioEditorApi'
import { PrototypeDialog, PrototypeDialogTitle } from '@/shared/ui/PrototypeDialog'
import { useRecommendation } from '@/features/card-library/useRecommendation'
import { suggestionTone } from '@/features/card-library/recommendation'
import './liveCardEffects.css'
import { basisAmount, rippleAmount, type RippleBasis } from './rippleBasis'
import { editableEffect } from './storedEffects'

type Side = 'up' | 'down'
interface SideInput {
  /** `''` 은 미입력이며 0 과 다르다 (FR-SCN-014). */
  pct: string
  /** 카드 첫 실행 후 몇 달 뒤부터 (`startOffsetMonths`). 카드를 옮기면 효과가 따라온다 (OQ-062). */
  offset: number
  /** 몇 달 동안 (`durationMonths`). */
  months: number
}

/* 매출이 오르는 칸과 지출이 늘어나는 칸. 분모가 서로 다르다 (BR-034). */
const SIDES = {
  up: {
    effectType: 'REVENUE_RATE_CHANGE',
    rateBasis: 'BASELINE_REVENUE',
    changeCause: 'USER_ESTIMATE',
    noun: '매출',
    heading: '매출이 늘어요',
    unit: '기본 예상 매출의 몇 %만큼',
    sign: '+',
    color: 'var(--money-in)',
    bg: '#EDF7F2',
    edge: 'rgba(26,107,71,.18)',
  },
  down: {
    effectType: 'EXPENSE_RATE_CHANGE',
    rateBasis: 'BASELINE_OPERATING_EXPENSE',
    changeCause: 'COST_CHANGE',
    noun: '지출',
    heading: '지출이 늘어요',
    unit: '기본 예상 대상 운영비의 몇 %만큼',
    sign: '−',
    color: '#D92D20',
    bg: '#FDF0EE',
    edge: 'rgba(217,45,32,.18)',
  },
} as const
const SIDE_KEYS: Side[] = ['up', 'down']
const MAX_PCT = 60
const note: CSSProperties = {
  font: 'var(--fw-regular) 12px/1.5 var(--font-ui)',
  color: 'var(--text-muted)',
}
const monthLabel = (month: string) => Number(month.slice(5, 7)) + '월'
const Wing = ({ size, color }: { size: number; color: string }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" style={{ flex: '0 0 auto' }}>
    <g fill="none" stroke={color} strokeWidth="1.7" strokeLinejoin="round" strokeLinecap="round">
      <path d="M12 8v9" />
      <path d="M12 9C9.6 4.6 4 3.6 3.2 7.4c-.8 3.8 3.4 5 4.4 5.6-2 .3-4 1.6-3.4 3.6.7 2.2 5.8 1.6 7.8-3.6" />
      <path d="M12 9c2.4-4.4 8-5.4 8.8-1.6.8 3.8-3.4 5-4.4 5.6 2 .3 4 1.6 3.4 3.6-.7 2.2-5.8 1.6-7.8-3.6" />
    </g>
  </svg>
)

/**
 * CARD-10 응답을 기다리는 동안 추천 칩이 올 자리. 누를 수 없고 읽지 않는다 — 상태는 옆의
 * `role="status"` 문장이 알린다. 두 나비효과 모달이 같이 쓴다.
 */
export const RecommendationPlaceholder = () => (
  <ul
    aria-hidden="true"
    style={{ display: 'flex', flexWrap: 'wrap', gap: 6, margin: 0, padding: 0, listStyle: 'none' }}
  >
    {[132, 96].map((width) => (
      <li
        key={width}
        className="recommendation-placeholder"
        style={{ width, height: 30, borderRadius: 10, background: '#F4F5F7' }}
      />
    ))}
  </ul>
)

/** 칸에 올릴 저장 효과. 같은 칸 효과가 여럿이면 첫 번째만 — 합치지 않는다 (BR-042). */
const sideIndex = (effects: EditorEffect[], side: Side) =>
  effects.findIndex(
    (effect) =>
      editableEffect(effect) &&
      effect.effectType === SIDES[side].effectType &&
      effect.direction === 'INCREASE' &&
      effect.valueUnit === 'RATE' &&
      effect.rateBasis === SIDES[side].rateBasis,
  )

/** Saved-card variant of the prototype ripple dialog. All writes use the caller's CARD-03/ETag. */
export function LiveCardEffects({
  card,
  months,
  scope,
  twinVersion,
  basis,
  busy,
  onSave,
  onClose,
  onReload,
}: {
  card: EditorCard
  months: string[]
  scope: { businessId: string; storeId: string }
  twinVersion: number
  /** 1년 합계 어림값의 분모. 모르면 `null` 이고 금액 대신 `—` 를 보여준다. */
  basis?: RippleBasis | null
  busy: boolean
  onSave: (effects: EditorEffect[]) => Promise<boolean>
  onClose: () => void
  onReload?: () => void
}) {
  const starts = card.executionMonths.map((month) => months.indexOf(month))
  const first = starts.length && starts.every((start) => start >= 0) ? Math.min(...starts) : -1
  const index = { up: sideIndex(card.effects, 'up'), down: sideIndex(card.effects, 'down') }
  const [inputs, setInputs] = useState<Record<Side, SideInput>>(() => {
    const read = (side: Side): SideInput => {
      const saved = card.effects[index[side]]
      /* 저장값을 자르지 않는다 — 1년 밖 부분은 계산에서만 빠진다 (BR-047). */
      return {
        pct: saved?.value == null ? '' : String(Number((saved.value * 100).toFixed(4))),
        offset: typeof saved?.startOffsetMonths === 'number' ? saved.startOffsetMonths : 0,
        months:
          typeof saved?.durationMonths === 'number'
            ? saved.durationMonths
            : Math.max(1, months.length - Math.max(first, 0)),
      }
    }
    return { up: read('up'), down: read('down') }
  })
  const [error, setError] = useState<string | null>(null)
  const edit = (side: Side, patch: Partial<SideInput>) => {
    setInputs((current) => ({ ...current, [side]: { ...current[side], ...patch } }))
    setError(null)
  }

  const advice = useRecommendation({
    context: { ...scope, twinVersion },
    presetId: card.presetId,
    title: card.title,
    directEffects: card.effects
      .filter((effect) => effect.effectRole === 'DIRECT' && effect.enabled)
      .map((effect) => ({
        effectType: effect.effectType,
        direction: effect.direction,
        rateBasis: typeof effect.rateBasis === 'string' ? effect.rateBasis : null,
      })),
  })
  const { request, unavailable } = advice
  useEffect(() => {
    /* 카드를 열면 한 번 묻는다. key={cardId} 로 카드마다 새로 마운트된다. */
    if (!unavailable) void request()
  }, [request, unavailable])

  const blocked = first < 0
  const last = months.length - 1
  /** 지금 배치에서 효과가 걸리는 칸. `to` 가 `last` 를 넘으면 그 뒤는 계산하지 않는다. */
  const spanOf = (input: SideInput) => ({
    from: first + input.offset,
    to: first + input.offset + input.months - 1,
  })
  const empty = SIDE_KEYS.every((side) => inputs[side].pct === '')
  const kept = card.effects.filter(
    (effect, i) => effect.effectRole === 'BUTTERFLY' && i !== index.up && i !== index.down,
  ).length
  const applied = SIDE_KEYS.some((side) => card.effects[index[side]]?.enabled)

  /** 1년 합계 어림값(원). 분모나 비율을 모르면 `null` — 0 으로 메우지 않는다. */
  const total = (side: Side) => {
    const input = inputs[side]
    const { from, to } = spanOf(input)
    // 1년 안에 걸리는 달이 없으면 계산에 들어가지 않는다 — 0원이 아니라 `—`.
    if (input.pct === '' || blocked || from > last) return null
    let sum = 0
    for (let m = from; m <= Math.min(to, last); m++) {
      const row = basis ? basis.months.findIndex((b) => b.month === months[m]) : -1
      const won = rippleAmount(
        row < 0 ? null : basisAmount(basis ?? null, row, SIDES[side].rateBasis),
        Number(input.pct),
      )
      if (won == null) return null
      sum += won
    }
    return sum
  }

  /* CARD-03 은 배열을 통째로 바꾼다. 두 칸 밖의 효과는 그대로 싣는다. */
  const payload = (apply: boolean): EditorEffect[] => {
    const out = card.effects.map((effect) => {
      const { resolvedBasis: _basis, resolvedPeriod: _period, ...original } = effect
      return original as EditorEffect
    })
    for (const side of SIDE_KEYS) {
      const i = index[side]
      const input = inputs[side]
      if (!apply || input.pct === '') {
        if (i >= 0) out[i] = { ...out[i]!, enabled: false }
        continue
      }
      const fields = {
        enabled: true,
        value: Number((Number(input.pct) / 100).toFixed(6)),
        startOffsetMonths: input.offset,
        durationMonths: input.months,
        // 누르는 순간이 사장님 확정이다 (FR-SCN-014 · BR-042).
        confirmedByUser: true,
      }
      if (i >= 0) out[i] = { ...out[i]!, ...fields }
      else
        out.push({
          effectRole: 'BUTTERFLY',
          effectType: SIDES[side].effectType,
          inputMode: 'DIRECT',
          valueUnit: 'RATE',
          direction: 'INCREASE',
          rateBasis: SIDES[side].rateBasis,
          periodAnchor: 'FIRST_EXECUTION',
          source: 'USER_INPUT',
          scope: { type: 'STORE', referenceKey: null },
          valueOperation: 'DELTA',
          recurrence: 'NONE',
          changeCause: SIDES[side].changeCause,
          ...fields,
        })
    }
    return out
  }
  const close = () => {
    if (!busy) onClose()
  }
  const save = async (apply: boolean) => {
    if (!apply && index.up < 0 && index.down < 0) return onClose()
    try {
      if (await onSave(payload(apply))) onClose()
      else
        setError('저장하지 못했어요. 입력은 유지했어요. 최신 초안을 확인한 뒤 다시 시도해 주세요.')
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '입력을 확인해 주세요.')
    }
  }

  const renderSide = (side: Side) => {
    const s = SIDES[side]
    const input = inputs[side]
    const off = busy || blocked
    const sum = total(side)
    const pct = input.pct === '' ? null : Number(input.pct)
    const bump = (label: string, disabled: boolean, next: () => number) => (
      <button
        type="button"
        disabled={off || disabled}
        aria-label={s.noun + ' 효과 비율 ' + (label === '+' ? '늘리기' : '줄이기')}
        onClick={() => edit(side, { pct: String(next()) })}
        style={{
          all: 'unset',
          cursor: off || disabled ? 'default' : 'pointer',
          flex: '0 0 auto',
          width: 32,
          height: 32,
          borderRadius: 999,
          display: 'inline-flex',
          alignItems: 'center',
          justifyContent: 'center',
          background: disabled ? '#F4F5F7' : 'var(--white)',
          border: '1px solid ' + (disabled ? 'transparent' : s.edge),
          font: 'var(--fw-bold) 16px/1 var(--font-ui)',
          color: disabled ? 'var(--ink-300)' : 'var(--text-title)',
        }}
      >
        {label}
      </button>
    )
    const { from, to } = spanOf(input)
    /* 저장값이 선택지 범위를 넘으면 그 값을 선택지에 더해 그대로 보인다 — 값을 바꾸지 않는다. */
    const choices = (lo: number, hi: number, value: number) =>
      Array.from({ length: hi - lo + 1 }, (_, k) => lo + k).concat(value > hi ? [value] : [])
    const periodPick = (
      label: string,
      value: number,
      options: number[],
      text: (n: number) => string,
      onPick: (n: number) => void,
    ) => (
      <select
        aria-label={s.noun + ' 효과 ' + label}
        value={value}
        disabled={off}
        onChange={(event) => onPick(Number(event.target.value))}
        style={{
          flex: 1,
          minWidth: 0,
          appearance: 'none',
          textAlign: 'center',
          padding: '10px 8px',
          borderRadius: 10,
          border: '1px solid ' + s.edge,
          boxSizing: 'border-box',
          background: 'var(--white)',
          color: 'var(--text-title)',
          font: 'var(--fw-bold) 13px/1 var(--font-ui)',
        }}
      >
        {options.map((n) => (
          <option key={n} value={n}>
            {text(n)}
          </option>
        ))}
      </select>
    )
    return (
      <div
        key={side}
        style={{
          flex: 1,
          minWidth: 0,
          display: 'flex',
          flexDirection: 'column',
          gap: 16,
          padding: 20,
          borderRadius: 18,
          boxSizing: 'border-box',
          background: s.bg,
        }}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
            <span
              aria-hidden="true"
              style={{ width: 7, height: 7, borderRadius: 999, background: s.color }}
            />
            <span style={{ font: 'var(--fw-bold) 12px/1 var(--font-ui)', color: s.color }}>
              {s.heading}
            </span>
          </span>
          <span
            aria-label={s.noun + ' 1년 합계'}
            style={{
              font: '700 30px/1.05 var(--font-num)',
              fontVariantNumeric: 'tabular-nums',
              letterSpacing: '-.02em',
              color: s.color,
            }}
          >
            {sum == null
              ? '—'
              : (side === 'up' ? '+' : '-') +
                Math.round(sum / 10_000).toLocaleString('ko-KR') +
                '만원'}
          </span>
          {!blocked && (
            <span style={{ ...note, fontSize: 11 }}>
              1년 합계 · 지금 배치 기준
            </span>
          )}
        </div>
        <div
          style={{
            display: 'flex',
            flexDirection: 'column',
            gap: 12,
            paddingTop: 16,
            borderTop: '1px solid ' + s.edge,
          }}
        >
          <span style={{ ...note, fontSize: 11 }}>{s.unit}</span>
          <span
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 8,
              padding: 4,
              borderRadius: 12,
              background: 'var(--white)',
              border: '1px solid ' + s.edge,
            }}
          >
            {bump('−', pct == null || pct <= 0, () => Math.max(0, pct! - 1))}
            <span
              style={{
                flex: 1,
                minWidth: 0,
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                font: 'var(--fw-bold) 18px/1 var(--font-num)',
                fontVariantNumeric: 'tabular-nums',
                color: s.color,
              }}
            >
              <span aria-hidden="true">{s.sign}</span>
              <input
                type="text"
                inputMode="numeric"
                disabled={off}
                value={input.pct}
                placeholder="—"
                aria-label={s.noun + ' 효과 비율 (%)'}
                onChange={(event) => {
                  const text = event.target.value.trim()
                  if (text === '') edit(side, { pct: '' })
                  else if (/^\d{1,2}$/.test(text))
                    edit(side, { pct: String(Math.min(MAX_PCT, Number(text))) })
                }}
                style={{
                  width: 44,
                  minWidth: 0,
                  textAlign: 'center',
                  padding: 0,
                  border: 'none',
                  outline: 'none',
                  background: 'transparent',
                  font: 'inherit',
                  color: 'inherit',
                }}
              />
              <span aria-hidden="true">%</span>
            </span>
            {bump('+', pct != null && pct >= MAX_PCT, () =>
              pct == null ? 1 : Math.min(MAX_PCT, pct + 1),
            )}
          </span>
          <span style={{ display: 'flex', alignItems: 'baseline', gap: 8 }}>
            <span style={{ ...note, flex: 1, fontSize: 11 }}>효과가 이어지는 기간</span>
            {!blocked && (
              <span style={{ font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--text-body)' }}>
                {input.months}달
              </span>
            )}
          </span>
          {!blocked && (
            <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
              <span style={{ ...note, flex: '0 0 auto' }}>카드 시작 후</span>
              {periodPick(
                '시작',
                input.offset,
                choices(0, 11, input.offset),
                (n) => (n === 0 ? '시작한 달부터' : n + '달 뒤부터'),
                (n) => edit(side, { offset: n }),
              )}
              {periodPick(
                '기간',
                input.months,
                choices(1, 12, input.months),
                (n) => n + '달 동안',
                (n) => edit(side, { months: n }),
              )}
            </span>
          )}
          {!blocked && (
            <span role="note" style={{ ...note, fontSize: 11 }}>
              {from > last
                ? '지금 배치로는 1년 밖에서 시작해 이번 계산에서 빠져요'
                : to > last
                  ? '지금 배치로는 ' + monthLabel(months[from]!) + '~' + monthLabel(months[last]!) +
                    '까지 계산돼요 · 이후는 1년 밖이라 빠져요'
                  : '지금 배치로는 ' + monthLabel(months[from]!) + '~' + monthLabel(months[to]!)}
            </span>
          )}
        </div>
      </div>
    )
  }

  const status = advice.state.status
  return (
    <PrototypeDialog
      label={card.title + '을 하면 따라오는 일'}
      onClose={close}
      style={{
        position: 'fixed',
        inset: 0,
        background: 'var(--scrim)',
        zIndex: 300,
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: 24,
      }}
    >
      <div
        className="ripple-dialog live-ripple-effects"
        style={{
          width: 'min(720px, 100%)',
          maxHeight: '88vh',
          overflowY: 'auto',
          boxSizing: 'border-box',
          background: 'var(--white)',
          borderRadius: 22,
          padding: '26px 26px 22px',
          boxShadow: '0 20px 56px rgba(23,21,20,.3)',
          display: 'flex',
          flexDirection: 'column',
          gap: 20,
        }}
      >
        <div className="ripple-heading" style={{ display: 'flex', gap: 12, alignItems: 'start' }}>
          <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 7 }}>
            <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
              <Wing size={15} color="#4A3E00" />
              <span style={{ font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>
                나비효과
              </span>
              <span
                style={{
                  padding: '3px 8px',
                  borderRadius: 999,
                  background: applied ? '#FAE100' : '#F4F5F7',
                  border: '1px solid ' + (applied ? '#C9B400' : 'var(--line)'),
                  font: 'var(--fw-bold) 10px/1.3 var(--font-ui)',
                  color: applied ? 'var(--text-title)' : 'var(--text-muted)',
                }}
              >
                {applied ? '적용 중' : '적용 안 함'}
              </span>
            </span>
            <PrototypeDialogTitle style={{ margin: 0, font: '700 20px/1.35 var(--font-ui)' }}>
              {card.title}을 하면 따라오는 일
            </PrototypeDialogTitle>
            <span style={note}>따라오는 매출과 지출을 직접 정해서 시뮬레이션에 적용해보세요.</span>
          </div>
          <button className="live-ripple-close" disabled={busy} aria-label="닫기" onClick={close}>
            ×
          </button>
        </div>

        {/* 따라올 수 있는 일 — CARD-10 정성 추천. 보여주기만 하고 값·기간은 직접 정한다 (FR-SCN-014).
            출처 꼬리표는 사용자 결정으로 표시하지 않는다 (Spec 2026-09-25 §요구사항과 차이). */}
        <section style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <strong style={{ font: 'var(--fw-bold) 13px/1 var(--font-ui)', color: 'var(--text-title)' }}>
            이 카드를 하면 따라올 수 있는 일
          </strong>
          {status === 'REQUESTING' && (
            <span role="status" style={note}>
              추천을 확인하고 있어요.
            </span>
          )}
          {/* 응답까지 몇 초 걸린다. 칩이 올 자리를 먼저 보여 기다리는 중임을 알린다. */}
          {status === 'REQUESTING' && <RecommendationPlaceholder />}
          {status === 'UNAVAILABLE_AI' && (
            <span role="status" style={note}>
              지금은 추천을 만들지 못했어요. 직접 입력해도 되고,{' '}
              <button
                type="button"
                onClick={() => void request()}
                style={{ all: 'unset', cursor: 'pointer', textDecoration: 'underline' }}
              >
                다시 시도
              </button>
              해도 돼요.
            </span>
          )}
          {(unavailable || status === 'UNAVAILABLE_BASIS') && (
            <span role="status" style={note}>
              매장 기준 정보를 확인할 수 없어요. 비율은 계속 직접 입력할 수 있어요.
            </span>
          )}
          {advice.state.suggestions.length > 0 && (
            <ul style={{ display: 'flex', flexWrap: 'wrap', gap: 6, margin: 0, padding: 0, listStyle: 'none' }}>
              {advice.state.suggestions.map((suggestion) => {
                const good = suggestionTone(suggestion) === 'up'
                return (
                  <li
                    key={suggestion.suggestionId}
                    title={suggestion.reason}
                    style={{
                      display: 'inline-flex',
                      alignItems: 'center',
                      gap: 6,
                      padding: '8px 12px',
                      borderRadius: 10,
                      background: good ? '#EDF7F2' : '#FDF0EE',
                      font: 'var(--fw-regular) 12px/1.3 var(--font-ui)',
                      color: 'var(--text-body)',
                    }}
                  >
                    <span
                      aria-label={good ? '좋은 쪽' : '주의'}
                      style={{
                        font: 'var(--fw-bold) 12px/1.3 var(--font-num)',
                        color: good ? 'var(--money-in)' : '#D92D20',
                      }}
                    >
                      {good ? '+' : '−'}
                    </span>
                    {suggestion.title}
                  </li>
                )
              })}
            </ul>
          )}
        </section>

        <div className="ripple-sides" style={{ display: 'flex', gap: 12 }}>
          {SIDE_KEYS.map(renderSide)}
        </div>

        {blocked && (
          <p role="status" style={{ ...note, margin: 0 }}>
            실행 월을 먼저 정해 주세요.
          </p>
        )}
        {kept > 0 && (
          <p style={{ ...note, margin: 0 }}>다른 나비효과 {kept}개는 그대로 유지돼요.</p>
        )}
        {!blocked && empty && (
          <p style={{ ...note, margin: 0 }}>매출이나 지출 중 하나 이상 %를 넣어 주세요.</p>
        )}
        {error && (
          <div role="alert" style={{ ...note, color: '#D92D20' }}>
            {error}{' '}
            {onReload && (
              <button type="button" disabled={busy} onClick={onReload}>
                입력 버리고 최신 초안 확인
              </button>
            )}
          </div>
        )}
        <div className="live-ripple-actions" style={{ display: 'flex', gap: 10 }}>
          <button
            type="button"
            disabled={busy}
            onClick={() => void save(false)}
            style={{ border: 0, background: '#F4F5F7', color: 'var(--text-body)', cursor: 'pointer' }}
          >
            적용 안 하기
          </button>
          <button
            type="button"
            disabled={busy || blocked || empty}
            onClick={() => void save(true)}
            style={{
              border: 0,
              background: 'var(--ink-900)',
              color: 'var(--white)',
              cursor: 'pointer',
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              gap: 8,
            }}
          >
            <Wing size={16} color="#FAE100" />
            시뮬레이션에 적용하기
          </button>
        </div>
      </div>
    </PrototypeDialog>
  )
}
