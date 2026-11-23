import { useState, type ReactNode } from 'react'
import { useTwin } from './useTwin'
import { TwinNotice } from './TwinReport'
import { TwinAssumptionsDialog } from './TwinAssumptionsDialog'
import { twinScopeKey } from './model'
import styles from './twin.module.css'

export function TwinPlanGate({ children }: { children: ReactNode }) {
  const state = useTwin()
  return <TwinPlanGateWithState state={state}>{children}</TwinPlanGateWithState>
}

export function TwinPlanGateWithState({
  children,
  state,
}: {
  children: ReactNode
  state: ReturnType<typeof useTwin>
}) {
  const identity =
    !state.loading && !state.error && state.scope && state.data
      ? `${twinScopeKey(state.scope)}:${state.data.twin.twinVersion}`
      : undefined
  return (
    <TwinPlanGateForIdentity key={identity ?? ''} state={state} identity={identity}>
      {children}
    </TwinPlanGateForIdentity>
  )
}

function TwinPlanGateForIdentity({
  children,
  state,
  identity,
}: {
  children: ReactNode
  state: ReturnType<typeof useTwin>
  identity: string | undefined
}) {
  const [editing, setEditing] = useState(false)
  const userConfirmed = !!state.data?.twin.assumptions
  const automatic =
    !userConfirmed && state.data?.baseline.estimationProvenance?.origin === 'SYSTEM_ESTIMATED'
  const calculation = state.data?.baseline.calculation
  const pending =
    state.calculationReconciling ||
    [calculation?.status, state.data?.twin.calculation?.status].some(
      (status) => status === 'PENDING' || status === 'RUNNING',
    )
  return (
    <>
      {state.simulationReady ? (
        children
      ) : (
        <div className={styles.report}>
          <TwinNotice state={state} />
          {state.data && !state.error && !state.loading && (
            <section className={styles.section}>
              <h1 className={styles.heading}>시뮬레이션 준비하기</h1>
              <p className={styles.note}>
                {automatic
                  ? '수집된 자료로 기본 예상을 만들고 있어요. 부족한 조건이 있으면 필요한 항목만 확인해 주세요.'
                  : '비용·정산·지급 조건을 확인하면 현금 예상을 계산해요. 준비가 끝나면 계획 만들기를 이어갈 수 있어요.'}
              </p>
              {pending && (
                <p role="status" className={styles.note}>
                  {state.delayed
                    ? '계산이 지연되고 있어요. 잠시 후 다시 확인해 주세요.'
                    : '현금 예상을 계산하고 있어요. 완료되면 다음 화면으로 이어져요.'}
                </p>
              )}
              {!pending && calculation?.status === 'FAILED' && (
                <p role="status" className={styles.note}>
                  현금 예상 계산을 완료하지 못했어요.
                </p>
              )}
              {!pending && (
                <button className={styles.button} onClick={() => setEditing(true)}>
                  가정 확인하고 준비하기
                </button>
              )}
              {calculation?.status === 'FAILED' && calculation.retryable && !pending && (
                <button
                  className={styles.button}
                  disabled={state.retrying}
                  onClick={() => void state.retryCalculation()}
                >
                  {state.retrying ? '재시도 확인 중…' : '계산 다시 시도'}
                </button>
              )}
              <button className={styles.retry} onClick={state.refresh}>
                계산 상태 새로고침
              </button>
              {state.retryError && (
                <p role="alert" className={styles.note}>
                  {state.retryError}
                </p>
              )}
            </section>
          )}
        </div>
      )}
      {editing &&
        identity &&
        state.scope &&
        state.data &&
        !state.error &&
        !state.loading && (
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
    </>
  )
}
export { ActivePlanDashboard as TwinPlanDashboard } from '@/features/dashboard/ActivePlanDashboard'
