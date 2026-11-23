import { useState, type ReactNode } from 'react'
import { ApiError } from '@/shared/api'
import { analysisDateLabel, money, twinScopeKey } from './model'
import { TwinAssumptionsDialog } from './TwinAssumptionsDialog'
import { useTwin } from './useTwin'
import styles from './twin.module.css'
import { DiagnosticCostChart } from './DiagnosticCostChart'
import { categoryLabels } from '@/features/transaction-review/model'

function FrozenProvenance({ state }: { state: ReturnType<typeof useTwin> }) {
  if (!state.data) return null
  const origin = state.data.baseline.forecastBasis?.dataProvenance
  // OQ-060: 시드(testDataBased) 여부는 화면에 적지 않는다. 버전·해시가 확인된 출처다.
  const label = !origin || origin.kinds.includes('UNKNOWN') ? '출처 미확인 자료' : '확인된 자료 출처'
  return <p className={styles.note}>{label}</p>
}

export function TwinNotice({ state, compact = false }: { state: ReturnType<typeof useTwin>; compact?: boolean }) {
  if (state.error instanceof ApiError && state.error.status === 404 && state.error.body.code === 'TWIN_NOT_FOUND')
    return (
      <div role="status" className={styles.note}>
        아직 생성된 분석 자료가 없어요. 자료 연결 후 분석을 시작해 주세요.{' '}
        <a className={styles.retry} href="#connect">자료 연결·분석 준비하기</a>{' '}
        <button className={styles.retry} onClick={state.refresh}>다시 불러오기</button>
      </div>
    )
  if (state.error)
    return (
      <div role="alert" className={styles.note}>
        {compact ? '분석 자료를 불러오지 못했어요.' : '분석 자료를 불러오지 못했어요. 로그인과 가게 선택을 확인해 주세요.'}{' '}
        <button className={styles.retry} onClick={state.refresh}>
          다시 불러오기
        </button>
      </div>
    )
  if (state.loading)
    return (
      <p role="status" className={styles.note}>
        분석 자료를 확인하고 있어요.
      </p>
    )
  if (!state.scope && !compact) return <p className={styles.note}>로그인하고 분석할 가게를 선택해 주세요.</p>
  /**
   * 낡은 버전에 고정돼 있으면 그 사실을 글로 말한다 (FR-TWIN-003 · FR-TWIN-011).
   *
   * 분석 결과를 그 버전으로 보여주려고 박아둔 고정이 그대로 남으면, 최신이 올라간 뒤에도
   * 그 탭은 계속 낡은 숫자를 보여준다. 2026-09-22 운영에서 Twin 6 에 고정된 채 최신이 8 이
   * 되어, 가정을 확인해도 화면이 계속 "확인하라" 로 되돌아갔다 —
   * Spec `docs/specs/2026-09-22-stale-twin-version-recovery.md`.
   *
   * **숫자가 틀린 것이 아니라 어느 시점의 숫자인지 말하지 않은 것이 문제였다.**
   *
   * 최신 버전 번호는 함께 보여주지 않는다. 고정된 동안 `twins/current` 를 부르지 않는 것이
   * 이 기능의 계약이라, 번호를 알려면 그 계약을 깨야 한다. **어느 버전을 보고 있는지와
   * 빠져나올 길**만 있으면 사용자가 갇히지 않는다.
   */
  if (state.pinnedVersion !== undefined) {
    // 버전 번호(Twin N)는 사장님 말이 아니다. 그 분석의 기준 날짜로 말한다 (OQ-060).
    const date = analysisDateLabel(state.data?.twin.asOf)
    return (
      <p role="status" className={styles.note}>
        {date ? `${date} 분석 기준이에요.` : '이전 분석 기준이에요.'}{' '}
        <button className={styles.retry} onClick={state.viewLatestVersion}>
          최신 기준으로 보기
        </button>
      </p>
    )
  }
  return null
}
export function TwinSection({
  title,
  note,
  children,
  right,
}: {
  title?: string
  note?: string
  children: ReactNode
  right?: ReactNode
}) {
  return (
    <section className={styles.section}>
      <div style={{ display: 'flex', alignItems: 'baseline', gap: 12 }}>
        <div style={{ flex: 1 }}>
          {title && <h2 className={styles.title}>{title}</h2>}
          {note && <p className={styles.note}>{note}</p>}
        </div>
        {right}
      </div>
      {children}
    </section>
  )
}
export function TwinMoreLink({ children, onClick }: { children: ReactNode; onClick?: () => void }) {
  return (
    <button className={styles.moreLink} onClick={onClick} disabled={!onClick}>
      {children}
      <span aria-hidden="true">›</span>
    </button>
  )
}
export function SimulationButton({
  ready,
  onClick,
  label = '시뮬레이션 돌려보기',
}: {
  ready: boolean
  onClick?: () => void
  label?: string
}) {
  return (
    <button
      className={styles.button}
      disabled={!ready || !onClick}
      onClick={onClick}
      title={!ready ? '비용·정산·지급 일정과 현금 예상 자료가 더 필요해요.' : undefined}
    >
      {label}
    </button>
  )
}
export function RevenueForecast({ state }: { state: ReturnType<typeof useTwin> }) {
  return (
    <details className={styles.section}>
      <summary>12개월 예상 매출과 자료 범위</summary>
      <p className={styles.note}>
        매출 전망은 실제 입금이나 순현금흐름이 아니에요. 현금 예상은 확인한 비용·정산·지급 조건을
        사용하며, 관측 자료의 완전성과 계산 가능 여부는 별개예요.
      </p>
      <FrozenProvenance state={state} />
      {state.data ? (
        <div className={styles.scroll}>
          <table className={styles.table}>
            <thead>
              <tr>
                <th>예상 월</th>
                <th>예상 매출</th>
                <th>예상 비용</th>
                <th>예상 순현금흐름</th>
              </tr>
            </thead>
            <tbody>
              {state.data.baseline.monthly!.map((row) => (
                <tr key={row.month}>
                  <td>{row.month}</td>
                  <td>{money(row.revenue)}</td>
                  <td>{money(row.cost)}</td>
                  <td>{money(row.netCashFlow)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className={styles.note}>자료 부족</p>
      )}
    </details>
  )
}
export function TwinCalculationState({ state }: { state: ReturnType<typeof useTwin> }) {
  const [editing, setEditing] = useState(false)
  const calculation = state.data?.baseline.calculation
  const pending = calculation?.status === 'PENDING' || calculation?.status === 'RUNNING'
  return (
    <div className={styles.calculationTools}>
      {state.data && (
        <>
          <FrozenProvenance state={state} />
          <details className={styles.calculationDetails}>
            <summary>계산 상태·자료 범위</summary>
          <p role="status" className={styles.note}>
            {state.calculationReconciling
              ? '계산 결과 확인 중'
              : pending
                ? '계산 중'
                : calculation?.status === 'FAILED'
                  ? '계산을 완료하지 못했어요'
                  : state.simulationReady
                    ? '계산 준비 완료'
                    : '자료·가정 확인 필요'}
          </p>
          <p className={styles.note}>
            월별 입력 {state.data.baseline.readiness?.monthly ? '준비됨' : '확인 필요'} · 일별 입력{' '}
            {state.data.baseline.readiness?.daily ? '준비됨' : '확인 필요'} · 관측 품질{' '}
            {state.data.twin.availability}
          </p>
          {(state.data.baseline.readiness?.limitations ?? []).length > 0 && (
            <details>
              <summary>계산 제한 사유</summary>
              {state.data.baseline.readiness!.limitations.map((reason) => (
                <p key={reason} className={styles.note}>
                  {reason}
                </p>
              ))}
            </details>
          )}
          </details>
          {state.delayed && (
            <p role="status" className={styles.note}>
              계산이 지연되고 있어요. 실패로 확정되지 않았어요.{' '}
              <button className={styles.retry} onClick={state.refresh}>
                계산 상태 새로고침
              </button>
            </p>
          )}
          {calculation?.status === 'FAILED' && calculation.retryable && (
            <button
              className={styles.button}
              disabled={state.retrying}
              onClick={() => void state.retryCalculation()}
            >
              {state.retrying ? '재시도 확인 중…' : '계산 다시 시도'}
            </button>
          )}
          {state.retryError && (
            <p role="alert" className={styles.note}>
              {state.retryError}
            </p>
          )}
          <button className={styles.button} onClick={() => setEditing(true)}>
            가정 확인·수정
          </button>
        </>
      )}
      {editing && state.scope && state.data && (
        <TwinAssumptionsDialog
          key={`${twinScopeKey(state.scope)}:${state.data.twin.twinVersion}`}
          scope={state.scope}
          twin={state.data.twin}
          baseline={state.data.baseline}
          onClose={() => setEditing(false)}
          onSaved={(version) => {
            setEditing(false)
            state.selectVersion(version)
          }}
        />
      )}
    </div>
  )
}
export function TwinReport({
  onReview,
}: {
  onReview?: () => void
  onSimulate?: () => void
  onDash?: () => void
}) {
  const state = useTwin()
  const d = state.data?.twin.diagnostic
  const largest = d?.monthlyAverageCashOutByCategory?.[0]
  return (
    <div className={styles.report}>
      <header className={styles.section}>
        <h1 className={styles.heading}>가게 분석 결과</h1>
        <TwinNotice state={state} compact />
      </header>
      {state.data && <>
      <div className={styles.averages}>
        {[
          ['월평균 들어오는 돈', d?.monthlyAverageCashIn, 'var(--money-in)'],
          ['월평균 나가는 돈', d?.monthlyAverageCashOut, 'var(--money-out)'],
          ['월평균 남는 돈', d && d.monthlyAverageNetCashFlow === undefined ? '집계 미제공' : d?.monthlyAverageNetCashFlow, 'var(--text-title)'],
        ].map(([label, value, color]) => (
          <div key={String(label)} className={styles.metric}>
            <span className={styles.note}>{label}</span>
            <strong style={{ color: String(color) }}>
              {typeof value === 'string' ? value : money(value as number | null | undefined)}
            </strong>
          </div>
        ))}
      </div>
      <div className={styles.columns}>
        <TwinSection
          title="돈은 어디에 쓰이나요"
          note={d?.monthlyAverageCashOutByCategory != null && d.monthlyAverageCashOut != null
            ? `나가는 돈 ${money(d.monthlyAverageCashOut)}을 카테고리로 나눈 월평균이에요.`
            : '완료된 달의 지출 분류별 집계예요.'}
        >
          <DiagnosticCostChart diagnostic={d} />
        </TwinSection>
        <div className={styles.section} style={{ gap: 18 }}>
          <div>
            {[
              ['가장 큰 지출', largest ? `${categoryLabels[largest.category]} ${money(largest.monthlyAverage)}`
                : d?.monthlyAverageCashOutByCategory?.length === 0 && d.monthlyAverageCashOut === 0 ? '없음'
                : d?.monthlyAverageCashOutByCategory === null ? '자료 부족' : '집계 미제공',
                largest && d?.monthlyAverageCashIn != null && d.monthlyAverageCashIn > 0
                  ? `들어온 돈의 ${(largest.monthlyAverage / d.monthlyAverageCashIn * 100).toFixed(1)}%`
                  : '완료된 달의 월평균 기준'],
              // 0개면 "0개" 를 적지 않고 줄을 두지 않는다 (사용자 승인).
              ...(d?.recurringPatternCount === 0
                ? []
                : [
                    [
                      '반복으로 잡힌 항목',
                      d?.recurringPatternCount == null ? '자료 부족' : `${d.recurringPatternCount}개`,
                      '저장된 반복 흐름 기준',
                    ],
                  ]),
              [
                '분석 기간',
                d?.analysisStart && d.analysisEnd
                  ? `${d.analysisStart.slice(0, 10)} ~ ${d.analysisEnd.slice(0, 10)}`
                  : '자료 부족',
                d?.transactionCount == null
                  ? '분석 기간 확인 전'
                  : `분석 기간 전체 ${d.transactionCount.toLocaleString()}건 · 월평균 계산 가능 ${d.eligibleMonthCount ?? '—'}개월`,
              ],
            ].map(([label, value, note]) => (
              <div key={label} className={styles.row}>
                <div>
                  {label}
                  <p className={styles.note}>{note}</p>
                </div>
                <span>{value}</span>
              </div>
            ))}
          </div>
          <div className={styles.review}>
            <strong>
              확인할 거래 {d?.unclassifiedCount == null ? '확인 전' : `${d.unclassifiedCount}건`}
            </strong>
            <p className={styles.note}>
              거래 분류를 확인해 주세요.
            </p>
            <button className={styles.button} onClick={onReview} disabled={!onReview}>
              거래 확인하러 가기
            </button>
          </div>
        </div>
      </div>
      </>}
    </div>
  )
}
