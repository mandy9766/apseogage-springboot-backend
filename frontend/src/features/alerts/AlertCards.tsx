import { useEffect, useRef, useState, type CSSProperties } from 'react'
import { useAlertDetail, useAlerts } from './useAlerts'
import { AlertPreviewCard } from './AlertPreviewCard'
import type { Alert, AlertDetail } from './api'
import {
  alertDate,
  amountLabel,
  baselineSentence,
  isSeriesLabel,
  metricLabel,
  ratioRuleSentence,
  ruleValue,
  seriesOf,
  type SeriesPoint,
  percent,
  severityLabel,
  sourceValue,
  targetMessage,
  won,
} from './model'

const muted: CSSProperties = {
  font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)',
  color: 'var(--text-muted)',
}
const alertButton: CSSProperties = {
  all: 'unset',
  cursor: 'pointer',
  font: 'var(--fw-bold) var(--fs-xs)/1.5 var(--font-ui)',
  color: 'var(--brand)',
}
export function AlertStatus({
  enabled,
  pending,
  error,
  retry,
}: {
  enabled: boolean
  pending: boolean
  error: boolean
  retry: () => void
}) {
  if (!enabled) return <span style={muted}>로그인 후 가게를 선택해 주세요.</span>
  if (pending)
    return (
      <span role="status" style={muted}>
        알림을 불러오는 중이에요.
      </span>
    )
  if (error)
    return (
      <span role="alert" style={muted}>
        알림을 불러오지 못했어요.{' '}
        <button type="button" style={alertButton} onClick={retry}>
          다시 시도
        </button>
      </span>
    )
  return null
}

function SourceDetail({ data }: { data: AlertDetail }) {
  // 변화 줄에 이미 보인 전후 금액은 근거 목록에서 다시 적지 않는다.
  const shown = new Set(
    data.changes.filter((c) => c.unit === 'KRW').flatMap((c) => [c.before, c.after]),
  )
  // 판정 표본(평소·이번 날짜)은 카드의 꺾은선이 보여 준다 — 목록에 다시 적지 않는다.
  const evidence = data.evidence.filter(
    (item) => !shown.has(item.amount) && !isSeriesLabel(item.label),
  )
  const baseline = data.detector
    ? baselineSentence(data.detector.baselineWindow, data.detector.sampleCount)
    : '평소 값과 비교한 추가 정보는 없어요.'
  const target = targetMessage(data.relatedRef)
  return (
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        gap: 10,
        borderTop: '1px solid var(--line-soft)',
        paddingTop: 12,
      }}
    >
      <span style={{ ...muted, fontWeight: 700 }}>알림이 만들어진 시점의 근거</span>
      {data.changes.map((change, index) => (
        <span key={index} style={muted}>
          {metricLabel(change.metric)}:{' '}
          <strong>
            {sourceValue(change.before, change.unit)} → {sourceValue(change.after, change.unit)}
          </strong>
        </span>
      ))}
      {evidence.map((item, index) => (
        <span key={index} style={muted}>
          {item.label}: {won(item.amount)}
        </span>
      ))}
      {!data.changes.length && !evidence.length && (
        <span style={muted}>추가 근거 자료는 제공되지 않았어요.</span>
      )}
      <span style={muted}>알림 기준</span>
      {data.appliedRule.conditions.map((condition, index) => {
        const ratio =
          condition.unit === 'RATIO' &&
          !['MATERIAL_COST_RATIO', 'EXPENSE_AMOUNT'].includes(condition.metric)
            ? ratioRuleSentence(condition.operator, condition.value)
            : null
        return (
          <span key={index} style={muted}>
            {ratio ?? (
              <>
                {metricLabel(condition.metric)} ·{' '}
                {condition.operator === 'NOT_EQUAL' && condition.metric === 'SETTLEMENT_AMOUNT'
                  ? '예정액과 입금액이 다름'
                  : condition.operator === 'RELATIVE_DROP_AT_LEAST'
                  ? `${Math.round(Number(condition.value) * 1000) / 10}% 이상 감소`
                  : `${{ CHANGED_TO: '판정 변경', APPEARED: '새로 발생', MOVED_EARLIER: '더 이른 달로 변경', GREATER_THAN_OR_EQUAL: '이상', LESS_THAN_OR_EQUAL: '이하', NOT_EQUAL: '일치하지 않음' }[condition.operator]} ${ruleValue(condition.metric, condition.value, condition.unit)}`}
              </>
            )}
          </span>
        )
      })}
      {baseline && <span style={muted}>{baseline}</span>}
      {target && (
        <span role="status" style={muted}>
          {target}
        </span>
      )}
    </div>
  )
}

