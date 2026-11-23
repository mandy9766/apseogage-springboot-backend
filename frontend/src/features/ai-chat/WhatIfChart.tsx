import { useId, type CSSProperties } from 'react'
import { monthLabel } from '@/features/twin/model'
import { axisLabel, CHART_FONT, chartWon, niceScale, NUM_FONT, spreadLabels, useReducedMotion } from './chartKit'
import type { WhatIfChartData } from './whatIf'
import './chatVisuals.css'

const W = 640
const H = 272
const ML = 58
const MR = 112
const MT = 30
const MB = 40
const PW = W - ML - MR
const PH = H - MT - MB
const PLAN = '#E8442C'
const BASE = '#9A9791'
const RISK = '#C2331D'
const small: CSSProperties = {
  font: 'var(--fw-regular) 12px/1.6 var(--font-ui)',
  color: 'var(--text-muted)',
}

/**
 * 가정 계산의 월말 잔액 두 선 (Spec 2026-09-26 §E · 연출 Spec 2026-09-27 화면 1).
 *
 * 좌표만 계산한다. 모든 값은 서버 Engine 이 계산했다 — 화면은 금액을 다시 만들지 않는다.
 * 핀·끝 라벨·기준선 라벨에 적는 금액은 전부 차트 배열(series·reserve)의 값 그대로다.
 */
