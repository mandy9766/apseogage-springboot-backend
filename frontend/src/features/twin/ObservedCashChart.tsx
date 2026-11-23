import { useState } from 'react'
import type { ObservedCashDay } from './cashflowData'
import { manwon, money } from './model'
import styles from './twin.module.css'

const WIDTH = 1180
const HEIGHT = 176
/* 그래프 위에 얹는 최저점 라벨이 잘리지 않도록 svg 위에 비워 두는 높이(px). 프로토타입과 같다. */
const LABEL_ROOM = 26

export function ObservedCashChart({ rows, month }: { rows: ObservedCashDay[]; month: string }) {
  const [selected, setSelected] = useState<string | null>(null)
  if (!rows.length) return null
  const low = rows.reduce((a, b) => (b.cumulative < a.cumulative ? b : a))
  const lowIndex = rows.indexOf(low)
  const min = Math.min(0, ...rows.map((r) => r.cumulative))
  const max = Math.max(0, ...rows.map((r) => r.cumulative))
  const padding = Math.max(1, (max - min) * 0.15)
  const x = (i: number) => 8 + i * ((WIDTH - 16) / Math.max(1, rows.length - 1))
  const y = (value: number) =>
    HEIGHT - ((value - min + padding) / (max - min + 2 * padding)) * HEIGHT
  const points = rows.map((r, i) => `${x(i)},${y(r.cumulative)}`).join(' ')
  const active = rows.find((r) => r.date === selected) ?? rows.at(-1)!
  const dayLabel = (date: string) => `${Number(date.slice(5, 7))}월 ${Number(date.slice(8))}일`
  return (
    <div className={styles.observedChart}>
      <div className={styles.chartLegend}>
        <span>
          <i />
          선택 월 누적 현금흐름
        </span>
        <span>월초부터 들어온 돈 − 나간 돈</span>
      </div>
      <div className={styles.chartCanvas} style={{ paddingTop: LABEL_ROOM }}>
        <svg
          viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
          width="100%"
          height={HEIGHT}
          preserveAspectRatio="none"
          role="img"
          aria-label={`${month} 일별 누적 현금흐름`}
        >
          <polygon points={`8,${y(0)} ${points} ${WIDTH - 8},${y(0)}`} fill="var(--ivory-100)" />
          <line
            x1="0"
            x2={WIDTH}
            y1={y(0)}
            y2={y(0)}
            stroke="var(--ink-300)"
            strokeDasharray="5 4"
          />
          <polyline points={points} fill="none" stroke="var(--ink-900)" strokeWidth="2" />
          {rows.map((r, i) => (
            <circle
              key={r.date}
              cx={x(i)}
              cy={y(r.cumulative)}
              r={r === low ? 5 : 2.4}
              fill={r === low ? 'var(--brand)' : 'var(--ink-900)'}
              stroke={r === low ? 'var(--white)' : 'none'}
              strokeWidth="1.6"
            >
              <title>
                {r.date}: {money(r.cumulative)}
              </title>
            </circle>
          ))}
        </svg>
        {/* 프로토타입의 "가장 적게 남았던 날" 빨간 라벨. svg 는 가로만 늘어나므로(preserveAspectRatio
            none) 가로는 백분율, 세로는 px 로 최저점 바로 위에 놓는다. 가장자리에서는 잘리지 않게
            좌우로 조금 밀어 둔다. */}
        <span
          className={styles.lowestLabel}
          data-testid="lowest-day-label"
          style={{
            left: `clamp(64px, ${((x(lowIndex) / WIDTH) * 100).toFixed(2)}%, calc(100% - 64px))`,
            top: LABEL_ROOM + y(low.cumulative) - 10,
          }}
        >
          <span>
            <small>가장 적게 남았던 날</small>
            <b>
              {dayLabel(low.date)} · {manwon(low.cumulative)}
            </b>
          </span>
          <i aria-hidden="true" />
        </span>
      </div>
      <div className={styles.dayNavigation} aria-label={`${month} 날짜 선택`}>
        {rows.map((r) => (
          <button
            key={r.date}
            onClick={() => setSelected(r.date)}
            aria-pressed={active.date === r.date}
          >
            {Number(r.date.slice(8))}
          </button>
        ))}
      </div>
      <div className={styles.daySummary}>
        <strong>
          {Number(active.date.slice(5, 7))}월 {Number(active.date.slice(8))}일
        </strong>
        <span>
          들어온 돈 <b>{money(active.cashIn)}</b>
        </span>
        <span>
          나간 돈 <b>{money(active.cashOut)}</b>
        </span>
        <span>
          누적 <b>{money(active.cumulative)}</b>
        </span>
      </div>
      <p className={styles.note}>연결한 계좌 거래만 합산한 흐름으로, 통장 잔액과는 달라요.</p>
    </div>
  )
}