type Bar = { label: string; amount: number; color: string }

/* 처음 보일 때 0 에서 자라나게 한다. requestAnimationFrame 은 숨은 탭에서 멈춰 그래프가 비어 보여 타이머를 쓴다. */
function useGrown() {
  const [grown, setGrown] = useState(false)
  useEffect(() => {
    const timer = setTimeout(() => setGrown(true), 30)
    return () => clearTimeout(timer)
  }, [])
  return grown
}

/* 평소와 이번을 막대로 나란히 둔다 (Spec 2026-09-28-demo-summary-and-anomaly-chart 3). 길이는 둘 중 큰 값이
   기준이고, 처음 보일 때 0 에서 자라나 차이가 눈에 들어오게 한다. 숫자는 막대 옆에 그대로 적는다. */
function CompareBars({ rows }: { rows: (Bar | null | undefined)[] }) {
  const bars = rows.filter((row): row is Bar => !!row)
  const grown = useGrown()
  const max = Math.max(1, ...bars.map((bar) => Math.abs(bar.amount)))
  return (
    <span role="img" aria-label={bars.map((bar) => `${bar.label} ${won(bar.amount)}`).join(', ')}
      style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      {bars.map((bar) => (
        <span key={bar.label} style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <span style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
            <span style={{ ...muted, fontWeight: 700 }}>{bar.label}</span>
            <span style={{ ...muted, color: 'var(--text-title)', fontVariantNumeric: 'tabular-nums' }}>
              {won(bar.amount)}
            </span>
          </span>
          <span style={{ height: 14, borderRadius: 7, background: 'var(--ivory-100)', overflow: 'hidden' }}>
            <span
              data-testid="compare-bar"
              style={{
                display: 'block',
                height: '100%',
                borderRadius: 7,
                background: bar.color,
                width: grown ? `${Math.max(2, (Math.abs(bar.amount) / max) * 100)}%` : 0,
                transition: 'width .7s cubic-bezier(.2,.8,.2,1)',
              }}
            />
          </span>
        </span>
      ))}
    </span>
  )
}

const CHART_W = 460
const CHART_H = 150
const CHART_TOP = 24
const CHART_BOTTOM = 20
/* 점·선 위에 놓인 글씨를 흰 테두리로 띄운다. */
const halo = { stroke: 'var(--white)', strokeWidth: 4, paintOrder: 'stroke', strokeLinejoin: 'round' } as const
const shortDate = (date: string) => `${Number(date.slice(5, 7))}.${Number(date.slice(8, 10))}`

/* 판정에 쓴 평소 값들과 이번 값을 꺾은선으로 (Spec 2026-09-28-demo-summary-and-anomaly-chart 3).
   세로축은 0 부터라 차이를 부풀리지 않는다. 평소(비교 기준)는 점선, 평소 점은 회색, 이번 점만 강조색과 금액을 적는다.
   선은 왼쪽부터 그려지고 이번 점이 뒤따라 나타난다. */
