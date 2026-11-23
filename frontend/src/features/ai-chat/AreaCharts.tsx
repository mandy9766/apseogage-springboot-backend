import { useState, type CSSProperties, type ReactNode } from 'react'
import type { ChatAnswer } from './api'
import { changeOf, metricOf, seriesOf } from './areaChart'
import {
  axisLabel,
  chartWon,
  CHART_FONT,
  niceScale,
  NUM_FONT,
  splitLabel,
  spreadLabels,
  useReducedMotion,
} from './chartKit'
import type { WhatIfChartData } from './whatIf'
import './chatVisuals.css'

/*
 * 상권 인사이트 차트 3종 (Spec 2026-09-27-chat-agent-and-area-insights 화면 2).
 *
 * 순위·평균·중앙값·변화율·Top 5 선정은 전부 서버 Tool 이 했다. 화면은 차트 배열(series)과
 * 지표(metrics) 값을 만원으로 적고 막대 길이·좌표만 계산한다 — 새 숫자를 만들지 않는다.
 */

type Metrics = ChatAnswer['metrics']
const BRAND = '#E8442C'
const AREA = '#2354B0'
const MUTED_BAR = '#DAD5CD'
const frame: CSSProperties = {
  margin: 0,
  padding: '14px 16px 12px',
  background: 'var(--white)',
  border: '1px solid var(--line)',
  display: 'flex',
  flexDirection: 'column',
  gap: 10,
}
const title: CSSProperties = {
  font: 'var(--fw-bold) 14px/1.4 var(--font-ui)',
  color: 'var(--text-title)',
}
const small: CSSProperties = {
  font: 'var(--fw-regular) 12px/1.6 var(--font-ui)',
  color: 'var(--text-muted)',
}
const num: CSSProperties = {
  fontFamily: 'var(--font-num)',
  fontVariantNumeric: 'tabular-nums',
  whiteSpace: 'nowrap',
}

function Chip({ children, tone = 'plain' }: { children: ReactNode; tone?: 'plain' | 'brand' | 'area' }) {
  const tones = {
    plain: { background: 'var(--ivory-100)', border: 'var(--line)', color: 'var(--text-body)' },
    brand: { background: 'var(--brand-bg)', border: 'var(--brand-line)', color: 'var(--brand-deep)' },
    area: { background: 'var(--info-bg)', border: 'var(--info-line)', color: 'var(--info-text)' },
  }[tone]
  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'baseline',
        gap: 6,
        padding: '4px 10px',
        background: tones.background,
        border: `1px solid ${tones.border}`,
        color: tones.color,
        font: 'var(--fw-bold) 13px/1.4 var(--font-ui)',
      }}
    >
      {children}
    </span>
  )
}

function motion(reduced: boolean, name: string, delay: number) {
  return reduced ? {} : { className: name, style: { animationDelay: `${delay}ms` } }
}

/** 가로 막대 한 줄 — 막대 칸 폭 대비 비율로만 그린다. */
function Bar({
  ratio,
  color,
  reduced,
  delay,
  marker,
}: {
  ratio: number
  color: string
  reduced: boolean
  delay: number
  marker?: number | null
}) {
  return (
    <span style={{ position: 'relative', display: 'block', height: 14, background: '#F5F3EF' }}>
      <span
        data-bar=""
        className={reduced ? undefined : 'lfc-grow-x'}
        style={{
          position: 'absolute',
          inset: '0 auto 0 0',
          width: `${Math.max(0.5, Math.min(1, ratio) * 100)}%`,
          background: color,
          ...(reduced ? {} : { animationDelay: `${delay}ms` }),
        }}
      />
      {marker != null && (
        <span
          aria-hidden="true"
          style={{
            position: 'absolute',
            top: -3,
            bottom: -3,
            left: `${Math.min(1, marker) * 100}%`,
            // 자라나는 막대(transform 애니메이션)가 합성 레이어로 올라가 점선을 덮는다. 늘 막대 위에 둔다.
            zIndex: 1,
            borderLeft: '2px dashed #46402F',
          }}
        />
      )}
    </span>
  )
}

