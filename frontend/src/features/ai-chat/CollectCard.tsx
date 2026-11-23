import type { CSSProperties } from 'react'
import { manwon } from '@/features/twin/model'
import type { ChatAnswer } from './api'
import { useReducedMotion } from './chartKit'
import './chatVisuals.css'

export type Collect = NonNullable<ChatAnswer['collect']>
type SlotKey = 'WHAT' | 'AMOUNT' | 'START_MONTH' | 'DURATION'
type SlotState = 'filled' | 'asking' | 'engine' | 'optional' | 'empty'
interface Slot {
  key: SlotKey
  label: string
  state: SlotState
  value: string
}

const TOOL_LABEL: Record<Collect['tool'], string> = {
  WHAT_IF_SIMULATE: '가정 계산',
  WHAT_IF_BEST_START: '가장 좋은 시작 달 찾기',
  WHAT_IF_LIMIT: '한도 찾기',
}

function monthWords(month: string) {
  return `${month.slice(0, 4)}년 ${Number(month.slice(5, 7))}월`
}

/**
 * 모은 조건 네 칸. 값은 서버가 실은 것(사장님이 말한 값)만 적는다 — 화면이 짐작해 채우지 않는다.
 * 한도 찾기의 금액·시작 달 찾기의 시작 달은 엔진이 찾는 값이라 묻지 않는다.
 */
function collectSlots(collect: Collect): Slot[] {
  const missing = new Set(collect.missing ?? [])
  const pick = (key: SlotKey, filled: string | null): Pick<Slot, 'state' | 'value'> =>
    missing.has(key as Collect['missing'][number])
      ? { state: 'asking', value: '물어보는 중' }
      : filled != null
        ? { state: 'filled', value: filled }
        : { state: 'empty', value: '—' }
  return [
    { key: 'WHAT', label: '무엇', ...pick('WHAT', collect.title ?? null) },
    {
      key: 'AMOUNT',
      label: '금액',
      ...(collect.tool === 'WHAT_IF_LIMIT'
        ? { state: 'engine' as const, value: '엔진이 찾아요' }
        : pick('AMOUNT', collect.amount != null ? manwon(collect.amount) : null)),
    },
    {
      key: 'START_MONTH',
      label: '시작 달',
      ...(collect.tool === 'WHAT_IF_BEST_START'
        ? { state: 'engine' as const, value: '엔진이 비교해요' }
        : // 한도 찾기는 시작 달을 말하지 않으면 계산 기간 첫 달부터 본다(서버 가정 — 값은 싣지 않는다).
          collect.tool === 'WHAT_IF_LIMIT' && !collect.startMonth && !missing.has('START_MONTH')
          ? { state: 'optional' as const, value: '첫 달부터(선택)' }
          : pick('START_MONTH', collect.startMonth ? monthWords(collect.startMonth) : null)),
    },
    {
      key: 'DURATION',
      label: '기간',
      ...(collect.durationMonths != null
        ? { state: 'filled' as const, value: `${collect.durationMonths}개월` }
        : { state: 'optional' as const, value: '끝까지(선택)' }),
    },
  ]
}

const cellBase: CSSProperties = {
  display: 'flex',
  flexDirection: 'column',
  gap: 4,
  minWidth: 0,
  padding: '10px 12px',
  background: 'var(--white)',
}
const slotGrid: CSSProperties = {
  display: 'grid',
  gridTemplateColumns: 'repeat(4, minmax(0, 1fr))',
  gap: 1,
  background: 'var(--line)',
  border: '1px solid var(--line)',
}

/**
 * 대화형 에이전트의 "모은 조건" 카드 (Spec 2026-09-27-chat-agent-and-area-insights 화면 3).
 * 가정 계산 바구니에 계획이 둘 이상이면 계획마다 한 줄로 적는다 (Spec 2026-09-27-chat-plan-basket 화면 1).
 * 하나거나 `items` 가 없는 옛 응답이면 지금 카드 그대로다.
 */