function SeriesChart({ points, usual, color }: { points: SeriesPoint[]; usual: number; color: string }) {
  const grown = useGrown()
  // 카드 폭 그대로 1px 단위로 그린다 — viewBox 를 줄여 맞추면 글씨까지 작아진다.
  const ref = useRef<SVGSVGElement>(null)
  const [width, setWidth] = useState(CHART_W)
  useEffect(() => {
    const el = ref.current
    if (!el || typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(([entry]) => {
      const next = Math.round(entry?.contentRect.width ?? 0)
      if (next > 0) setWidth(next)
    })
    observer.observe(el)
    return () => observer.disconnect()
  }, [])
  const high = Math.max(1, usual, ...points.map((p) => p.amount)) * 1.08
  const plot = CHART_H - CHART_TOP - CHART_BOTTOM
  const x = (i: number) => 8 + (i * (width - 16)) / Math.max(1, points.length - 1)
  const y = (v: number) => CHART_TOP + plot - (Math.max(0, v) / high) * plot
  const last = points.length - 1
  const current = points[last]!
  const past = points.slice(0, last).map((p, i) => `${x(i)},${y(p.amount)}`).join(' ')
  const ticks =
    points.length <= 6 ? points.map((_, i) => i) : [...new Set([0, Math.round(last / 2), last])]
  const draw = (delay: number) => ({
    strokeDasharray: 1,
    strokeDashoffset: grown ? 0 : 1,
    transition: `stroke-dashoffset .8s ease-out ${delay}s`,
  })
  return (
    <svg
      ref={ref}
      viewBox={`0 0 ${width} ${CHART_H}`}
      width="100%"
      height={CHART_H}
      role="img"
      aria-label={`평소 ${won(usual)}, 이번 ${won(current.amount)} (${points.length - 1}번의 평소 값과 비교)`}
      style={{ display: 'block', overflow: 'visible', font: '600 12px/1 var(--font-ui)' }}
    >
      <line x1={0} x2={width} y1={y(0)} y2={y(0)} stroke="var(--line)" />
      <line
        data-testid="series-usual"
        x1={0}
        x2={width}
        y1={y(usual)}
        y2={y(usual)}
        stroke="var(--ink-300)"
        strokeDasharray="4 4"
      />
      <text x={0} y={y(usual) - 7} fill="var(--text-muted)" {...halo}>
        평소 {won(usual)}
      </text>
      {last > 0 && (
        <polyline
          points={past}
          pathLength={1}
          fill="none"
          stroke="var(--ink-300)"
          strokeWidth={2}
          strokeLinejoin="round"
          style={draw(0)}
        />
      )}
      <line
        x1={x(last - 1)}
        y1={y(points[last - 1]!.amount)}
        x2={x(last)}
        y2={y(current.amount)}
        pathLength={1}
        stroke={color}
        strokeWidth={2.5}
        style={draw(0.6)}
      />
      {points.map((p, i) => (
        <circle
          key={`${p.date}-${i}`}
          data-testid={p.current ? 'series-current' : 'series-point'}
          cx={x(i)}
          cy={y(p.amount)}
          r={p.current ? 5.5 : 3}
          fill={p.current ? color : 'var(--white)'}
          stroke={p.current ? 'var(--white)' : 'var(--ink-300)'}
          strokeWidth={p.current ? 2 : 1.6}
          style={
            p.current ? { opacity: grown ? 1 : 0, transition: 'opacity .3s ease 1.2s' } : undefined
          }
        >
          <title>
            {p.date} · {won(p.amount)}
          </title>
        </circle>
      ))}
      <text
        x={x(last) - 10}
        y={y(current.amount) + 4}
        textAnchor="end"
        fill={color}
        {...halo}
        style={{ font: '700 14px/1 var(--font-num)' }}
      >
        이번 {won(current.amount)}
      </text>
      {ticks.map((i) => (
        <text
          key={i}
          x={x(i)}
          y={CHART_H - 4}
          textAnchor={i === 0 ? 'start' : i === last ? 'end' : 'middle'}
          fill="var(--text-muted)"
          style={{ fontWeight: 400 }}
        >
          {shortDate(points[i]!.date)}
        </text>
      ))}
    </svg>
  )
}

/* 표본이 실린 알림(매출 감소·큰 출금, 2026-09-28 이후 분석)은 꺾은선, 그 밖에는 평소·이번 막대. */
function AlertTrend({ alert, bars, color }: { alert: Alert; bars: (Bar | null | undefined)[]; color: string }) {
  const detail = useAlertDetail(alert.alertId)
  const points = seriesOf(detail.isError ? undefined : detail.data?.evidence)
  return points.length && alert.previousValue ? (
    <SeriesChart points={points} usual={alert.previousValue.amount} color={color} />
  ) : (
    <CompareBars rows={bars} />
  )
}

function AlertCard({ alert, alerts }: { alert: Alert; alerts: ReturnType<typeof useAlerts> }) {
  const color = alert.severity === 'INFO' ? '#1B62D4' : '#D92D20'
  // 줄어든 값은 파란색으로 — 심각도 색과 따로 본다.
  const signColor = (value: number) => (value < 0 ? '#1B62D4' : color)
  const diff =
    alert.previousValue && alert.currentValue
      ? alert.currentValue.amount - alert.previousValue.amount
      : null
  const selected = alerts.selectedId === alert.alertId
  return (
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        gap: 18,
        padding: 26,
        border: '1px solid var(--line)',
        boxSizing: 'border-box',
        minWidth: 0,
      }}
    >
      <span style={{ display: 'flex', alignItems: 'flex-start', gap: 11 }}>
        <span
          style={{
            width: 26,
            height: 26,
            flex: '0 0 auto',
            marginTop: 1,
            borderRadius: 13,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            background: color,
            color: 'var(--white)',
            font: 'var(--fw-bold) 13px/1 var(--font-ui)',
          }}
        >
          !
        </span>
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 5 }}>
          <button
            type="button"
            aria-expanded={selected}
            // 펼치기는 이동일 뿐 확인이 아니다. 읽음은 "읽음으로 표시"·"모두 읽음으로 표시" 버튼으로만 한다.
            onClick={() => alerts.selectAlert(selected ? null : alert.alertId)}
            style={{
              all: 'unset',
              cursor: 'pointer',
              font: '700 17px/1.45 var(--font-ui)',
              color: 'var(--text-title)',
              textWrap: 'pretty',
            }}
          >
            {alert.title}
          </button>
          <span style={{ display: 'flex', alignItems: 'center', gap: 7, flexWrap: 'wrap' }}>
            <span
              style={{
                padding: '2px 7px',
                border: '1px solid var(--brand)',
                font: 'var(--fw-bold) 10px/1.5 var(--font-ui)',
                color: 'var(--brand)',
              }}
            >
              {severityLabel(alert.severity)}
            </span>
            <span style={{ ...muted, fontSize: 11 }}>
              {alertDate(alert.createdAt)} · {alert.read ? '확인함' : '안 읽음'}
            </span>
            {!alert.read && (
              <button
                type="button"
                style={alertButton}
                disabled={alerts.markRead.isPending}
                onClick={() => alerts.markRead.mutate(alert.alertId)}
              >
                읽음으로 표시
              </button>
            )}
          </span>
        </span>
      </span>
      {(diff !== null || alert.changeRate != null) && (
        <span style={{ display: 'flex', alignItems: 'flex-end', gap: 14 }}>
          {diff !== null && (
            <span style={{ display: 'flex', flexDirection: 'column', gap: 3 }}>
              <span style={muted}>이전과 차이</span>
              <span
                style={{
                  font: '700 30px/1.1 var(--font-num)',
                  fontVariantNumeric: 'tabular-nums',
                  letterSpacing: '-.02em',
                  color: signColor(diff),
                }}
              >
                {`${diff > 0 ? '+' : ''}${won(diff)}`}
              </span>
            </span>
          )}
          {alert.changeRate != null && (
            <span style={{ paddingBottom: 5, font: 'var(--fw-bold) 14px/1 var(--font-num)', color: signColor(alert.changeRate) }}>
              {percent(alert.changeRate)}
            </span>
          )}
        </span>
      )}
      {(alert.previousValue || alert.currentValue) && (
        <span style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
          <span style={{ ...muted, fontWeight: 700 }}>이전 결과와 비교</span>
          <span
            style={{
              minHeight: 130,
              display: 'flex',
              flexDirection: 'column',
              justifyContent: 'center',
              gap: 10,
            }}
          >
            <AlertTrend
              alert={alert}
              color={diff === null ? color : signColor(diff)}
              bars={[
                alert.previousValue && {
                  label: amountLabel(alert.previousValue.label, '이전'),
                  amount: alert.previousValue.amount,
                  color: 'var(--ink-300)',
                },
                alert.currentValue && {
                  label: amountLabel(alert.currentValue.label, '현재'),
                  amount: alert.currentValue.amount,
                  color: diff === null ? color : signColor(diff),
                },
              ]}
            />
          </span>
        </span>
      )}
      <span
        style={{
          display: 'flex',
          flexDirection: 'column',
          gap: 10,
          paddingTop: 4,
          borderTop: '1px solid var(--line-soft)',
        }}
      >
        <span
          style={{
            font: 'var(--fw-regular) var(--fs-sm)/1.7 var(--font-ui)',
            color: 'var(--text-body)',
            textWrap: 'pretty',
          }}
        >
          {alert.body}
        </span>
      </span>
      {selected && (
        <>
          <AlertStatus
            enabled={alerts.enabled}
            pending={alerts.detail.isPending}
            error={alerts.detail.isError}
            retry={() => void alerts.detail.refetch()}
          />
          {alerts.detail.data && !alerts.detail.isError && (
            <SourceDetail data={alerts.detail.data} />
          )}
        </>
      )}
    </div>
  )
}