/** 같은 구 동네 랭킹 — 서버가 준 순서 그대로, 우리 동은 브랜드색. */
export function AreaRankingChart({ chart, metrics }: { chart: WhatIfChartData; metrics: Metrics }) {
  const reduced = useReducedMotion()
  const [all, setAll] = useState(false)
  const sales = seriesOf(chart, 'AREA_PER_STORE_SALES')
  const max = Math.max(...sales.values, 1)
  const position = metricOf(metrics, 'AREA_RANK_POSITION')
  const total = metricOf(metrics, 'AREA_RANK_TOTAL')
  const top = metricOf(metrics, 'AREA_RANK_TOP_PER_STORE')
  const ours = metricOf(metrics, 'AREA_RANK_OUR_PER_STORE')
  const average = metricOf(metrics, 'AREA_RANK_GU_AVERAGE')
  const h = chart.highlight ?? null
  // 동이 많으면 위 10개와 우리 동만 먼저 보인다. 순서·값은 바꾸지 않는다.
  const folded = !all && chart.months.length > 12
  const shown = chart.months
    .map((label, i) => ({ label, i }))
    .filter(({ i }) => !folded || i < 10 || i === h)
  return (
    <figure style={frame} data-chart="AREA_RANKING">
      <figcaption
        style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}
      >
        <span style={title}>{sales.label} (만원)</span>
        {position != null && total != null && (
          <span
            data-testid="rank-badge"
            style={{
              display: 'inline-flex',
              alignItems: 'baseline',
              gap: 6,
              padding: '5px 12px',
              background: BRAND,
              color: 'var(--white)',
              font: 'var(--fw-bold) 13px/1.3 var(--font-ui)',
            }}
          >
            {total.toLocaleString('ko-KR')}개 동 중
            <span style={{ ...num, fontSize: 18, fontWeight: 800 }}>{position.toLocaleString('ko-KR')}위</span>
          </span>
        )}
      </figcaption>
      <div role="list" aria-label="동네별 점포당 월평균 매출 순위" style={{ display: 'flex', flexDirection: 'column' }}>
        {shown.map(({ label, i }, k) => {
          const mine = i === h
          const gap = folded && mine && i >= 10
          return (
            <div
              key={`${label}-${i}`}
              role="listitem"
              data-highlight={mine ? 'true' : undefined}
              style={{
                display: 'grid',
                gridTemplateColumns: '26px minmax(78px, 118px) minmax(0, 1fr) 84px',
                alignItems: 'center',
                gap: 10,
                padding: '6px 8px',
                background: mine ? 'var(--brand-bg)' : 'transparent',
                borderTop: gap ? '1px dashed var(--line-strong)' : 'none',
                marginTop: gap ? 6 : 0,
              }}
            >
              <span
                style={{
                  ...num,
                  textAlign: 'right',
                  font: `${mine ? 800 : 600} 13px/1 var(--font-num)`,
                  color: mine ? BRAND : 'var(--ink-300)',
                }}
              >
                {i + 1}
              </span>
              <span
                style={{
                  display: 'flex',
                  flexDirection: 'column',
                  minWidth: 0,
                  font: `${mine ? 800 : 500} 14px/1.25 var(--font-ui)`,
                  color: mine ? 'var(--text-title)' : 'var(--text-body)',
                }}
              >
                <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{label}</span>
                {mine && <span style={{ font: 'var(--fw-bold) 11px/1.3 var(--font-ui)', color: BRAND }}>우리 동네</span>}
              </span>
              <Bar
                ratio={sales.values[i]! / max}
                color={mine ? BRAND : i === 0 ? '#8A857E' : MUTED_BAR}
                reduced={reduced}
                delay={k * 35}
                marker={average != null ? average / max : null}
              />
              <span
                style={{
                  ...num,
                  textAlign: 'right',
                  font: `${mine ? 800 : 600} 14px/1 var(--font-num)`,
                  color: mine ? BRAND : 'var(--text-title)',
                }}
              >
                {chartWon(sales.values[i])}
              </span>
            </div>
          )
        })}
      </div>
      {folded && (
        <button
          type="button"
          onClick={() => setAll(true)}
          style={{
            alignSelf: 'flex-start',
            cursor: 'pointer',
            border: '1px solid var(--line-strong)',
            background: 'var(--white)',
            padding: '6px 10px',
            font: 'var(--fw-bold) 12px/1.4 var(--font-ui)',
            color: 'var(--text-title)',
          }}
        >
          {chart.months.length}개 동 모두 보기
        </button>
      )}
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
        {ours != null && (
          <Chip tone="brand">
            우리 동네 <span style={num}>{chartWon(ours)}</span>
          </Chip>
        )}
        {top != null && (
          <Chip>
            1위 <span style={num}>{chartWon(top)}</span>
          </Chip>
        )}
        {average != null && (
          <Chip>
            <span aria-hidden="true" style={{ borderLeft: '1.5px dashed #46402F', height: 12, alignSelf: 'center' }} />
            구 평균 <span style={num}>{chartWon(average)}</span>
          </Chip>
        )}
      </div>
    </figure>
  )
}

