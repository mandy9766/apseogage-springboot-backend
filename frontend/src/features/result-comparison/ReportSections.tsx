import { Fragment } from 'react'
import type { ReactNode } from 'react'
import { formatManWon } from '../dashboard/format'
import { formatWonDelta } from '@/shared/lib/money'
import type { ComparisonSnapshot } from './model'
import { AnalysisPanels, AnalysisEvidence } from './AnalysisSections'

// Structure and measurements ported from final prototype's SimReport, not ResultScreen.
export function Chapter({
  number,
  title,
  note,
  right,
}: {
  number: string
  title: string
  note?: string
  right?: ReactNode
}) {
  return (
    <div className="rc-chapter">
      <span className="rc-chapter-number">{number}</span>
      <div>
        <h2>{title}</h2>
        {note && <p>{note}</p>}
      </div>
      {right}
    </div>
  )
}

const pending = '현재는 배치를 수정할 수 없어요.'
export function EditButton({ onEdit }: { onEdit?: () => void }) {
  return (
    <button
      type="button"
      className="rc-action"
      disabled={!onEdit}
      onClick={onEdit}
      title={onEdit ? undefined : pending}
    >
      ‹ &nbsp; 배치 다시 하기
    </button>
  )
}

export function ReportIntro({
  data,
  onEdit,
  hideTopEdit,
}: {
  data: ComparisonSnapshot
  onEdit?: () => void
  hideTopEdit?: boolean
}) {
  const r = data.report
  return (
    <header className="rc-intro">
      <div className="rc-verdict-row">
        <span className={`rc-verdict rc-tone-${r?.verdict.tone ?? 'neutral'}`}>
          {r?.verdict.label ?? '결과 요약 없음'}
        </span>
        <span className="rc-context">
          {r ? `${r.policyLabel} · 카드 ${r.cardCount}장 · ` : ''}앞으로 12개월 ·{' '}
          <span>{data.plan.label}</span>
        </span>
        {data.isSample && <span className="rc-sample">샘플 데이터</span>}
        {!hideTopEdit && <EditButton onEdit={onEdit} />}
      </div>
      <h1>{r?.verdict.headline ?? '이 계획이 괜찮은지 아직 확인할 수 없어요'}</h1>
      <p>{r?.verdict.description ?? '분석 결과가 준비되면 이곳에서 확인할 수 있어요.'}</p>
      {data.isSample && (
        <p className="rc-sample-note">
          화면 확인용 샘플이며, 방금 편집한 배치의 계산 결과가 아닙니다.
        </p>
      )}
    </header>
  )
}

export function CashScenes({ data }: { data: ComparisonSnapshot }) {
  const r = data.report,
    s = data.plan.summary
  const scenes = [
    {
      label: '마지막으로 확인한 통장 잔액',
      value: r ? formatManWon(r.currentBalance) : '자료 없음',
      note: r?.currentBalanceObservedAt
        ? `확인한 시각 ${r.currentBalanceObservedAt}`
        : '언제 확인한 잔액인지 알 수 없어, 현재 잔액과 다를 수 있어요',
      tone: '',
    },
    {
      label: s.riskResolution === 'DAILY' ? '가장 빠듯할 때 남을 돈' : '월말에 가장 적게 남을 돈',
      value: formatManWon(s.minimumBalance),
      note:
        s.riskResolution === 'DAILY'
          ? `${s.minimumBalanceAt} · 이날 가장 적게 남을 것으로 예상해요`
          : `${s.minimumBalanceAt} 월말 기준 · 월중에는 더 부족할 수 있어요`,
      tone: 'rc-cash-low',
    },
    {
      label: '1년 뒤 통장에 남을 돈',
      value: formatManWon(data.plan.monthly[11]!.endingBalance),
      note: `카드를 안 할 때 ${formatManWon(data.baseline.monthly[11]!.endingBalance)}`,
      tone: '',
    },
  ]
  return (
    <section className="rc-section">
      <Chapter
        number="01"
        title="시뮬레이션 예측 · 통장은 이렇게 흘러갈 것 같아요"
        note="확정된 미래가 아니라, 고른 카드를 그대로 실행했을 때의 예측값이에요. 실제와 다를 수 있어요."
        right={<span className="rc-prediction-tag">예측값</span>}
      />
      <div className="rc-scenes-grid">
        <section aria-label="잔액 세 장면" className="rc-cash-scenes">
          {scenes.map((scene, i) => (
            <Fragment key={scene.label}>
              {i > 0 && (
                <span className="rc-cash-arrow" aria-hidden="true">
                  →
                </span>
              )}
              <div className={`rc-cash-card ${scene.tone}`}>
                <span>{scene.label}</span>
                <strong>{scene.value}</strong>
                <p>{scene.note}</p>
              </div>
            </Fragment>
          ))}
        </section>
        <section aria-label="운영 유형 적합도" className="rc-fit">
          <div className="rc-fit-title">
            <h3>{r?.policyLabel ?? '운영 유형'}에 맞았나요</h3>
            {!!r?.goalChecks.length && (
              <span className={r.goalChecks.every((c) => c.passed) ? 'df-positive' : 'df-negative'}>
                {r.goalChecks.filter((c) => c.passed).length}/{r.goalChecks.length}
              </span>
            )}
          </div>
          {r?.goalChecks.length ? (
            r.goalChecks.map((c) => (
              <div key={c.label} className="rc-fit-check">
                <span
                  className={c.passed ? 'is-passed' : ''}
                  aria-label={c.passed ? '충족' : '미달'}
                >
                  {c.passed ? '✓' : '·'}
                </span>
                <p>
                  {c.passed ? '충족' : '미충족'} · {c.label}
                </p>
              </div>
            ))
          ) : (
            <p>고른 운영 유형에 맞는지 아직 확인할 수 없어요.</p>
          )}
        </section>
      </div>
      {s.riskResolution === 'MONTHLY' && (
        <p className="rc-pending">월말 자료 기준이므로 월중 자금 부족을 배제할 수 없어요.</p>
      )}
    </section>
  )
}

