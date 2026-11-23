import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { formatWon } from '@/shared/lib/money'
import { manwon } from '@/features/twin/model'
import { monthAt } from '../dashboard/model'
import { ResultReport } from '../result-comparison/ResultReport'
import type { ComparisonLoader } from '../result-comparison/model'
import { PlanDialog } from './PlanDialog'
import { PlanManagement } from './PlanManagement'
import { mergeManagementSnapshot, type ManagementConnection } from './management'
import { SavedPlanReevaluation, type ReevaluationConnection } from './SavedPlanReevaluation'
import { comparable, validateHistory } from './model'
import type {
  ActivatePlan,
  Evaluation,
  HistoryLoader,
  HistoryPlan,
  HistorySnapshot,
  Scope,
} from './model'
import './history.css'

interface Props extends Scope {
  /** Read-only example list with local schedule details. */
  exampleList?: boolean
  load: HistoryLoader
  onOpenResult?: (resultId: string) => void
  loadResult?: ComparisonLoader
  activate?: ActivatePlan
  onNew?: () => void
  reevaluation?: ReevaluationConnection
  reevaluationView?: (plan: HistoryPlan, onReload: () => void) => ReactNode
  management?: ManagementConnection
}
const statusLabel = {
  ACTIVE: '목표 계획',
  SAVED: '저장한 계획',
  DRAFT: '작성 중',
  ARCHIVED: '보관된 계획',
}
const seasonLabel = (baseMonth: string) =>
  `${baseMonth.slice(0, 4)} ${Number(baseMonth.slice(5)) <= 6 ? '상반기' : '하반기'}`
const monthLabel = (month: string) => `${Number(month.slice(5))}월`
const periodLabel = (baseMonth: string) =>
  `${baseMonth.replace('-', '.')} ~ ${monthAt(baseMonth, 11).replace('-', '.')}`
const timeLabel = (value: string | null) =>
  value === null
    ? '계산 시각 미제공'
    : new Intl.DateTimeFormat('ko-KR', {
        timeZone: 'Asia/Seoul',
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hour12: false,
      }).format(new Date(value))
/** 만원 정수로 반올림해 적는다 ("3,081.9966만원" → "3,082만원"). 정확한 원 단위는 {@link exact} 로 title 에 둔다. */
const money = (value?: number | null, signed = false) =>
  value == null ? '—' : (signed && value > 0 ? '+' : '') + manwon(value)
const exact = (value?: number | null) => (value == null ? undefined : formatWon(value))
const minimumNote = (evaluation: Evaluation | null) =>
  !evaluation
    ? '아직 다시 계산하지 않았어요'
    : `${evaluation.minimumBalanceAt.replaceAll('-', '.')} · ${evaluation.riskResolution === 'MONTHLY' ? '월말 중 가장 적게 남는 돈' : '가장 적게 남는 날'}`

export function HistoryScreen(props: Props) {
  const { businessId, storeId, load } = props
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState<{
    key: string
    load: HistoryLoader
    attempt: number
    data?: HistorySnapshot
    error?: boolean
  }>()
  const key = JSON.stringify([
    businessId,
    storeId,
    props.management?.userId,
    props.reevaluation?.userId,
  ])
  useEffect(() => {
    const controller = new AbortController()
    Promise.resolve()
      .then(() =>
        load({
          businessId,
          storeId,
          signal: controller.signal,
        }),
      )
      .then((data) => {
        if (controller.signal.aborted) return
        validateHistory(data, { businessId, storeId })
        setState({ key, load, attempt, data })
      })
      .catch(() => {
        if (!controller.signal.aborted) setState({ key, load, attempt, error: true })
      })
    return () => controller.abort()
  }, [businessId, storeId, load, attempt, key])
  if (!state || state.key !== key || state.load !== props.load || state.attempt !== attempt)
    return (
      <div className="sh-state" role="status">
        저장한 계획을 불러오고 있어요.
      </div>
    )
  if (state.error || !state.data)
    return (
      <div className="sh-state" role="alert">
        <h2>계획을 불러오지 못했어요</h2>
        <p>연결 상태 또는 저장된 정보를 확인할 수 없어요.</p>
        <button className="sh-btn" onClick={() => setAttempt((v) => v + 1)}>
          다시 불러오기
        </button>
      </div>
    )
  return (
    <HistoryContent
      key={key + ':' + attempt}
      {...props}
      initial={state.data}
      onReload={() => setAttempt((v) => v + 1)}
    />
  )
}