const TW = 640
const TH = 250
const TML = 58
const TMR = 118
const TMT = 18
const TMB = 46
const TPW = TW - TML - TMR
const TPH = TH - TMT - TMB

/** 동네 점포당 매출 vs 우리 가게 매출 — 분기별 두 선. */
export function AreaTrendChart({ chart, metrics }: { chart: WhatIfChartData; metrics: Metrics }) {
  const reduced = useReducedMotion()
  const area = seriesOf(chart, 'AREA_PER_STORE_SALES')
  const store = seriesOf(chart, 'STORE_MONTHLY_SALES')
  const lines = [
    { s: store, color: BRAND, width: 3 },
    // 서버 라벨 "점포당 월평균 매출" 만으로는 동네 선인지 읽히지 않는다. 표시 이름만 바꾼다(값은 그대로).
    { s: { ...area, label: '동네 점포당 평균' }, color: AREA, width: 2.5 },
  ]
  const values = [...area.values, ...store.values]
  const scale = niceScale(Math.min(...values), Math.max(...values))
  const n = chart.months.length
  const x = (i: number) => TML + (i * TPW) / (n - 1)
  const y = (v: number) => TMT + ((scale.max - v) / (scale.max - scale.min)) * TPH
  const path = (vals: number[]) => vals.map((v, i) => `${i ? 'L' : 'M'}${x(i)},${y(v)}`).join(' ')
  const endYs = spreadLabels(
    lines.map(({ s }) => y(s.values[n - 1]!)),
    36,
    TMT + 10,
    TMT + TPH - 4,
  )
  const areaChange = changeOf(metrics, 'AREA_TREND_AREA_CHANGE')
  const storeChange = changeOf(metrics, 'AREA_TREND_STORE_CHANGE')
  const arrow = (direction: string | null) =>
    direction === 'UP' ? '▲' : direction === 'DOWN' ? '▼' : direction === 'FLAT' ? '–' : ''
  return (
    <figure style={frame} data-chart="AREA_TREND">
      <figcaption style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
        <span style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
          <span style={title}>분기별 월평균 매출 (만원)</span>
          <span style={{ display: 'inline-flex', flexWrap: 'wrap', gap: '4px 14px', ...small }}>
            {lines.map(({ s, color, width }) => (
              <span key={s.key} style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
                <span aria-hidden="true" style={{ width: 18, height: width, borderRadius: 2, background: color }} />
                {s.label}
              </span>
            ))}
          </span>
        </span>
        {(areaChange != null || storeChange != null) && (
          <span data-testid="trend-chips" style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: 6 }}>
            <span style={small}>
              {chart.months[0]} → {chart.months[n - 1]}
            </span>
            {areaChange != null && (
              <Chip tone="area">
                동네 <span style={{ ...num, fontSize: 15 }}>{areaChange.text}</span>
                <span aria-hidden="true" style={{ fontSize: 10 }}>{arrow(areaChange.direction)}</span>
              </Chip>
            )}
            {storeChange != null && (
              <Chip tone="brand">
                우리 가게 <span style={{ ...num, fontSize: 15 }}>{storeChange.text}</span>
                <span aria-hidden="true" style={{ fontSize: 10 }}>{arrow(storeChange.direction)}</span>
              </Chip>
            )}
          </span>
        )}
      </figcaption>
      <svg
        viewBox={`0 0 ${TW} ${TH}`}
        width="100%"
        role="img"
        aria-label="분기별 동네 점포당 월평균 매출과 우리 가게 월평균 매출 비교"
        style={{ display: 'block', overflow: 'visible', fontFamily: CHART_FONT }}
      >
        {scale.ticks.map((t) => (
          <g key={t}>
            <line x1={TML} x2={TML + TPW} y1={y(t)} y2={y(t)} stroke={t === 0 ? '#C9C4BC' : '#EFECE6'} />
            <text
              x={TML - 10}
              y={y(t)}
              textAnchor="end"
              dominantBaseline="middle"
              fontSize={12}
              fill="#8A857E"
              style={{ fontFamily: NUM_FONT, fontVariantNumeric: 'tabular-nums' }}
            >
              {axisLabel(t)}
            </text>
          </g>
        ))}
        {lines
          .slice()
          .reverse()
          .map(({ s, color, width }, k) => (
            <g key={s.key}>
              <path
                data-series={s.key}
                d={path(s.values)}
                pathLength={1}
                fill="none"
                stroke={color}
                strokeWidth={width}
                strokeLinejoin="round"
                strokeLinecap="round"
                {...motion(reduced, 'lfc-draw', k * 200)}
              />
              {s.values.map((v, i) => (
                <circle
                  key={i}
                  cx={x(i)}
                  cy={y(v)}
                  r={i === n - 1 ? 5 : 3.5}
                  fill={i === n - 1 ? color : '#FFFFFF'}
                  stroke={color}
                  strokeWidth={2}
                  {...motion(reduced, 'lfc-pop', 300 + i * 120 + k * 200)}
                />
              ))}
            </g>
          ))}
        {lines.map(({ s, color }, k) => (
          <g key={s.key} data-end={s.key} {...motion(reduced, 'lfc-fade', 1150)}>
            <text x={x(n - 1) + 12} y={endYs[k]! - 6} fontSize={12} fill="#6E6A63">
              {s.label}
            </text>
            <text
              x={x(n - 1) + 12}
              y={endYs[k]! + 11}
              fontSize={15}
              fontWeight={800}
              fill={color}
              style={{ fontFamily: NUM_FONT, fontVariantNumeric: 'tabular-nums' }}
            >
              {chartWon(s.values[n - 1])}
            </text>
          </g>
        ))}
        {chart.months.map((m, i) => {
          const [main, sub] = splitLabel(m)
          return (
            <text key={m} x={x(i)} y={TMT + TPH + 18} textAnchor="middle" fontSize={12} fill="#6E6A63">
              {main}
              {sub && (
                <tspan x={x(i)} dy={14} fontSize={10.5} fill="#9A9791">
                  {sub}
                </tspan>
              )}
            </text>
          )
        })}
      </svg>
    </figure>
  )
}

