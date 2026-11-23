import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { ResultReport, type ComparisonLoader } from '@/features/result-comparison'
import { Waiting } from '@/features/bank-connection/BankAccounts'
import {
  checkedJob,
  progressPercent,
  scopeKey,
  validScope,
  type JobBinding,
  type JobSnapshot,
} from './model'
import { useJobStatus } from './useJobStatus'
import styles from './simulation-execution.module.css'

/** Adapter captures one persisted, immutable scenario/Twin input. Never prototype draft data. */
export interface SimulationRunBinding extends JobBinding {
  scenarioVersion: string
  twinVersion: string
  submit: (
    idempotencyKey: string,
    signal: AbortSignal,
  ) => Promise<{
    job: JobSnapshot
    scenarioVersion: string
    twinVersion: string
  }>
  loadResult: ComparisonLoader
}
export interface ExecutionControls {
  start: () => void
  blocked: boolean
  panel: ReactNode
  result: ReactNode
  completedJob: JobSnapshot | null
}
interface Props {
  fullScreen?: boolean
  onBack?: () => void
  binding?: SimulationRunBinding
  kind?: 'SIMULATION' | 'REEVALUATION'
  onPreview?: () => void
  onOpenResult?: (resultId: string) => void
  children: (controls: ExecutionControls) => ReactNode
}
function ExecutionContent({
  children,
  controls,
}: Pick<Props, 'children'> & { controls: ExecutionControls }) {
  return children(controls)
}
export function SimulationExecution(props: Props) {
  const b = props.binding
  return b &&
    validScope(b.scope) &&
    b.scope.kind === (props.kind ?? 'SIMULATION') &&
    b.scenarioVersion.trim() &&
    b.twinVersion.trim() ? (
    <ConnectedExecution
      key={JSON.stringify([scopeKey(b.scope), b.jobId, b.scenarioVersion, b.twinVersion])}
      {...props}
      binding={b}
    />
  ) : (
    <UnconnectedExecution {...props} />
  )
}

function UnconnectedExecution({ children, onPreview }: Props) {
  const [requested, setRequested] = useState(false)
  return children({
    start: () => setRequested(true),
    blocked: false,
    result: null,
    completedJob: null,
    panel: requested ? (
      <section className={styles.panel} aria-label="시뮬레이션 실행 상태">
        <div role="status">
          <strong>아직 실제 계산에 연결되지 않았어요.</strong>
          <p>지금 배치로 계산한 결과는 아니에요. 결과 예시를 먼저 살펴볼 수 있어요.</p>
        </div>
        {onPreview && (
          <button type="button" onClick={onPreview}>
            결과 예시 보기
          </button>
        )}
      </section>
    ) : null,
  })
}

type Intake = 'IDLE' | 'PENDING' | 'UNCERTAIN' | 'STORAGE'
const failureText = {
  CONNECTION: '연결된 곳에서 자료를 받지 못했어요. 연결 상태를 확인해 주세요.',
  INPUT: '계획에 빠지거나 맞지 않는 값이 있어요. 입력 내용을 확인해 주세요.',
  UNAVAILABLE: '계산 서비스에 일시적인 문제가 있어요. 잠시 후 다시 확인해 주세요.',
  UNKNOWN: '계산 중 문제가 생겼어요. 아래 재시도 가능 여부를 확인해 주세요.',
}
function readCommand(key: string): { key: string | null; error: boolean } {
  try {
    const value = sessionStorage.getItem(key)
    return { key: value?.trim() || null, error: value !== null && !value.trim() }
  } catch {
    return { key: null, error: true }
  }
}