function HistoryContent({
  initial,
  businessId,
  storeId,
  load,
  loadResult,
  onOpenResult,
  activate,
  onNew,
  onReload,
  reevaluation,
  reevaluationView,
  management,
  exampleList = false,
}: Props & { initial: HistorySnapshot; onReload: () => void }) {
  const [data, setData] = useState(initial)
  const [selectedId, setSelectedId] = useState(
    exampleList
      ? undefined
      : (
          initial.plans.find((p) => p.status === 'ACTIVE') ??
          [...initial.plans].sort((a, b) => Date.parse(b.savedAt) - Date.parse(a.savedAt))[0]
        )?.scenarioId,
  )
  const [season, setSeason] = useState('전체')
  const [cardId, setCardId] = useState<string | null>(null)
  const [report, setReport] = useState<{ resultId: string; name: string; when: string } | null>(
    null,
  )
  const [confirm, setConfirm] = useState(false)
  const [busy, setBusy] = useState(false)
  const [activationError, setActivationError] = useState(false)
  const [notice, setNotice] = useState('')
  const updateReevaluation = useCallback((updated: HistoryPlan) => {
    setData((previous) => ({
      ...previous,
      plans: previous.plans.map((p) =>
        p.scenarioId === updated.scenarioId &&
        p.scenarioVersion === updated.scenarioVersion &&
        p.status === 'SAVED' &&
        p.saved?.resultId === updated.saved?.resultId
          ? { ...p, latest: updated.latest, stale: updated.stale }
          : p,
      ),
    }))
  }, [])
  const lock = useRef(false)
  const controller = useRef<AbortController | null>(null)
  useEffect(() => () => controller.current?.abort(), [])
  const plans = [...data.plans].sort((a, b) => Date.parse(b.savedAt) - Date.parse(a.savedAt))
  const seasons = ['전체', ...new Set(plans.map((plan) => seasonLabel(plan.baseMonth)))]
  const visiblePlans =
    season === '전체' ? plans : plans.filter((plan) => seasonLabel(plan.baseMonth) === season)
  const current =
    plans.find((p) => p.scenarioId === selectedId) ?? (exampleList ? undefined : plans[0])
  const select = (id: string) => {
    setSelectedId(id)
    setCardId(null)
    setConfirm(false)
    setActivationError(false)
    setNotice('')
  }
  const openReport = (evaluation: Evaluation | null, kind: string) => {
    if (evaluation && onOpenResult) {
      onOpenResult(evaluation.resultId)
      return
    }
    if (evaluation && current)
      setReport({
        resultId: evaluation.resultId,
        name: current.name,
        when: `${kind} · ${timeLabel(evaluation.evaluatedAt)}`,
      })
  }
  async function activateCurrent() {
    if (
      !current ||
      !activate ||
      data.isSample ||
      current.status !== 'SAVED' ||
      current.stale ||
      lock.current
    )
      return
    const requested = current
    lock.current = true
    setBusy(true)
    setActivationError(false)
    const abort = new AbortController()
    controller.current = abort
    try {
      const receipt = await activate({
        businessId,
        storeId,
        scenarioId: requested.scenarioId,
        scenarioVersion: requested.scenarioVersion,
      })
      if (abort.signal.aborted) return
      if (receipt.scenarioId !== requested.scenarioId || receipt.status !== 'ACTIVE')
        throw new Error('Activation mismatch')
      const next = await load({ businessId, storeId, signal: abort.signal })
      if (abort.signal.aborted) return
      validateHistory(next, { businessId, storeId })
      if (
        next.isSample ||
        !next.plans.some((p) => p.scenarioId === requested.scenarioId && p.status === 'ACTIVE')
      )
        throw new Error('Activation not confirmed')
      setData(next)
      setConfirm(false)
      setNotice('목표 계획을 변경했어요.')
    } catch {
      if (!abort.signal.aborted) setActivationError(true)
    } finally {
      lock.current = false
      if (!abort.signal.aborted) setBusy(false)
    }
  }
  if (data.plans.length === 0)
    return (
      <section className="sh-state">
        <div className="sh-empty-icon" aria-hidden="true">
          ▤
        </div>
        <h1>
          {data.unavailablePlans
            ? '저장한 계획의 근거 확인이 필요해요'
            : '아직 저장한 계획이 없어요'}
        </h1>
        {!!data.unavailablePlans && (
          <p role="alert">
            저장 근거를 확인할 수 없는 계획 {data.unavailablePlans}개가 있어요. 기존 자료는 보존되어
            있지만 결과 조회·목표 변경·재평가는 할 수 없어요.
          </p>
        )}
        <p>
          카드를 배치하고 시뮬레이션을 돌린 뒤,
          <br />
          다시 보고 싶은 계획을 저장해 보세요.
        </p>
        <button className="sh-btn sh-primary" disabled={!onNew} onClick={onNew}>
          새 시뮬레이션 시작하기
        </button>
      </section>
    )
  const delta =
    current && comparable(current)
      ? current.storedMinimumDelta !== undefined
        ? current.storedMinimumDelta
        : current.latest!.minimumBalance - current.saved!.minimumBalance
      : null
  const activateReason = data.isSample
    ? '샘플에서는 목표 계획을 변경하지 않아요.'
    : !activate
      ? '목표 계획 변경 기능이 아직 연결되지 않았어요.'
      : current?.stale
        ? '최근 데이터로 다시 계산한 뒤 선택해 주세요.'
        : current?.status !== 'SAVED'
          ? '저장한 계획을 선택해 주세요.'
          : ''
  return (
    <div className="sh-history">
      {!exampleList && (
        <header className="sh-heading">
          <div>
            <h1>시뮬레이션 히스토리</h1>
            <p>저장한 계획을 모아 보고, 지금의 계산 결과와 비교해요.</p>
          </div>
          <button className="sh-btn sh-primary" onClick={onNew} disabled={!onNew}>
            새 계획 만들기 <span aria-hidden="true">›</span>
          </button>
        </header>
      )}
      {data.isSample && !exampleList && (
        <p className="sh-sample" role="note">
          <span className="sh-sample-label">샘플</span> 실제 저장한 계획이 아니며, 저장·목표
          변경·계획 관리는 실행되지 않아요.
        </p>
      )}
      {notice && <p role="status">{notice}</p>}
      {!!data.unavailablePlans && (
        <p role="alert">
          저장 근거를 확인할 수 없는 계획 {data.unavailablePlans}개가 있어요. 해당 계획의 결과
          조회·목표 변경·재평가는 할 수 없어요. 확인된 계획만 아래에 표시해요.
        </p>
      )}
      {current && (
        <section className="sh-detail" aria-label="선택한 계획">
          <header className="sh-detail-heading">
            <div>
              <div className="sh-plan-meta">
                <span className={current.status === 'ACTIVE' ? 'sh-active' : ''}>
                  <i aria-hidden="true" />{' '}
                  {current.status === 'ACTIVE'
                    ? '지금 목표로 삼은 계획'
                    : statusLabel[current.status]}
                </span>
                <span>
                  {periodLabel(current.baseMonth)} · {current.policyLabel}
                </span>
              </div>
              <h2>{current.name}</h2>
            </div>
            {!exampleList && (
              <div className="sh-actions">
                <PlanManagement
                  key={JSON.stringify([management?.userId, current.scenarioId])}
                  plan={current}
                  snapshot={data}
                  connection={management}
                  load={load}
                  onUpdated={(next, message) => {
                    setData((previous) => mergeManagementSnapshot(previous, next))
                    setSelectedId(
                      (
                        next.plans.find((p) => p.scenarioId === current.scenarioId) ??
                        next.plans.find((p) => p.status === 'ACTIVE') ??
                        [...next.plans].sort(
                          (a, b) => Date.parse(b.savedAt) - Date.parse(a.savedAt),
                        )[0]
                      )?.scenarioId,
                    )
                    setNotice(message)
                  }}
                />
                {current.status === 'ACTIVE' ? (
                  <span className="sh-applied">
                    <span aria-hidden="true">✓</span> 현재 적용 중
                  </span>
                ) : (
                  <button
                    className="sh-btn sh-primary"
                    disabled={!!activateReason || busy}
                    title={activateReason}
                    onClick={() => setConfirm(true)}
                  >
                    이 계획을 목표로
                  </button>
                )}
                <button
                  className="sh-btn"
                  disabled={!current.saved || (!loadResult && !onOpenResult)}
                  onClick={() => openReport(current.saved, '저장 당시 결과')}
                >
                  리포트 상세보기 ↗
                </button>
              </div>
            )}
          </header>
          <div className="sh-metrics">
            <Metric
              label="저장할 때 예측"
              value={money(current.saved?.minimumBalance)}
              title={exact(current.saved?.minimumBalance)}
              note={current.saved ? minimumNote(current.saved) : '아직 계산 결과가 없어요'}
            />
            <Metric
              label="최근 다시 계산한 결과"
              value={money(current.latest?.minimumBalance)}
              title={exact(current.latest?.minimumBalance)}
              note={minimumNote(current.latest)}
            />
            <Metric
              label="달라진 만큼"
              value={money(delta, true)}
              title={exact(delta)}
              note={delta == null ? '같은 기준의 최근 결과가 필요해요' : '가장 적게 남는 돈의 변화'}
              negative={delta != null && delta < 0}
              positive={delta != null && delta > 0}
            />
            <Metric
              label="계획 기간 끝에 남을 돈"
              value={money((current.latest ?? current.saved)?.endingBalance)}
              title={exact((current.latest ?? current.saved)?.endingBalance)}
              note={
                (current.latest ?? current.saved)
                  ? `${monthAt((current.latest ?? current.saved)!.baseMonth, 11).replace('-', '.')} · ${current.latest ? '최근 계산' : '저장 당시'} 예측`
                  : '아직 계산 결과가 없어요'
              }
            />
          </div>
          <div className="sh-evaluation-note">
            <div>
              <span>저장 {timeLabel(current.savedAt)}</span>
              {current.latest && <span>최근 계산 {timeLabel(current.latest.evaluatedAt)}</span>}
            </div>
            {current.latest && !exampleList && (
              <button
                className="sh-link"
                disabled={!loadResult && !onOpenResult}
                onClick={() => openReport(current.latest, '최근 계산 결과')}
              >
                최근 결과 보기 ↗
              </button>
            )}
          </div>
          <ExecutionSchedule
            plan={current}
            selected={cardId}
            onSelect={(id) => setCardId(cardId === id ? null : id)}
          />
          {!exampleList &&
            (reevaluationView ? (
              reevaluationView(current, onReload)
            ) : (
              <SavedPlanReevaluation
                key={JSON.stringify([
                  reevaluation?.userId,
                  businessId,
                  storeId,
                  current.scenarioId,
                  current.scenarioVersion,
                  current.status,
                  current.saved,
                ])}
                plan={current}
                isSample={data.isSample}
                businessId={businessId}
                storeId={storeId}
                load={load}
                connection={reevaluation}
                onUpdated={updateReevaluation}
              />
            ))}
        </section>
      )}
      <section className="sh-list" aria-label="저장 계획 목록">
        <header>
          <h2>
            시뮬레이션 히스토리 <span>{visiblePlans.length}개</span>
          </h2>
          <div className="sh-season-filters">
            {seasons.map((value) => (
              <button
                type="button"
                key={value}
                aria-pressed={season === value}
                onClick={() => setSeason(value)}
              >
                {value}
              </button>
            ))}
          </div>
        </header>
        <div
          className="sh-table-scroll"
          role="region"
          aria-label="저장 계획 목록 스크롤"
          tabIndex={0}
        >
          <div className="sh-list-head">
            <span>계획 · 무엇을 하는 계획인지</span>
            <span>카드 흐름</span>
            <span>저장할 때</span>
            <span className="sh-latest-heading">최근 계산</span>
            <span>달라진 만큼</span>
            <span>재계산</span>
          </div>
          {visiblePlans.map((plan) => (
            <button
              key={plan.scenarioId}
              className={`sh-list-row ${plan.scenarioId === current?.scenarioId ? 'sh-row-selected' : ''}`}
              aria-label={`계획 선택: ${plan.name} · ${statusLabel[plan.status]}`}
              aria-pressed={plan.scenarioId === current?.scenarioId}
              onClick={() => select(plan.scenarioId)}
            >
              <span className="sh-list-name">
                <span className="sh-list-title">
                  <strong>{plan.name}</strong>
                  <span className={`sh-status sh-status-${plan.status.toLowerCase()}`}>
                    {statusLabel[plan.status]}
                  </span>
                </span>
                <small title={plan.cards.map((card) => card.title).join(' · ')}>
                  {plan.cards.map((card) => card.title).join(' · ') || '아직 담은 카드가 없어요'}
                </small>
              </span>
              <span
                className="sh-mini-timeline"
                aria-label={`${periodLabel(plan.baseMonth)} · 카드 ${plan.cards.length}장`}
              >
                <span className="sh-visually-hidden">
                  {periodLabel(plan.baseMonth)} · 카드 {plan.cards.length}장
                </span>
                {plan.cards.map((card, row) => (
                  <span key={card.cardId} className="sh-mini-track">
                    {Array.from({ length: 12 }, (_, column) => monthAt(plan.baseMonth, column)).map(
                      (month) => (
                        <i
                          key={month}
                          style={{
                            background: card.executionMonths.includes(month)
                              ? row % 2
                                ? 'var(--ink-300)'
                                : 'var(--ink-900)'
                              : undefined,
                          }}
                        />
                      ),
                    )}
                  </span>
                ))}
              </span>
              <span className="sh-saved-number" title={exact(plan.saved?.minimumBalance)}>
                {money(plan.saved?.minimumBalance)}
              </span>
              <span className="sh-latest-number" title={exact(plan.latest?.minimumBalance)}>
                {money(plan.latest?.minimumBalance)}
              </span>
              <span
                className={
                  comparable(plan)
                    ? plan.latest!.minimumBalance < plan.saved!.minimumBalance
                      ? 'sh-negative'
                      : plan.latest!.minimumBalance > plan.saved!.minimumBalance
                        ? 'sh-positive'
                        : ''
                    : 'sh-muted-number'
                }
              >
                {money(
                  comparable(plan)
                    ? plan.storedMinimumDelta !== undefined
                      ? plan.storedMinimumDelta
                      : plan.latest!.minimumBalance - plan.saved!.minimumBalance
                    : null,
                  true,
                )}
              </span>
              <span
                className="sh-list-time"
                title={
                  plan.latest ? timeLabel(plan.latest.evaluatedAt) : '아직 다시 계산하지 않았어요'
                }
              >
                {plan.latest ? (
                  <time dateTime={plan.latest.evaluatedAt ?? undefined}>
                    {plan.latest.evaluatedAt
                      ? new Intl.DateTimeFormat('ko-KR', {
                          timeZone: 'Asia/Seoul',
                          month: 'numeric',
                          day: 'numeric',
                        }).format(new Date(plan.latest.evaluatedAt))
                      : '계산 시각 미제공'}
                  </time>
                ) : (
                  '—'
                )}
                <span aria-hidden="true" className="sh-row-arrow">
                  ›
                </span>
              </span>
            </button>
          ))}
        </div>
        <p className="sh-list-foot">
          금액은 계획 기간 중 가장 적게 남을 것으로 예상한 돈이에요. 일별·월말 기준은 상세에서
          확인할 수 있어요.
        </p>
      </section>
      {report && (
        <PlanDialog
          open
          onClose={() => setReport(null)}
          title={report.name}
          description={report.when}
          wide
        >
          {loadResult && (
            <ResultReport
              businessId={businessId}
              storeId={storeId}
              resultId={report.resultId}
              load={loadResult}
              hideTopEdit
            />
          )}
        </PlanDialog>
      )}
      {confirm && current && (
        <PlanDialog
          open
          onClose={() => setConfirm(false)}
          title="목표 계획을 바꿀까요?"
          description={current.name}
          busy={busy}
        >
          <p>현재 목표 계획은 저장한 계획으로 남고, 선택한 계획이 새 목표가 돼요.</p>
          <p>새 목표 계획만 자동 재계산 대상이 돼요. 저장된 과거 결과는 지워지지 않아요.</p>
          {activationError && (
            <p role="alert">
              변경 결과를 확인하지 못했어요. 계획 목록을 새로 불러와 현재 목표를 확인해 주세요.
            </p>
          )}
          <div className="sh-dialog-actions">
            <button className="sh-btn" disabled={busy} onClick={() => setConfirm(false)}>
              취소
            </button>
            {activationError && (
              <button className="sh-btn sh-primary" onClick={onReload}>
                계획 목록 새로 불러오기
              </button>
            )}
            <button
              className="sh-btn sh-primary"
              disabled={busy || !!activateReason || activationError}
              onClick={() => void activateCurrent()}
            >
              {busy ? '변경 확인 중…' : '목표 계획으로 선택'}
            </button>
          </div>
        </PlanDialog>
      )}
    </div>
  )
}