const MEDALS = [
  { background: '#FFD23F', color: '#5C4608' },
  { background: '#D9D6D0', color: '#3A3631' },
  { background: '#E9B98F', color: '#5A3714' },
]

/** 2호점 후보 Top 5 — 점포당 매출 막대 + 경쟁 점포 수. 우리 동네는 비교 기준으로 흐리게. */
export function AreaExpansionChart({ chart, metrics }: { chart: WhatIfChartData; metrics: Metrics }) {
  const reduced = useReducedMotion()
  const sales = seriesOf(chart, 'AREA_PER_STORE_SALES')
  const stores = seriesOf(chart, 'AREA_STORE_COUNT')
  const max = Math.max(...sales.values, 1)
  const h = chart.highlight ?? null
  const median = metricOf(metrics, 'AREA_EXPANSION_MEDIAN_STORE_COUNT')
  return (
    <figure style={frame} data-chart="AREA_EXPANSION">
      <figcaption style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
        <span style={title}>2호점 후보 비교 · {sales.label} (만원)</span>
        <span style={small}>막대는 {sales.label}, 오른쪽은 {stores.label}예요.</span>
      </figcaption>
      <div role="list" aria-label="2호점 후보 동네" style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
        {chart.months.map((label, i) => {
          const mine = i === h
          // 후보 순서는 서버가 정렬한 그대로다. 우리 동네 칸은 순위에서 뺀다.
          const place = mine ? null : h != null && i > h ? i : i + 1
          const medal = place != null && place <= 3 ? MEDALS[place - 1] : null
          return (
            <div
              key={`${label}-${i}`}
              role="listitem"
              data-highlight={mine ? 'true' : undefined}
              className={reduced ? undefined : 'lfc-rise'}
              style={{
                display: 'grid',
                gridTemplateColumns: '34px minmax(96px, 150px) minmax(0, 1fr) 80px 84px',
                alignItems: 'center',
                gap: 10,
                padding: '8px 8px',
                background: mine ? 'var(--ivory-100)' : 'var(--white)',
                border: mine ? '1px dashed var(--line-strong)' : '1px solid var(--line-soft)',
                marginTop: mine ? 6 : 0,
                ...(reduced ? {} : { animationDelay: `${i * 70}ms` }),
              }}
            >
              <span
                aria-label={place != null ? `${place}위` : '비교 기준'}
                style={{
                  width: 28,
                  height: 28,
                  borderRadius: 14,
                  display: 'inline-flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  background: medal ? medal.background : mine ? 'transparent' : 'var(--white)',
                  border: medal ? 'none' : mine ? 'none' : '1.5px solid var(--line-strong)',
                  color: medal ? medal.color : 'var(--text-muted)',
                  font: `800 ${mine ? 11 : 14}px/1 var(--font-num)`,
                }}
              >
                {place ?? '기준'}
              </span>
              <span
                style={{
                  minWidth: 0,
                  overflow: 'hidden',
                  textOverflow: 'ellipsis',
                  whiteSpace: 'nowrap',
                  font: `${mine ? 600 : 700} 14px/1.3 var(--font-ui)`,
                  color: mine ? 'var(--text-muted)' : 'var(--text-title)',
                }}
              >
                {label}
              </span>
              <Bar
                ratio={sales.values[i]! / max}
                color={mine ? MUTED_BAR : place === 1 ? BRAND : '#46402F'}
                reduced={reduced}
                delay={i * 70 + 150}
              />
              <span
                style={{
                  ...num,
                  textAlign: 'right',
                  font: `800 14px/1 var(--font-num)`,
                  color: mine ? 'var(--text-muted)' : place === 1 ? BRAND : 'var(--text-title)',
                }}
              >
                {chartWon(sales.values[i])}
              </span>
              <span
                style={{
                  justifySelf: 'end',
                  padding: '3px 8px',
                  background: mine ? 'transparent' : 'var(--ivory-100)',
                  font: 'var(--fw-bold) 12px/1.3 var(--font-ui)',
                  color: 'var(--text-body)',
                  whiteSpace: 'nowrap',
                }}
              >
                점포 <span style={num}>{stores.values[i]!.toLocaleString('ko-KR')}곳</span>
              </span>
            </div>
          )
        })}
      </div>
      {median != null && (
        <span style={small}>
          경쟁 점포가 서울 같은 업종 중앙값({median.toLocaleString('ko-KR')}곳) 이하인 동만 비교했어요.
        </span>
      )}
    </figure>
  )
}