function ConnectedExecution({
  onOpenResult,
  binding,
  children,
  kind = 'SIMULATION',
  fullScreen = false,
  onBack,
}: Props & { binding: SimulationRunBinding }) {
  const state = useJobStatus(binding)
  const storageKey = `apseogage:simulation-intake:v1:${scopeKey(binding.scope)}`
  const openedKey = `${storageKey}:opened-result`
  const [previouslyOpened] = useState(() => {
    if (!fullScreen) return null
    try {
      const saved = sessionStorage.getItem(openedKey)
      if (saved) return saved
    } catch { /* The current history entry can still retain navigation state. */ }
    const saved = window.history.state?.simulationOpenedResult
    return saved?.key === openedKey && typeof saved.id === 'string' ? saved.id : null
  })
  const [initialCommand] = useState(() => readCommand(storageKey))
  const command = useRef(initialCommand)
  const [intake, setIntake] = useState<Intake>(
    initialCommand.error ? 'STORAGE' : initialCommand.key ? 'UNCERTAIN' : 'IDLE',
  )
  const [showResult, setShowResult] = useState(false)
  const lock = useRef(false)
  const alive = useRef(true)
  const controller = useRef<AbortController | null>(null)
  const openedResult = useRef<string | null>(null)
  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
      controller.current?.abort()
    }
  }, [])
  const job = state.job
  const revisiting = !!previouslyOpened && job?.status === 'SUCCEEDED' &&
    job.result?.kind === 'SIMULATION_RESULT' && job.result.id === previouslyOpened
  const blocked = state.loading || !!state.readError || (!!job && !revisiting) || intake === 'PENDING'

  const start = async () => {
    if (blocked || lock.current) return
    if (revisiting && job?.result?.kind === 'SIMULATION_RESULT' && onOpenResult) {
      onOpenResult(job.result.id)
      return
    }
    lock.current = true
    const abort = new AbortController()
    controller.current = abort
    try {
      // An unreadable record is not an absent record. Recover its original key first.
      if (command.current.error) {
        command.current = readCommand(storageKey)
        if (command.current.error) {
          setIntake('STORAGE')
          return
        }
      }
      // No money, draft text, tokens or request payloads in browser storage.
      const key = command.current.key || crypto.randomUUID()
      command.current.key = key
      try {
        sessionStorage.setItem(storageKey, key)
      } catch {
        setIntake('STORAGE')
        return
      }
      setIntake('PENDING')
      const accepted = await binding.submit(key, abort.signal)
      abort.signal.throwIfAborted()
      if (!alive.current) return
      checkedJob(accepted.job, binding.scope)
      if (
        accepted.scenarioVersion !== binding.scenarioVersion ||
        accepted.twinVersion !== binding.twinVersion
      )
        throw new Error('Mismatched accepted input')
      const persisted = state.adopt(accepted.job)
      if (persisted) {
        try {
          sessionStorage.removeItem(storageKey)
          command.current.key = null
        } catch {
          /* Same key remains safe. */
        }
      }
      setIntake('IDLE')
    } catch {
      if (alive.current && !abort.signal.aborted) setIntake('UNCERTAIN')
    } finally {
      lock.current = false
    }
  }

  const { loadResult: resultLoader, scenarioVersion, twinVersion } = binding
  const loadResult = useCallback<ComparisonLoader>(
    async (request) => {
      const data = await resultLoader(request)
      request.signal.throwIfAborted()
      if (
        !data ||
        data.isSample !== false ||
        data.scenarioVersion !== scenarioVersion ||
        data.plan.basis.twinVersion !== twinVersion
      )
        throw new Error('Result is not the accepted snapshot')
      return data
    },
    [resultLoader, scenarioVersion, twinVersion],
  )
  const ready =
    !state.readError &&
    job?.status === 'SUCCEEDED' &&
    job.result?.kind === 'SIMULATION_RESULT' &&
    job.result.id.trim()
      ? job.result
      : null
  useEffect(() => {
    if (!ready || !onOpenResult || kind !== 'SIMULATION' || openedResult.current === ready.id || revisiting) return
    openedResult.current = ready.id
    if (fullScreen) {
      try { sessionStorage.setItem(openedKey, ready.id) } catch {
        // Preserve back-navigation even when session storage has reached its quota.
        window.history.replaceState({ ...window.history.state,
          simulationOpenedResult: { key: openedKey, id: ready.id },
        }, '')
      }
    }
    onOpenResult(ready.id)
  }, [ready, onOpenResult, kind, revisiting, fullScreen, openedKey])
  const percent = job?.status === 'RUNNING' && !state.readError ? progressPercent(job.count) : null
  const count = job?.count
  const counted =
    job?.status === 'RUNNING' &&
    !state.readError &&
    count &&
    Number.isSafeInteger(count.processed) &&
    count.processed! >= 0 &&
    count.unitLabel.trim()
  const title = state.readError
    ? '계산 상태를 확인하지 못했어요'
    : intake === 'PENDING'
      ? '계산을 접수하고 있어요'
      : job
        ? {
            QUEUED: '계산 순서를 기다리고 있어요',
            RUNNING: '계획에 따른 돈 흐름을 계산하고 있어요',
            SUCCEEDED: '계산을 마쳤어요',
            FAILED: '계산을 마치지 못했어요',
            CANCELLED: '계산이 취소됐어요',
          }[job.status]
        : state.loading
          ? '진행하던 계산을 확인하고 있어요'
          : intake === 'UNCERTAIN'
            ? '접수 여부를 확인하지 못했어요'
            : intake === 'STORAGE'
              ? '브라우저 저장 기능을 확인해 주세요'
              : '이 배치로 계산할 준비가 됐어요'

  const controls: ExecutionControls = {
    start: () => {
      void start()
    },
    blocked,
    completedJob: ready ? job : null,
    result:
      kind === 'SIMULATION' && showResult && ready ? (
        <ResultReport
          businessId={binding.scope.businessId}
          storeId={binding.scope.storeId}
          resultId={ready.id}
          load={loadResult}
          onEdit={() => setShowResult(false)}
        />
      ) : null,
    panel: (
      <section
        className={styles.panel}
        aria-label={kind === 'REEVALUATION' ? '저장 계획 재계산 상태' : '시뮬레이션 실행 상태'}
      >
        <div className={styles.details} role="status">
          <strong>{title}</strong>
          {job?.status === 'RUNNING' && !state.readError && job.currentStepLabel && (
            <p>{job.currentStepLabel}</p>
          )}
          {counted && (
            <p>
              {count.processed!.toLocaleString('ko-KR')}
              {percent !== null && ` / ${count.total!.toLocaleString('ko-KR')}`}
              {count.unitLabel} 처리
            </p>
          )}
          {percent !== null && (
            <div
              className={styles.progress}
              role="progressbar"
              aria-label="현재 계산 단계 진행률"
              aria-valuenow={percent}
              aria-valuemin={0}
              aria-valuemax={100}
            >
              <span style={{ width: `${percent}%` }} />
              <small>현재 단계 {percent}%</small>
            </div>
          )}
          {state.readError && <p>기존 계산을 새로 만들지 않고 상태만 다시 확인할 수 있어요.</p>}
          {!job && intake === 'UNCERTAIN' && (
            <p>같은 요청으로 접수 여부를 다시 확인해요. 새 계산을 중복으로 만들지 않아요.</p>
          )}
          {!job && intake === 'STORAGE' && (
            <p>
              접수 기록을 확인하거나 보관하지 못해 추가 요청을 보내지 않았어요. 브라우저 저장 설정을
              확인해 주세요.
            </p>
          )}
          {job?.status === 'FAILED' && !state.readError && (
            <p>{failureText[job.failureReason ?? 'UNKNOWN']}</p>
          )}
          {job?.status === 'FAILED' && !state.readError && (
            <p>
              {job.retryable
                ? '입력과 데이터 기준을 그대로 두고 다시 계산할 수 있어요.'
                : '같은 조건으로 재시도할 수 없어요. 계획과 데이터 연결 상태를 확인해 주세요.'}
            </p>
          )}
          {job?.status === 'SUCCEEDED' && !ready && (
            <p>결과 정보를 확인하지 못했어요. 계산 상태를 다시 확인해 주세요.</p>
          )}
          {job?.staleInput && (
            <p>계산을 시작한 뒤 가게 데이터가 바뀌었어요. 이 결과는 시작 당시 기준이에요.</p>
          )}
          {state.retryError && (
            <p>
              {state.retryError === 'STORAGE'
                ? '브라우저 저장 기능을 확인해 주세요.'
                : '재시도 접수를 확인하지 못했어요. 같은 조건으로 다시 확인해 주세요.'}
            </p>
          )}
        </div>
        <div className={styles.actions}>
          {!job && (intake === 'UNCERTAIN' || intake === 'STORAGE') && (
            <button
              type="button"
              disabled={blocked}
              onClick={() => {
                void start()
              }}
            >
              접수 다시 확인
            </button>
          )}
          {(state.readError || (job?.status === 'SUCCEEDED' && !ready)) && (
            <button type="button" disabled={state.loading} onClick={state.recheck}>
              상태 다시 확인
            </button>
          )}
          {job?.status === 'FAILED' && job.retryable && !state.readError && (
            <button
              type="button"
              disabled={state.loading || state.retrying}
              onClick={state.retryJob}
            >
              {state.retrying ? '재시도 접수 중' : '같은 조건으로 다시 계산'}
            </button>
          )}
          {ready && kind === 'SIMULATION' && !onOpenResult && (
            <button
              type="button"
              onClick={() => setShowResult(true)}
            >
              계산 결과 보기
            </button>
          )}
        </div>
      </section>
    ),
  }
  if (fullScreen && onOpenResult) {
    const active = intake === 'PENDING' || state.retrying || (!state.readError &&
      (job?.status === 'QUEUED' || job?.status === 'RUNNING' || (!!ready && !revisiting)))
    if (active) return <Waiting label={title} tips={SIMULATION_TIPS} />
    if (state.readError || (job && !revisiting) || intake === 'UNCERTAIN' || intake === 'STORAGE') return (
      <div className={styles.recovery}>
        {controls.panel}
        {onBack && <button type="button" className={styles.back} onClick={onBack}>계획 수정으로 돌아가기</button>}
      </div>
    )
    return <ExecutionContent controls={{...controls, panel: null}}>{children}</ExecutionContent>
  }
  return <ExecutionContent controls={controls}>{children}</ExecutionContent>
}

const SIMULATION_TIPS = [
  '저장한 카드의 금액과 실행 시점을 바탕으로 계산해요.',
  '앞으로 12개월 동안 들어오고 나갈 돈을 살펴봐요.',
  '가장 빠듯한 시점과 선택한 운영 유형을 함께 확인해요.',
  '계산이 끝나면 결과 화면으로 바로 이동해요.',
] as const