function Metric({
  label,
  value,
  note,
  negative = false,
  positive = false,
  title,
}: {
  label: string
  value: string
  note: string
  negative?: boolean
  positive?: boolean
  title?: string
}) {
  return (
    <div>
      <span>{label}</span>
      <strong className={negative ? 'sh-negative' : positive ? 'sh-positive' : ''} title={title}>
        {value}
      </strong>
      <small>{note}</small>
    </div>
  )
}
function ExecutionSchedule({
  plan,
  selected,
  onSelect,
}: {
  plan: HistoryPlan
  selected: string | null
  onSelect: (id: string) => void
}) {
  const months = Array.from({ length: 12 }, (_, i) => monthAt(plan.baseMonth, i))
  const lowMonth = (plan.latest ?? plan.saved)?.minimumBalanceAt.slice(0, 7)
  const chosen = plan.cards.find((card) => card.cardId === selected)
  // 완료 사실 생산자가 없으면 completed 는 null 이다 (scn.md cardTimeline). 그때는 완료를
  // 추정하지 않고 일정 그대로(반복·예정) 부른다 — "완료 여부 미확인" 을 모든 카드에 달지 않는다.
  const status = (card: HistoryPlan['cards'][number]) =>
    card.executionMonths.length > 1 ? '반복' : card.completed === true ? '실행함' : '예정'
  // 금액을 모르면 자리표시("—") 없이 빼고 잇는다.
  const facts = (card: HistoryPlan['cards'][number]) =>
    [card.amount == null ? null : money(card.amount, true), status(card)]
      .filter(Boolean)
      .join(' · ')
  return (
    <section className="sh-schedule" aria-label="실행 일정">
      <header className="sh-schedule-heading">
        <h3>카드 흐름</h3>
        <span>카드를 누르면 자세히 볼 수 있어요</span>
      </header>
      <div className="sh-timeline-scroll">
        <div className="sh-timeline-axis" role="group" aria-label="12개월 실행 축">
          {months.map((month) => (
            <time
              key={month}
              dateTime={month}
              title={month}
              className={month === lowMonth ? 'sh-timeline-low' : undefined}
            >
              {monthLabel(month)}
            </time>
          ))}
        </div>
        {plan.cards.every((card) => !card.executionMonths.length) ? (
          <p className="sh-schedule-empty">아직 배치된 카드가 없어요.</p>
        ) : (
          <div className="sh-timeline">
            {plan.cards.map((card, row) => (
              <span
                key={card.cardId}
                aria-hidden="true"
                className="sh-timeline-track"
                style={{ gridRow: row + 1 }}
              />
            ))}
            {months.map((month, column) => {
              const cards = plan.cards.filter((card) => card.executionMonths.includes(month))
              if (!cards.length) return null
              return (
                <div
                  key={month}
                  className="sh-timeline-month"
                  role="group"
                  aria-label={`${month.slice(0, 4)}년 ${monthLabel(month)} 실행`}
                >
                  {cards.map((card) => {
                    const row = plan.cards.indexOf(card)
                    const label = `${month.slice(0, 4)}년 ${monthLabel(month)} ${card.title} · ${facts(card)}`
                    const start = !card.executionMonths.includes(months[column - 1] ?? '')
                    return (
                      <button
                        key={card.cardId}
                        type="button"
                        className="sh-timeline-bar"
                        style={{
                          gridColumn: column + 1,
                          gridRow: row + 1,
                          zIndex: start ? 2 : 1,
                          background:
                            selected === card.cardId
                              ? 'var(--brand)'
                              : row % 2
                                ? 'var(--ink-300)'
                                : 'var(--ink-900)',
                        }}
                        aria-label={label}
                        title={label}
                        aria-pressed={selected === card.cardId}
                        onClick={() => onSelect(card.cardId)}
                      >
                        <span className={start ? undefined : 'sh-visually-hidden'}>
                          {card.title}
                        </span>
                        <span className="sh-visually-hidden">
                          {card.amount != null && `${money(card.amount, true)} · `}
                          <span>{status(card)}</span>
                          {card.completed !== null &&
                            card.executionMonths.length > 1 &&
                            ` ${card.executionMonths.filter((m) => m <= month).length}/${card.executionMonths.length}회`}
                        </span>
                      </button>
                    )
                  })}
                </div>
              )
            })}
          </div>
        )}
      </div>
      <div className="sh-decision-cards">
        {plan.cards
          .filter((card) => card.executionMonths.length > 0)
          .map((card) => (
            <button
              key={card.cardId}
              type="button"
              className="sh-decision-card"
              aria-label={`카드 상세: ${card.title}`}
              aria-pressed={selected === card.cardId}
              data-completed={
                (card.executionMonths.length === 1 && card.completed === true) || undefined
              }
              onClick={() => onSelect(card.cardId)}
            >
              <span className="sh-decision-meta">
                <b>{status(card)}</b>
                <span>{[...card.executionMonths].sort().map(monthLabel).join(' · ')}</span>
              </span>
              <strong>{card.title}</strong>
              {card.amount != null && (
                <span
                  className={card.amount < 0 ? 'sh-negative' : 'sh-positive'}
                  title={exact(card.amount)}
                >
                  {money(card.amount, true)}
                </span>
              )}
            </button>
          ))}
      </div>
      {chosen && (
        <p className="sh-timeline-detail" role="status">
          <strong>{chosen.title}</strong> · {facts(chosen)}
          {chosen.executionMonths.length > 1 && ' · 회차별 완료 여부는 아직 제공되지 않아요.'}
        </p>
      )}
    </section>
  )
}