export function AlertCards() {
  const [page, setPage] = useState(0)
  const alerts = useAlerts({ page })
  const totalPages = alerts.list.data?.page.totalPages
  useEffect(() => {
    if (alerts.list.isSuccess && totalPages != null && page > Math.max(0, totalPages - 1)) {
      setPage(Math.max(0, totalPages - 1))
    }
  }, [alerts.list.isSuccess, totalPages, page])
  const rows = alerts.list.isError ? [] : (alerts.list.data?.content ?? [])
  const missingSelected = alerts.selectedId && !rows.some((a) => a.alertId === alerts.selectedId)
  return (
    <>
      <div style={{ display: 'flex', gap: 18, alignItems: 'center' }}>
        <span style={{ ...alertButton, cursor: 'default', color: 'var(--brand)' }}>전체</span>
        <button
          type="button"
          style={{ ...alertButton, marginLeft: 'auto' }}
          disabled={!alerts.list.data?.unreadCount || alerts.markAll.isPending}
          onClick={() => alerts.markAll.mutate()}
        >
          모두 읽음으로 표시
        </button>
      </div>
      <AlertStatus
        enabled={alerts.enabled}
        pending={alerts.list.isPending}
        error={alerts.list.isError}
        retry={() => void alerts.list.refetch()}
      />
      {alerts.readError && (
        <span role="alert" style={muted}>
          읽음 상태를 저장하지 못했어요. 다시 눌러 주세요.
        </span>
      )}
      {alerts.list.isSuccess && !rows.length && <span style={muted}>해당하는 알림이 없어요.</span>}
      <div
        className="notification-card-grid"
        style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 16 }}
      >
        {rows.map((alert) => (
          <AlertCard key={alert.alertId} alert={alert} alerts={alerts} />
        ))}
        {missingSelected && alerts.detail.data && (
          <AlertCard alert={alerts.detail.data} alerts={alerts} />
        )}
      </div>
      {missingSelected && !alerts.detail.data && (
        <AlertStatus
          enabled={alerts.enabled}
          pending={alerts.detail.isPending}
          error={alerts.detail.isError}
          retry={() => void alerts.detail.refetch()}
        />
      )}
      {(alerts.list.data?.page.totalPages ?? 0) > 1 && (
        <div style={{ display: 'flex', gap: 16 }}>
          <button
            type="button"
            style={alertButton}
            disabled={page === 0}
            onClick={() => setPage((p) => p - 1)}
          >
            이전
          </button>
          <span style={muted}>
            {page + 1} / {alerts.list.data?.page.totalPages}
          </span>
          <button
            type="button"
            style={alertButton}
            disabled={page + 1 >= (alerts.list.data?.page.totalPages ?? 0)}
            onClick={() => setPage((p) => p + 1)}
          >
            다음
          </button>
        </div>
      )}
    </>
  )
}

export function AlertPreview({ onOpen }: { onOpen: (id: string) => void }) {
  const alerts = useAlerts()
  return (
    <>
      <AlertStatus
        enabled={alerts.enabled}
        pending={alerts.list.isPending}
        error={alerts.list.isError}
        retry={() => void alerts.list.refetch()}
      />
      <div className="alert-preview-grid">
        {!alerts.list.isError &&
          alerts.list.data?.content.slice(0, 3).map((a) => (
            <AlertPreviewCard
              key={a.alertId}
              alert={a}
              onOpen={() => {
                alerts.selectAlert(a.alertId)
                onOpen(a.alertId)
              }}
            />
          ))}
      </div>
      {alerts.list.isSuccess && !alerts.list.data.content.length && (
        <span style={muted}>해당하는 알림이 없어요.</span>
      )}
    </>
  )
}