export function CollectCard({ collect, previous }: { collect: Collect; previous?: Collect | null }) {
  const reduced = useReducedMotion()
  const items = collect.items ?? []
  const basket = items.length >= 2
  const slots = collectSlots(collect)
  const before = previous ? collectSlots(previous) : []
  const firstMissing = (collect.missing ?? [])[0] ?? null
  const done = basket
    ? items.every((item) => (item.missing ?? []).length === 0)
    : (collect.missing ?? []).length === 0
  return (
    <section
      aria-label="모은 조건"
      data-testid="collect-card"
      style={{
        display: 'flex',
        flexDirection: 'column',
        gap: 8,
        padding: 12,
        background: 'var(--white)',
        border: '1px solid var(--line)',
        boxShadow: '0 1px 0 rgba(23,21,20,.04)',
      }}
    >
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
        <span style={{ display: 'inline-flex', alignItems: 'center', gap: 8 }}>
          <span style={{ font: 'var(--fw-bold) 14px/1.3 var(--font-ui)', color: 'var(--text-title)' }}>
            모은 조건
          </span>
          <span
            style={{
              padding: '2px 8px',
              background: 'var(--ink-900)',
              color: 'var(--white)',
              font: 'var(--fw-bold) 11px/1.5 var(--font-ui)',
            }}
          >
            {TOOL_LABEL[collect.tool] ?? '가정 계산'}
          </span>
        </span>
        <span
          style={{
            font: 'var(--fw-bold) 12px/1.4 var(--font-ui)',
            color: done ? 'var(--success-text)' : 'var(--text-muted)',
          }}
        >
          {basket
            ? done
              ? `계획 ${items.length}개 조건이 다 모였어요 · 저장하지 않고 계산했어요`
              : `계획 ${items.length}개를 모으는 중이에요`
            : done
              ? '조건이 다 모였어요 · 저장하지 않고 계산했어요'
              : '조건을 모으는 중이에요'}
        </span>
      </div>
      {basket ? (
        <PlanRows collect={collect} previous={previous} reduced={reduced} />
      ) : (
        <div role="list" style={slotGrid}>
          {slots.map((slot) => {
            const first = slot.state === 'asking' && slot.key === firstMissing
            const fresh =
              slot.state === 'filled' && before.find((b) => b.key === slot.key)?.state !== 'filled'
            return <SlotCell key={slot.key} slot={slot} first={first} animate={fresh && !reduced} reduced={reduced} />
          })}
        </div>
      )}
    </section>
  )
}

/**
 * 바구니의 계획마다 한 줄. 빠진 게 있는 첫 계획(서버가 지금 묻는 계획)을 강조한다.
 * 앞 턴보다 새로 들어온 계획·새로 채워진 칸만 움직인다.
 */
function PlanRows({ collect, previous, reduced }: { collect: Collect; previous?: Collect | null; reduced: boolean }) {
  const items = collect.items ?? []
  const beforeItems = previous ? (previous.items?.length ? previous.items : [previous]) : []
  const focus = items.findIndex((item) => (item.missing ?? []).length > 0)
  return (
    <div role="list" aria-label={`계획 ${items.length}개`} style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
      {items.map((item, index) => {
        const slots = collectSlots({ ...collect, ...item })
        const prior = beforeItems[index]
        const before = prior ? collectSlots({ ...(previous as Collect), ...prior }) : []
        const focused = index === focus
        const firstMissing = focused ? (item.missing ?? [])[0] ?? null : null
        const complete = (item.missing ?? []).length === 0
        const added = !prior && !reduced
        return (
          <div
            key={index}
            role="listitem"
            data-plan={index + 1}
            data-focus={focused ? 'true' : undefined}
            aria-current={focused ? 'step' : undefined}
            aria-label={`계획 ${index + 1}${item.title ? ` 「${item.title}」` : ''}`}
            className={added ? 'lfc-rise' : undefined}
            style={{
              display: 'flex',
              flexDirection: 'column',
              gap: 6,
              padding: '8px 10px 10px',
              background: focused ? 'var(--brand-bg)' : 'var(--white)',
              boxShadow: focused ? 'inset 0 0 0 2px var(--brand)' : 'inset 0 0 0 1px var(--line)',
              ...(added ? { animationDelay: `${index * 80}ms` } : {}),
            }}
          >
            <span
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 8,
                font: 'var(--fw-bold) 12px/1.4 var(--font-ui)',
              }}
            >
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6, color: 'var(--text-title)' }}>
                <span
                  aria-hidden="true"
                  style={{
                    width: 18,
                    height: 18,
                    display: 'inline-flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    background: focused ? 'var(--brand)' : 'var(--ink-900)',
                    color: 'var(--white)',
                    font: '800 11px/1 var(--font-ui)',
                  }}
                >
                  {index + 1}
                </span>
                계획 {index + 1}
              </span>
              <span
                style={{
                  color: complete ? 'var(--success-text)' : focused ? 'var(--brand-deep)' : 'var(--text-muted)',
                }}
              >
                {complete ? '✓ 다 모였어요' : focused ? '지금 물어보는 중' : '다음에 물어봐요'}
              </span>
            </span>
            <div role="list" style={slotGrid}>
              {slots.map((slot) => {
                const first = slot.state === 'asking' && slot.key === firstMissing
                const was = before.find((b) => b.key === slot.key)
                const fresh = slot.state === 'filled' && (was?.state !== 'filled' || was.value !== slot.value)
                return (
                  <SlotCell
                    key={slot.key}
                    slot={slot}
                    first={first}
                    animate={fresh && !reduced}
                    reduced={reduced}
                    compact
                  />
                )
              })}
            </div>
          </div>
        )
      })}
    </div>
  )
}