export function ReportCauses({
  data,
  onRetryAnalysis,
  analysisRefreshState,
}: {
  data: ComparisonSnapshot
  onRetryAnalysis?: () => void
  analysisRefreshState?: 'loading' | 'error'
}) {
  const r = data.report,
    items = r?.contributions
  // Relative bar widths are drawing geometry, not contribution calculation.
  const scale = Math.max(1, ...(items ?? []).map((c) => Math.abs(c.amount)))
  return (
    <section className="rc-section">
      <Chapter number="03" title="왜 이렇게 됐고, 어떻게 개선하면 좋을까?" />
      {analysisRefreshState && (
        <div
          className="rc-analysis-refresh"
          role={analysisRefreshState === 'loading' ? 'status' : 'alert'}
        >
          <p>
            {analysisRefreshState === 'loading'
              ? '분석을 다시 불러오고 있어요. 기존 계산 결과는 유지돼요.'
              : '분석을 다시 불러오지 못했어요. 기존 계산 결과를 표시하고 있어요.'}
          </p>
          {analysisRefreshState === 'error' && (
            <button type="button" className="rc-action" onClick={onRetryAnalysis}>
              분석 조회 재시도
            </button>
          )}
        </div>
      )}
      <AnalysisPanels data={data} onRetryAnalysis={onRetryAnalysis} />
      <section className="rc-contributions" aria-label="카드별 영향">
        <div className="rc-contribution-heading">
          <div>
            <h3>어느 카드 때문에 이렇게 됐나</h3>
            <p>
              왼쪽은 돈이 줄어드는 영향, 오른쪽은 늘어나는 영향이에요. 카드에 입력한 비용과
              매출에 따라 함께 바뀌는 비용도 반영했어요.
            </p>
          </div>
          <div>
            <span>계획으로 달라지는 돈 · 1년 합계</span>
            <strong
              className={
                r?.contributionTotal == null || r.contributionTotal === 0
                  ? ''
                  : r.contributionTotal < 0
                    ? 'df-negative'
                    : 'df-positive'
              }
            >
              {r?.contributionTotal != null
                ? formatManWon(r.contributionTotal, true)
                : '합계 확인 불가'}
            </strong>
          </div>
        </div>
        {items?.length ? (
          items.map((c) => (
            <div className="rc-contribution-row" key={c.name}>
              <span className="rc-contribution-icon" aria-hidden="true">
                ↗
              </span>
              <b>{c.name}</b>
              <div className="rc-diverging" aria-hidden="true">
                <span>
                  {c.amount < 0 && (
                    <i style={{ width: `${(Math.abs(c.amount) / scale) * 100}%` }} />
                  )}
                </span>
                <span>
                  {c.amount > 0 && <i style={{ width: `${(c.amount / scale) * 100}%` }} />}
                </span>
              </div>
              <strong
                className={c.amount === 0 ? '' : c.amount < 0 ? 'df-negative' : 'df-positive'}
                title={formatWonDelta(c.amount)}
              >
                {formatManWon(c.amount, true)}
              </strong>
              <small>{c.note}</small>
            </div>
          ))
        ) : (
          <p className="rc-pending">
            {items
              ? '이 결과에는 카드별 영향 항목이 없어요.'
              : '카드별로 얼마나 달라지는지 아직 확인할 수 없어요.'}
          </p>
        )}
      </section>
    </section>
  )
}

export function ReportActions({
  data,
  onEdit,
  onRetryAnalysis,
  onSave,
}: {
  data: ComparisonSnapshot
  onEdit?: () => void
  onRetryAnalysis?: () => void
  onSave?: () => void
}) {
  return (
    <footer className="rc-report-footer">
      <div>
        <h3>이 결과는 무엇을 바탕으로 했나요?</h3>
        <p>
          시작 월 {data.plan.basis.baseMonth} · {data.report?.cardCount ?? '확인 중'}장의 카드 ·{' '}
          {data.report?.policyLabel ?? '운영 유형 확인 중'}
        </p>
        <p id="report-action-note">
          {onSave ? '저장 창에서 계획 이름과 저장 가능 여부를 확인해요. ' : '현재는 계획을 저장할 수 없어요. '}
          {data.isSample && '현재 화면은 샘플 결과이며 실제 저장되지 않아요.'}
        </p>
        <AnalysisEvidence data={data} onRetryAnalysis={onRetryAnalysis} />
      </div>
      <div className="rc-footer-actions">
        <EditButton onEdit={onEdit} />
        <button
          className="rc-action rc-primary"
          type="button"
          disabled={!onSave}
          onClick={onSave}
          aria-describedby="report-action-note"
        >
          이 계획을 목표로 저장 &nbsp; ›
        </button>
      </div>
    </footer>
  )
}