export function WhatIfChart({
  chart,
  startMonth,
}: {
  chart: WhatIfChartData
  startMonth?: string | null
}) {
  const reduced = useReducedMotion()
  const gradientId = useId()
  const reserve = Number.isSafeInteger(chart.reserve) ? (chart.reserve as number) : null
  const values = chart.series.flatMap((s) => s.values).concat(reserve == null ? [] : [reserve])
  const scale = niceScale(Math.min(...values), Math.max(...values))
  const n = chart.months.length
  const x = (i: number) => ML + (i * PW) / (n - 1)
  const y = (v: number) => MT + ((scale.max - v) / (scale.max - scale.min)) * PH
  const line = (vals: number[]) => vals.map((v, i) => `${i ? 'L' : 'M'}${x(i)},${y(v)}`).join(' ')
  // 한도 찾기(AMOUNT_LIMIT)는 찾은 한도 금액의 선이 계획 선이다 (Spec 2026-09-26-chat-explore-tools §B).
  const limit = chart.kind === 'AMOUNT_LIMIT'
  const plan = chart.series.find((s) => s.key === (limit ? 'PLAN_AT_LIMIT' : 'PLAN'))
  // "가장 빠듯한 달"은 계획을 시작한 달부터 고른다 — 문장 지표와 같은 달 (Spec 2026-09-26-chat-demo-polish-2 3).
  // 시작 달이 없거나 그래프 안에 없으면 전체에서 고른다.
  const startIndex = startMonth ? chart.months.findIndex((m) => m >= startMonth.slice(0, 7)) : -1
  const from = Math.max(0, startIndex)
  const tail = plan ? plan.values.slice(from) : []
  const lowest = plan ? Math.min(...tail) : null
  const lowIndex = plan && lowest != null ? from + tail.indexOf(lowest) : -1
  // 두 선 끝 라벨 — 계획 선을 먼저, 지금 그대로를 다음에 둔다.
  const ends = [...(plan ? [plan] : []), ...chart.series.filter((s) => s !== plan)]
  const endYs = spreadLabels(
    ends.map((s) => y(s.values[n - 1]!)),
    36,
    MT + 10,
    MT + PH - 4,
  )
  const color = (key: string) => (key === plan?.key ? PLAN : BASE)
  const motion = (name: string, delay = 0): { className?: string; style?: CSSProperties } =>
    reduced ? {} : { className: name, style: { animationDelay: `${delay}ms` } }
  // 핀 설명 상자 — 가장 낮은 점 아래(선이 없는 쪽)에 두고, 아래가 모자라면 위로 올린다.
  // 오른쪽 끝 라벨 칸은 침범하지 않는다.
  const pin =
    lowIndex >= 0 && lowest != null
      ? (() => {
          const px = x(lowIndex)
          const py = y(lowest)
          const bw = 132
          const bh = 44
          const below = py + 16 + bh <= MT + PH
          const bx = Math.min(Math.max(px - bw / 2, ML - 40), ML + PW - bw + 20)
          const by = below ? py + 16 : Math.max(2, py - bh - 16)
          return { px, py, bw, bh, bx, by }
        })()
      : null
  return (
    <figure
      style={{
        margin: 0,
        padding: '14px 16px 12px',
        background: 'var(--white)',
        border: '1px solid var(--line)',
        display: 'flex',
        flexDirection: 'column',
        gap: 8,
      }}
    >
      <figcaption
        style={{
          display: 'flex',
          flexWrap: 'wrap',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: '6px 14px',
        }}
      >
        <span
          style={{
            font: 'var(--fw-bold) 14px/1.4 var(--font-ui)',
            color: 'var(--text-title)',
          }}
        >
          {limit ? '찾은 한도 금액으로 쓸 때의 월말 잔액 (만원)' : '월말 잔액 (만원)'}
        </span>
        <span style={{ display: 'inline-flex', flexWrap: 'wrap', gap: '4px 14px', ...small }}>
          {ends.map((s) => (
            <span key={s.key} style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
              <span
                aria-hidden="true"
                style={{
                  width: 18,
                  height: s.key === plan?.key ? 3 : 2,
                  borderRadius: 2,
                  background: color(s.key),
                }}
              />
              {s.label}
            </span>
          ))}
        </span>
      </figcaption>
      {limit && (
        <span
          data-testid="limit-marker"
          style={{
            alignSelf: 'flex-start',
            display: 'inline-flex',
            alignItems: 'center',
            gap: 6,
            padding: '4px 10px',
            background: 'var(--success-bg)',
            border: '1px solid var(--success-line)',
            color: 'var(--success-text)',
            font: 'var(--fw-bold) 13px/1.4 var(--font-ui)',
          }}
        >
          <span aria-hidden="true">✓</span>이 금액까지 최소 잔액 위
        </span>
      )}
      <svg
        viewBox={`0 0 ${W} ${H}`}
        width="100%"
        role="img"
        aria-label={
          limit ? '월별 월말 잔액 · 지금 그대로와 찾은 한도 금액 비교' : '월별 월말 잔액 · 지금 그대로와 이 계획 비교'
        }
        style={{ display: 'block', overflow: 'visible', fontFamily: CHART_FONT }}
      >
        <defs>
          <linearGradient id={gradientId} x1="0" x2="0" y1="0" y2="1">
            <stop offset="0%" stopColor={PLAN} stopOpacity={0.16} />
            <stop offset="100%" stopColor={PLAN} stopOpacity={0} />
          </linearGradient>
        </defs>
        {/* 눈금 — 만원·억 */}
        {scale.ticks.map((t) => (
          <g key={t}>
            <line
              x1={ML}
              x2={ML + PW}
              y1={y(t)}
              y2={y(t)}
              stroke={t === 0 ? '#C9C4BC' : '#EFECE6'}
              strokeWidth={1}
            />
            <text
              x={ML - 10}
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
        {/* 최소 유지 잔액 아래는 위험 구간 */}
        {reserve != null && (
          <g>
            <rect
              data-band="RISK"
              x={ML}
              width={PW}
              y={y(reserve)}
              height={Math.max(0, MT + PH - y(reserve))}
              fill={RISK}
              fillOpacity={0.07}
            />
            <line
              data-series="RESERVE"
              x1={ML}
              x2={ML + PW}
              y1={y(reserve)}
              y2={y(reserve)}
              stroke={RISK}
              strokeWidth={1.25}
              strokeDasharray="5 4"
            />
            <text
              x={ML + 8}
              y={y(reserve) - 7}
              fontSize={12}
              fontWeight={700}
              fill={RISK}
              stroke="#FFFFFF"
              strokeWidth={4}
              paintOrder="stroke"
            >
              최소 유지 잔액 {chartWon(reserve)}
            </text>
          </g>
        )}
        {/* 계획 시작 표시 */}
        {startIndex > 0 && (
          <g>
            <line
              x1={x(startIndex)}
              x2={x(startIndex)}
              y1={MT - 6}
              y2={MT + PH}
              stroke="#B8B2A9"
              strokeWidth={1}
              strokeDasharray="2 3"
            />
            <text x={x(startIndex)} y={MT - 12} textAnchor="middle" fontSize={11} fill="#6E6A63">
              계획 시작
            </text>
          </g>
        )}
        {/* 계획 선 아래 옅은 면 */}
        {plan && (
          <path
            d={`${line(plan.values)} L${x(n - 1)},${MT + PH} L${x(0)},${MT + PH} Z`}
            fill={`url(#${gradientId})`}
            {...motion('lfc-fade', 900)}
          />
        )}
        {ends
          .slice()
          .reverse()
          .map((s) => (
            <path
              key={s.key}
              data-series={s.key}
              d={line(s.values)}
              pathLength={1}
              fill="none"
              stroke={color(s.key)}
              strokeWidth={s.key === plan?.key ? 3 : 2}
              strokeLinejoin="round"
              strokeLinecap="round"
              {...motion('lfc-draw', s.key === plan?.key ? 200 : 0)}
            />
          ))}
        {/* 두 선 끝 라벨 */}
        {ends.map((s, k) => {
          const last = s.values[n - 1]!
          return (
            <g key={s.key} data-end={s.key} {...motion('lfc-fade', 1150)}>
              <circle cx={x(n - 1)} cy={y(last)} r={4} fill={color(s.key)} stroke="#FFFFFF" strokeWidth={2} />
              <text x={x(n - 1) + 12} y={endYs[k]! - 6} fontSize={12} fill="#6E6A63">
                {s.label}
              </text>
              <text
                x={x(n - 1) + 12}
                y={endYs[k]! + 11}
                fontSize={15}
                fontWeight={800}
                fill={s.key === plan?.key ? PLAN : '#46402F'}
                style={{ fontFamily: NUM_FONT, fontVariantNumeric: 'tabular-nums' }}
              >
                {chartWon(last)}
              </text>
            </g>
          )
        })}
        {/* 가장 빠듯한 달 핀 */}
        {pin && lowest != null && (
          <g data-pin="LOWEST">
            {!reduced && (
              <circle className="lfc-halo" cx={pin.px} cy={pin.py} r={7} fill="none" stroke={PLAN} strokeWidth={2} />
            )}
            <g {...motion('lfc-pop', 1250)}>
              <line
                x1={pin.px}
                x2={pin.px}
                y1={pin.by > pin.py ? pin.py + 7 : pin.py - 7}
                y2={pin.by > pin.py ? pin.by : pin.by + pin.bh}
                stroke={PLAN}
                strokeWidth={1.5}
              />
              <circle cx={pin.px} cy={pin.py} r={7} fill={PLAN} stroke="#FFFFFF" strokeWidth={2.5} />
              <rect x={pin.bx} y={pin.by} width={pin.bw} height={pin.bh} rx={6} fill="#171514" />
              <text x={pin.bx + 12} y={pin.by + 17} fontSize={11.5} fill="#E4E0D8">
                가장 빠듯한 달
              </text>
              <text
                x={pin.bx + 12}
                y={pin.by + 35}
                fontSize={14.5}
                fontWeight={800}
                fill="#FFFFFF"
                style={{ fontFamily: NUM_FONT, fontVariantNumeric: 'tabular-nums' }}
              >
                {monthLabel(chart.months[lowIndex]!)} · {chartWon(lowest)}
              </text>
            </g>
          </g>
        )}
        {/* x축 — 달, 첫 달과 1월에는 해를 함께 */}
        {chart.months.map((m, i) => (
          <text
            key={m}
            x={x(i)}
            y={MT + PH + 18}
            textAnchor="middle"
            fontSize={12}
            fontWeight={i === lowIndex ? 800 : 400}
            fill={i === lowIndex ? PLAN : '#6E6A63'}
          >
            {monthLabel(m)}
            {(i === 0 || m.endsWith('-01')) && (
              <tspan x={x(i)} dy={14} fontSize={10.5} fill="#9A9791" fontWeight={400}>
                {m.slice(0, 4)}
              </tspan>
            )}
          </text>
        ))}
      </svg>
    </figure>
  )
}