/** 한 칸. `compact` 는 바구니의 계획 줄 — 좁은 챗봇 패널에 네 칸이 들어가게 줄인다. */
function SlotCell({
  slot,
  first,
  animate,
  reduced,
  compact = false,
}: {
  slot: Slot
  first: boolean
  animate: boolean
  reduced: boolean
  compact?: boolean
}) {
  return (
    <div
      role="listitem"
      data-slot={slot.key}
      data-state={slot.state}
      data-first={first ? 'true' : undefined}
      aria-current={first ? 'step' : undefined}
      className={animate ? 'lfc-slot-in' : undefined}
      style={{
        ...cellBase,
        ...(compact ? { gap: 3, padding: '7px 8px' } : {}),
        boxShadow: first ? 'inset 0 0 0 2px var(--brand)' : undefined,
        background: first ? 'var(--brand-bg)' : 'var(--white)',
      }}
    >
      <span
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: compact ? 4 : 6,
          font: `var(--fw-bold) ${compact ? '10.5px' : '11px'}/1.3 var(--font-ui)`,
          color: 'var(--text-muted)',
          whiteSpace: compact ? 'nowrap' : undefined,
        }}
      >
        <span
          aria-hidden="true"
          className={animate ? 'lfc-check' : slot.state === 'asking' && first && !reduced ? 'lfc-pulse' : undefined}
          style={{
            width: compact ? 14 : 16,
            height: compact ? 14 : 16,
            flexShrink: compact ? 0 : undefined,
            borderRadius: compact ? 7 : 8,
            display: 'inline-flex',
            alignItems: 'center',
            justifyContent: 'center',
            font: `800 ${compact ? '9px' : '10px'}/1 var(--font-ui)`,
            background:
              slot.state === 'filled'
                ? 'var(--success-text)'
                : slot.state === 'asking'
                  ? first
                    ? 'var(--brand)'
                    : 'var(--ink-200)'
                  : slot.state === 'engine'
                    ? 'var(--info-text)'
                    : 'var(--ink-200)',
            color: 'var(--white)',
          }}
        >
          {slot.state === 'filled' ? '✓' : slot.state === 'engine' ? '⚙' : slot.state === 'asking' ? '?' : ''}
        </span>
        {slot.label}
      </span>
      <span
        style={{
          font: `${slot.state === 'filled' ? 800 : 600} ${compact ? '13px/1.3' : '15px/1.35'} var(--font-ui)`,
          color:
            slot.state === 'filled'
              ? 'var(--text-title)'
              : first
                ? 'var(--brand-deep)'
                : slot.state === 'engine'
                  ? 'var(--info-text)'
                  : 'var(--text-muted)',
          overflowWrap: 'anywhere',
          wordBreak: compact ? 'keep-all' : undefined,
          fontVariantNumeric: 'tabular-nums',
        }}
      >
        {slot.value}
      </span>
    </div>
  )
}
