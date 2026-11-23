import type { CSSProperties } from 'react'
import { monthLabel } from '@/features/twin/model'
import { axisLabel, CHART_FONT, chartWon, niceScale, NUM_FONT, useReducedMotion } from './chartKit'
import type { WhatIfChartData } from './whatIf'
import './chatVisuals.css'

const W = 640
const H = 268
const ML = 58
const MR = 16
const MT = 52
const MB = 40
const PW = W - ML - MR
const PH = H - MT - MB
const BEST = '#0E7A50'
const WORST = '#E8442C'
const OTHER = '#DAD5CD'
const RISK = '#C2331D'
const small: CSSProperties = {
  font: 'var(--fw-regular) 12px/1.6 var(--font-ui)',
  color: 'var(--text-muted)',
}

/**
 * 시작 달별 가장 적은 월말 잔액 막대 (Spec 2026-09-26-chat-explore-tools §A · 연출 Spec 2026-09-27 화면 1).
 *
 * 좌표만 계산한다. 막대 값은 서버 Engine 이 시작 달마다 계산한 값이고, 화면은 그중 가장 큰 막대와
 * 가장 작은 막대에 색을 칠할 뿐이다(동점이면 이른 달 — 서버와 같은 규칙). 금액을 새로 만들지 않는다.
 * 가장 큰 막대는 "추천" 이 아니라 1년 최저 잔액을 "가장 덜 낮추는" 달이다 (FR-AI-009).
 */
export function StartMonthChart({ chart }: { chart: WhatIfChartData }) {
  const reduced = useReducedMotion()
  const values = chart.series[0]!.values
  const reserve = Number.isSafeInteger(chart.reserve) ? (chart.reserve as number) : null
  const bounds = values.concat(reserve == null ? [] : [reserve], [0])
  const scale = niceScale(Math.min(...bounds), Math.max(...bounds))
  const slot = PW / values.length
  const barW = Math.min(slot * 0.62, 38)
  const y = (v: number) => MT + ((scale.max - v) / (scale.max - scale.min)) * PH
  const best = values.indexOf(Math.max(...values))
  const worst = values.indexOf(Math.min(...values))
  const single = values.length === 1
  const cx = (i: number) => ML + i * slot + slot / 2
  const fill = (i: number) => (i === best ? BEST : !single && i === worst ? WORST : OTHER)
  const bestTop = Math.min(y(values[best]!), y(0))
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
        style={{ font: 'var(--fw-bold) 14px/1.4 var(--font-ui)', color: 'var(--text-title)' }}
      >
        {chart.series[0]!.label} (만원)
      </figcaption>
      <svg
        viewBox={`0 0 ${W} ${H}`}
        width="100%"
        role="img"
        aria-label="시작 달별 가장 적은 월말 잔액 비교"
        style={{ display: 'block', overflow: 'visible', fontFamily: CHART_FONT }}
      >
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
        {reserve != null && (
          <g>
            <rect
              data-band="RISK"
              x={ML}
              width={PW}
              y={y(reserve)}
              height={Math.max(0, MT + PH - y(reserve))}
              fill={RISK}
              fillOpacity={0.06}
            />
          </g>
        )}
        {values.map((v, i) => {
          const up = v >= 0
          return (
            <rect
              key={chart.months[i]}
              data-month={chart.months[i]}
              data-rank={i === best ? 'BEST' : !single && i === worst ? 'WORST' : undefined}
              x={cx(i) - barW / 2}
              width={barW}
              y={Math.min(y(v), y(0))}
              height={Math.max(1, Math.abs(y(v) - y(0)))}
              rx={4}
              fill={fill(i)}
              className={reduced ? undefined : up ? 'lfc-grow-up' : 'lfc-grow-down'}
              style={reduced ? undefined : { animationDelay: `${i * 45}ms` }}
            />
          )
        })}
        {reserve != null && (
          <g>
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
              x={ML + PW - 6}
              y={y(reserve) - 7}
              textAnchor="end"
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
        {/* 가장 덜 낮추는 막대 — 값과 표지 */}
        <g
          data-callout="BEST"
          className={reduced ? undefined : 'lfc-rise'}
          style={reduced ? undefined : { animationDelay: `${values.length * 45 + 450}ms` }}
        >
          <text
            x={cx(best)}
            y={bestTop - 8}
            textAnchor="middle"
            fontSize={14}
            fontWeight={800}
            fill={BEST}
            stroke="#FFFFFF"
            strokeWidth={4}
            paintOrder="stroke"
            style={{ fontFamily: NUM_FONT, fontVariantNumeric: 'tabular-nums' }}
          >
            {chartWon(values[best])}
          </text>
          <rect
            x={Math.min(Math.max(cx(best) - 52, 2), W - 106)}
            y={bestTop - 46}
            width={104}
            height={22}
            rx={11}
            fill={BEST}
          />
          <text
            x={Math.min(Math.max(cx(best), 54), W - 54)}
            y={bestTop - 31}
            textAnchor="middle"
            fontSize={12}
            fontWeight={700}
            fill="#FFFFFF"
          >
            가장 덜 낮춰요
          </text>
        </g>
        {chart.months.map((m, i) => (
          <text
            key={m}
            x={cx(i)}
            y={MT + PH + 18}
            textAnchor="middle"
            fontSize={12}
            fontWeight={i === best ? 800 : 400}
            fill={i === best ? BEST : '#6E6A63'}
          >
            {monthLabel(m)}
            {(i === 0 || m.endsWith('-01')) && (
              <tspan x={cx(i)} dy={14} fontSize={10.5} fill="#9A9791" fontWeight={400}>
                {m.slice(0, 4)}
              </tspan>
            )}
          </text>
        ))}
      </svg>
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: '4px 16px', ...small }}>
        <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
          <span aria-hidden="true" style={{ width: 10, height: 10, borderRadius: 2, background: BEST }} />
          1년 최저 잔액을 가장 덜 낮추는 시작 달 {monthLabel(chart.months[best]!)} · {chartWon(values[best])}
        </span>
        {!single && (
          <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
            <span aria-hidden="true" style={{ width: 10, height: 10, borderRadius: 2, background: WORST }} />
            가장 빠듯한 시작 달 {monthLabel(chart.months[worst]!)} · {chartWon(values[worst])}
          </span>
        )}
      </div>
    </figure>
  )
}
